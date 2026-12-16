package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.config.PartyboxProperties;
import ch.usi.partyboxbe.config.SchedulingConfig;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
import ch.usi.partyboxbe.exception.ReaderOfflineException;
import ch.usi.partyboxbe.exception.StaleRequestException;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

/**
 * Macchina a stati globale (PROJECT_SPECS §4.1), unica fonte di verità.
 *
 * <p>Ogni transizione è un check-and-set atomico sotto {@link #lock}. Entrando in SIGNUP o
 * MEASURING si programma un timeout che riporta a IDLE; il timeout è legato al
 * {@code requestId}, quindi uno scaduto dopo un {@code complete} non ha effetto.
 * Gli eventi si pubblicano fuori dal lock, così i listener possono richiamare il service.
 *
 * <p>A riposo il sistema è, in ordine di priorità: {@code OFFLINE} se A1 o A2 è offline (o mai
 * sentito), {@code WARMUP} se A2 è online ma dichiara {@code ready: false}, altrimenti {@code IDLE}.
 * Passa dall'una all'altra quando cambia la presenza degli Arduino e a fine operazione torna a quella
 * che vale in quel momento. Un cambio di presenza durante una registrazione o una misura conta solo
 * alla fine (un riavvio breve dell'Arduino non interrompe nulla, ci pensa il timeout).
 */
@Slf4j
@Service
public class SystemStateService {

    private final PartyboxProperties props;
    private final TaskScheduler scheduler;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    private final Object lock = new Object();
    private SystemState state = SystemState.offline();
    private ScheduledFuture<?> timeout;
    // presenza degli Arduino: mai sentito = offline
    private boolean nfcOnline;
    private boolean sensorOnline;
    /** {@code ready} dichiarato da A2 (null se non dichiarato: pronto). */
    private Boolean sensorReady;

    public SystemStateService(
            PartyboxProperties props,
            @Qualifier(SchedulingConfig.TIMEOUT_SCHEDULER) TaskScheduler scheduler,
            Clock clock,
            ApplicationEventPublisher events) {
        this.props = props;
        this.scheduler = scheduler;
        this.clock = clock;
        this.events = events;
    }

    public SystemState current() {
        synchronized (lock) {
            return state;
        }
    }

    /**
     * Da una fase a riposo → SIGNUP con un nuovo {@code requestId}. Le registrazioni non servono il
     * sensore (permesse anche in WARMUP e con A2 offline), ma servono il lettore NFC.
     *
     * @throws SystemBusyException se è in corso un'altra operazione
     * @throws ReaderOfflineException se A1 è offline
     */
    public SystemState beginSignup(String userName) {
        return begin(id -> SystemState.signup(id, userName, expiry(props.signup().timeout())), "registrazione", true);
    }

    /**
     * IDLE → MEASURING per l'utente indicato.
     *
     * @param userName nome da mostrare sul display di A2 (es. "Mario Rossi")
     * @throws SystemBusyException se il sistema non è IDLE (anche in WARMUP e OFFLINE)
     */
    public SystemState beginMeasurement(long userId, String userName) {
        return begin(id -> SystemState.measuring(id, userId, userName, expiry(props.measurement().timeout())),
                "misura", false);
    }

    /** Presenza di un Arduino (PROJECT_SPECS §4.3): decide tra IDLE, WARMUP e OFFLINE. */
    @EventListener
    public void onPresenceChanged(DevicePresenceChangedEvent event) {
        updatePresence(event.device(), event.presence().online(), event.presence().ready());
    }

    /**
     * Aggiorna la presenza di un Arduino ({@code ready} conta solo per il sensore). A riposo il sistema
     * passa subito alla fase che ne risulta; durante un'operazione il cambio vale alla fine.
     */
    public void updatePresence(Device device, boolean online, Boolean ready) {
        SystemStateChangedEvent event;
        synchronized (lock) {
            if (device == Device.NFC) {
                nfcOnline = online;
            } else {
                sensorOnline = online;
                sensorReady = online ? ready : null;
            }
            SystemState next = resting();
            if (!state.isResting() || state.equals(next)) {
                return;
            }
            SystemState previous = state;
            state = next;
            event = new SystemStateChangedEvent(previous, state, Reason.PRESENCE);
        }
        log.info("[STATE] {} → {} ({} {})", event.previous().phase(), event.current().phase(), device,
                !online ? "offline" : Boolean.FALSE.equals(ready) ? "in riscaldamento" : "online");
        events.publishEvent(event);
    }

    /**
     * Conclude l'operazione in corso e torna a IDLE.
     *
     * @throws StaleRequestException se {@code requestId} non è l'operazione corrente
     *     (già conclusa, scaduta o mai esistita)
     */
    public void complete(UUID requestId) {
        if (!end(requestId, Reason.COMPLETED)) {
            throw new StaleRequestException(requestId);
        }
    }

    /**
     * Annulla l'operazione in corso. Idempotente.
     *
     * @return {@code false} se la richiesta non era più attiva
     */
    public boolean cancel(UUID requestId) {
        return end(requestId, Reason.CANCELLED);
    }

    // ---- Transizioni ----

    /**
     * @param signup {@code true} per un signup: ammesso da tutte le fasi a riposo purché A1 sia online;
     *     altrimenti (misura) solo da IDLE
     */
    private SystemState begin(Function<UUID, SystemState> next, String operation, boolean signup) {
        SystemStateChangedEvent event;
        synchronized (lock) {
            if (signup ? !state.isResting() : !state.isIdle()) {
                throw new SystemBusyException(busyMessage(state.phase(), operation));
            }
            if (signup && !nfcOnline) {
                throw new ReaderOfflineException();
            }
            UUID requestId = UUID.randomUUID();
            SystemState previous = state;
            state = next.apply(requestId);
            timeout = scheduler.schedule(() -> expire(requestId), state.expiresAt());
            event = new SystemStateChangedEvent(previous, state, Reason.STARTED);
        }
        log.info("[STATE] {} → {} (richiesta {}, scade {})",
                event.previous().phase(), event.current().phase(), event.current().requestId(),
                event.current().expiresAt());
        events.publishEvent(event);
        return event.current();
    }

    private boolean end(UUID requestId, Reason reason) {
        SystemStateChangedEvent event;
        synchronized (lock) {
            if (!state.belongsTo(requestId)) {
                log.debug("[STATE] {} ignorato: richiesta {} non attiva (stato {})", reason, requestId, state.phase());
                return false;
            }
            if (timeout != null) {
                timeout.cancel(false);
                timeout = null;
            }
            SystemState previous = state;
            state = resting();
            event = new SystemStateChangedEvent(previous, state, reason);
        }
        log.info("[STATE] {} → {} ({}, richiesta {})", event.previous().phase(), event.current().phase(),
                reason, requestId);
        events.publishEvent(event);
        return true;
    }

    private void expire(UUID requestId) {
        try {
            end(requestId, Reason.EXPIRED);
        } catch (RuntimeException e) {
            // un listener che fallisce non deve far sparire l'errore nel thread del timer
            log.error("[STATE] Errore durante la scadenza della richiesta {}", requestId, e);
        }
    }

    /** Stato a riposo corrente: da chiamare sotto {@link #lock}. */
    private SystemState resting() {
        if (!nfcOnline || !sensorOnline) {
            return SystemState.offline();
        }
        return Boolean.FALSE.equals(sensorReady) ? SystemState.warmup() : SystemState.idle();
    }

    private Instant expiry(Duration timeout) {
        return clock.instant().plus(timeout);
    }

    private static String busyMessage(Phase phase, String operation) {
        String current = switch (phase) {
            case SIGNUP -> "è in corso una registrazione";
            case MEASURING -> "è in corso una misura";
            case WARMUP -> "il sensore è in riscaldamento";
            case OFFLINE -> "un dispositivo è offline";
            case IDLE -> "il sistema è occupato";
        };
        return "Impossibile avviare la " + operation + ": " + current;
    }
}
