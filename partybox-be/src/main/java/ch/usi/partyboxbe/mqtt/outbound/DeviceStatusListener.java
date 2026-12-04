package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorStatusMessage;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.SystemStateService;
import java.time.Clock;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Riflette lo stato del sistema sui LED degli Arduino tramite gli status retained
 * (BACKEND_SPECS.md, capitolo 4).
 *
 * <p>Pubblica sempre lo stato <em>corrente</em>, letto sotto un lock, e non quello
 * contenuto nell'evento: gli eventi escono dal lock della macchina a stati e due
 * transizioni ravvicinate potrebbero arrivare qui in ordine inverso. Così l'ultimo
 * status retained sul broker è sempre quello vero.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeviceStatusListener {

    private final SystemStateService stateService;
    private final DevicePublisher publisher;
    private final Clock clock;

    /** All'avvio sovrascrive eventuali retained rimasti da un'esecuzione precedente. */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        log.info("[MQTT] Avvio: pubblico lo stato iniziale dei dispositivi");
        publishCurrentState();
    }

    @EventListener
    public void onStateChanged(SystemStateChangedEvent event) {
        publishCurrentState();
    }

    synchronized void publishCurrentState() {
        SystemState state = stateService.current();
        publisher.publishNfcStatus(nfcStatus(state));
        publisher.publishSensorStatus(sensorStatus(state));
    }

    NfcStatusMessage nfcStatus(SystemState state) {
        return switch (state.phase()) {
            case IDLE -> NfcStatusMessage.idle();
            case SIGNUP -> NfcStatusMessage.signup(state.requestId(), secondsLeft(state), state.userName());
            case MEASURING -> NfcStatusMessage.busy(state.userId(), state.userName());
        };
    }

    static SensorStatusMessage sensorStatus(SystemState state) {
        return switch (state.phase()) {
            case IDLE, SIGNUP -> SensorStatusMessage.idle();
            case MEASURING -> SensorStatusMessage.measuring(state.userId(), state.userName());
        };
    }

    /** Secondi rimanenti arrotondati per eccesso (mai negativi), per il countdown sul lettore. */
    private long secondsLeft(SystemState state) {
        Duration left = Duration.between(clock.instant(), state.expiresAt());
        if (left.isNegative()) {
            return 0;
        }
        return left.getSeconds() + (left.getNano() > 0 ? 1 : 0);
    }
}
