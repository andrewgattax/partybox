package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.mqtt.MeasureResultMessage;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.exception.StaleRequestException;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.model.CardUid;
import ch.usi.partyboxbe.model.Measurement;
import ch.usi.partyboxbe.model.MeasurementOverride;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.repository.MeasurementOverrideRepository;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Flusso di misurazione (PROJECT_SPECS §3.1): login con la card, avvio della misura su A2,
 * salvataggio del risultato. I casi previsti (sistema occupato, card sconosciuta, risultato
 * tardivo) non sono errori: pubblicano un evento o vengono scartati con un log, senza eccezioni.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MeasurementService {

    /** Fondo scala dell'ADC del Portenta a 3.3V. */
    static final int MAX_VALUE_MV = 3300;

    private final SystemStateService stateService;
    private final UserService userService;
    private final UserRepository userRepository;
    private final MeasurementRepository measurementRepository;
    private final MeasurementOverrideRepository overrideRepository;
    private final DevicePresenceService presenceService;
    private final ApplicationEventPublisher events;

    /**
     * Scan su {@code nfc/scan}.
     *
     * @throws ch.usi.partyboxbe.exception.InvalidDeviceMessageException se lo UID non è valido
     */
    public void onCardScanned(String rawUid) {
        CardUid uid = CardUid.of(rawUid);

        SystemState state = stateService.current();
        if (!state.isResting()) {
            reject(uid, state.phase());
            return;
        }

        Optional<UserDto> user = userService.findByCard(uid.value());
        if (user.isEmpty()) {
            log.info("[MEASURE] Card {} non registrata", uid);
            events.publishEvent(new UnknownCardScannedEvent(uid.value()));
            return;
        }

        UserDto u = user.get();
        // WARMUP oppure A2 offline: in entrambi i casi niente misura
        if (state.phase() == Phase.WARMUP || presenceService.sensorNotReady()) {
            sensorNotReady(u);
            return;
        }
        if (!state.isIdle()) {
            // OFFLINE per il solo A1: uno scan da un lettore che il BE crede spento (presenza persa o
            // client senza presenza). Il sistema non è pronto: lo si tratta come occupato.
            reject(uid, state.phase());
            return;
        }

        SystemState measuring;
        try {
            measuring = stateService.beginMeasurement(u.id(), u.fullName());
        } catch (SystemBusyException e) {
            // tra il controllo e l'avvio è partito un altro scan o un signup, o il sensore è tornato in riscaldamento
            SystemState now = stateService.current();
            if (now.phase() == Phase.WARMUP || presenceService.sensorNotReady()) {
                sensorNotReady(u);
            } else {
                reject(uid, now.phase());
            }
            return;
        }
        log.info("[MEASURE] Misura avviata per {} (utente {}, richiesta {})",
                u.fullName(), u.id(), measuring.requestId());
        events.publishEvent(new MeasurementStartedEvent(measuring.requestId(), u, measuring.expiresAt()));
    }

    /** Risultato su {@code measure/result}. */
    @Transactional
    public void onMeasureResult(MeasureResultMessage result) {
        SystemState state = stateService.current();
        if (state.phase() != Phase.MEASURING
                || !state.belongsTo(result.requestId())
                || !Objects.equals(state.userId(), result.userId())) {
            log.warn("[MEASURE] Risultato scartato, non corrisponde alla misura in corso: {} (stato {})",
                    result, state.phase());
            return;
        }

        try {
            stateService.complete(result.requestId());
        } catch (StaleRequestException e) {
            // il timeout è scattato tra il controllo e il complete
            log.warn("[MEASURE] Risultato arrivato a misura già scaduta: {}", result);
            return;
        }

        UserDto user = userService.getById(result.userId());
        int value = result.valueMv();
        // override dalla dashboard: si salva (e si manda a tutti) il valore imposto, qualunque cosa abbia letto A2
        Optional<MeasurementOverride> override = overrideRepository.findById(user.id());
        if (override.isPresent()) {
            log.info("[MEASURE] Override per {} (utente {}): {} mV al posto di {} mV letti da A2 (richiesta {})",
                    user.fullName(), user.id(), override.get().getValueMv(), value, result.requestId());
            value = override.get().getValueMv();
        }
        if (value < 0 || value > MAX_VALUE_MV) {
            log.warn("[MEASURE] Fallita: valore fuori scala {} mV per {} (utente {}, richiesta {})",
                    value, user.fullName(), user.id(), result.requestId());
            events.publishEvent(new MeasurementFailedEvent(
                    result.requestId(), user, MeasurementFailedEvent.Reason.INVALID_VALUE));
            return;
        }

        Integer baseline = result.baselineMv();
        if (baseline != null && (baseline < 0 || baseline > MAX_VALUE_MV)) {
            log.warn("[MEASURE] Linea di base fuori scala {} mV ignorata (richiesta {})", baseline, result.requestId());
            baseline = null;
        }

        // saveAndFlush: measured_at (@CreationTimestamp) è valorizzato quando parte l'evento
        Measurement saved = measurementRepository.saveAndFlush(
                new Measurement(userRepository.getReferenceById(user.id()), value, baseline));
        log.info("[MEASURE] Misura salvata: {} mV per {} (richiesta {})", value, user.fullName(), result.requestId());
        events.publishEvent(new MeasurementCompletedEvent(result.requestId(), user, value, saved.getMeasuredAt()));
    }

    /** Timeout della misura: A2 non ha risposto. */
    @EventListener
    public void onStateChanged(SystemStateChangedEvent event) {
        if (!event.isExpiryOf(Phase.MEASURING)) {
            return;
        }
        SystemState expired = event.previous();
        UserDto user = userService.getById(expired.userId());
        log.warn("[MEASURE] Fallita: nessun risultato da A2 per {} (utente {}, richiesta {})",
                user.fullName(), user.id(), expired.requestId());
        events.publishEvent(new MeasurementFailedEvent(
                expired.requestId(), user, MeasurementFailedEvent.Reason.TIMEOUT));
    }

    private void sensorNotReady(UserDto u) {
        log.info("[MEASURE] Non avviata per {} (utente {}): sensore offline o in riscaldamento", u.fullName(), u.id());
        events.publishEvent(new MeasurementFailedEvent(null, u, MeasurementFailedEvent.Reason.SENSOR_NOT_READY));
    }

    private void reject(CardUid uid, Phase phase) {
        log.info("[MEASURE] Scan {} ignorato: sistema in {}", uid, phase);
        events.publishEvent(new ScanRejectedEvent(phase));
    }
}
