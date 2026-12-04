package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.api.SignupTicket;
import ch.usi.partyboxbe.dto.mqtt.NfcSignupMessage;
import ch.usi.partyboxbe.event.SignupCancelledEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.event.SignupExpiredEvent;
import ch.usi.partyboxbe.event.SignupFailedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.exception.CardAlreadyRegisteredException;
import ch.usi.partyboxbe.exception.StaleRequestException;
import ch.usi.partyboxbe.model.CardUid;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Registrazione di una nuova card (PROJECT_SPECS §3.2). Tiene in memoria nome e cognome
 * del signup in corso finché A1 non pubblica lo UID su {@code nfc/signup}. Gli esiti escono
 * come eventi: lo stream SSE e il feedback ad A1 li ascoltano.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SignupService {

    private final SystemStateService stateService;
    private final UserService userService;
    private final ApplicationEventPublisher events;

    private final Map<UUID, PendingSignup> pending = new ConcurrentHashMap<>();
    /** Uno scan non può essere elaborato prima che {@link #start} abbia salvato i dati pendenti. */
    private final Object lock = new Object();

    private record PendingSignup(String firstName, String lastName) {}

    /**
     * Avvia un signup.
     *
     * @throws ch.usi.partyboxbe.exception.SystemBusyException se il sistema non è IDLE
     */
    public SignupTicket start(String firstName, String lastName) {
        synchronized (lock) {
            SystemState state = stateService.beginSignup(firstName + " " + lastName);
            pending.put(state.requestId(), new PendingSignup(firstName, lastName));
            log.info("[SIGNUP] Avviato per {} {} (richiesta {})", firstName, lastName, state.requestId());
            return new SignupTicket(state.requestId(), state.expiresAt());
        }
    }

    /**
     * Scan su {@code nfc/signup}.
     *
     * @throws ch.usi.partyboxbe.exception.InvalidDeviceMessageException se lo UID non è valido:
     *     il signup resta aperto e l'utente può riprovare
     */
    public void onCardScanned(NfcSignupMessage message) {
        UUID requestId = message.requestId();
        CardUid uid = CardUid.of(message.uid());
        PendingSignup data;
        synchronized (lock) {
            SystemState state = stateService.current();
            data = pending.get(requestId);
            if (state.phase() != Phase.SIGNUP || !state.belongsTo(requestId) || data == null) {
                log.warn("[SIGNUP] Scan scartato: richiesta {} non attiva (stato {})", requestId, state.phase());
                return;
            }
            try {
                stateService.complete(requestId);
            } catch (StaleRequestException e) {
                log.warn("[SIGNUP] Scan arrivato a signup già scaduto: {}", requestId);
                return;
            }
            pending.remove(requestId);
        }

        try {
            UserDto user = userService.register(data.firstName(), data.lastName(), uid.value());
            log.info("[SIGNUP] Completato: card {} associata a {} (utente {}, richiesta {})",
                    uid, user.fullName(), user.id(), requestId);
            events.publishEvent(new SignupCompletedEvent(requestId, user, uid.value()));
        } catch (CardAlreadyRegisteredException e) {
            log.info("[SIGNUP] Fallito: card {} già registrata (richiesta {})", uid, requestId);
            events.publishEvent(new SignupFailedEvent(requestId, SignupFailedEvent.Reason.ALREADY_REGISTERED));
        } catch (RuntimeException e) {
            // il signup è già chiuso: il client deve comunque ricevere un esito
            log.error("[SIGNUP] Fallito per errore interno (richiesta {})", requestId);
            events.publishEvent(new SignupFailedEvent(requestId, SignupFailedEvent.Reason.INTERNAL_ERROR));
            throw e;
        }
    }

    /**
     * Annulla il signup: il sistema torna subito IDLE e viene pubblicato {@link SignupCancelledEvent}.
     * Idempotente: su una richiesta già conclusa (completata, fallita, scaduta, annullata) non fa nulla.
     * Stesso lock dello scan, così un annullamento non può sovrapporsi a una registrazione in corso.
     */
    public void cancel(UUID requestId) {
        synchronized (lock) {
            boolean wasPending = pending.remove(requestId) != null;
            boolean wasActive = stateService.cancel(requestId);
            if (!wasPending && !wasActive) {
                log.debug("[SIGNUP] Annullamento ignorato: richiesta {} non attiva", requestId);
                return;
            }
        }
        log.info("[SIGNUP] Annullato dal client (richiesta {})", requestId);
        events.publishEvent(new SignupCancelledEvent(requestId));
    }

    @EventListener
    public void onStateChanged(SystemStateChangedEvent event) {
        if (!event.isExpiryOf(Phase.SIGNUP)) {
            return;
        }
        UUID requestId = event.previous().requestId();
        pending.remove(requestId);
        log.info("[SIGNUP] Scaduto senza scan (richiesta {})", requestId);
        events.publishEvent(new SignupExpiredEvent(requestId));
    }

    /** Per i test: numero di signup con dati ancora in memoria. */
    int pendingCount() {
        return pending.size();
    }
}
