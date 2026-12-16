package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.config.PartyboxProperties;
import ch.usi.partyboxbe.config.SchedulingConfig;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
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
 * <p>A riposo il sistema è {@code IDLE} oppure {@code WARMUP}, se A2 è online e dichiara
 * {@code ready: false}: passa dall'uno all'altro quando cambia la presenza del sensore, e a fine
 * operazione torna a quello dei due che vale in quel momento. Un cambio di presenza durante una
 * registrazione o una misura conta solo alla fine.
 */
@Slf4j
@Service
public class SystemStateService {

    private final PartyboxProperties props;
    private final TaskScheduler scheduler;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    private final Object lock = new Object();
    private SystemState state = SystemState.idle();
    private ScheduledFuture<?> timeout;
    /** A2 online con {@code ready: false}. Offline o mai sentito non è riscaldamento. */
    private boolean sensorWarmingUp;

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
     * IDLE o WARMUP → SIGNUP con un nuovo {@code requestId}: le registrazioni non servono il sensore.
     *
     * @throws SystemBusyException se è in corso un'altra operazione
     */
    public SystemState beginSignup(String userName) {
        return begin(id -> SystemState.signup(id, userName, expiry(props.signup().timeout())), "registrazione", true);
    }

    /**
     * IDLE → MEASURING per l'utente indicato.
     *
     * @param userName nome da mostrare sul display di A2 (es. "Mario Rossi")
     * @throws SystemBusyException se il sistema non è IDLE (anche in WARMUP)
     */
    public SystemState beginMeasurement(long userId, String userName) {
        return begin(id -> SystemState.measuring(id, userId, userName, expiry(props.measurement().timeout())),
                "misura", false);
    }

    /** Presenza di A2: aggiorna il riscaldamento (BACKEND_SPECS, presenza). */
    @EventListener
    public void onPresenceChanged(DevicePresenceChangedEvent event) {
        if (event.device() == Device.SENSOR) {
            updateSensorWarmup(event.presence().online() && Boolean.FALSE.equals(event.presence().ready()));
        }
    }

    /**
     * Il sensore è entrato o uscito dal riscaldamento. A riposo il sistema passa subito tra IDLE e
     * WARMUP; durante un'operazione il cambio vale alla fine.
     */
    public void updateSensorWarmup(boolean warmingUp) {
        SystemStateChangedEvent event;
        synchronized (lock) {
            sensorWarmingUp = warmingUp;
            SystemState next = resting();
            if (!state.isResting() || state.equals(next)) {
                return;
            }
            SystemState previous = state;
            state = next;
            event = new SystemStateChangedEvent(previous, state, Reason.SENSOR);
        }
        log.info("[STATE] {} → {} (sensore {})", event.previous().phase(), event.current().phase(),
                warmingUp ? "in riscaldamento" : "pronto");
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

    private SystemState begin(Function<UUID, SystemState> next, String operation, boolean allowedInWarmup) {
        SystemStateChangedEvent event;
        synchronized (lock) {
            if (!state.isIdle() && !(allowedInWarmup && state.phase() == Phase.WARMUP)) {
                throw new SystemBusyException(busyMessage(state.phase(), operation));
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
        return sensorWarmingUp ? SystemState.warmup() : SystemState.idle();
    }

    private Instant expiry(Duration timeout) {
        return clock.instant().plus(timeout);
    }

    private static String busyMessage(Phase phase, String operation) {
        String current = switch (phase) {
            case SIGNUP -> "è in corso una registrazione";
            case MEASURING -> "è in corso una misura";
            case WARMUP -> "il sensore è in riscaldamento";
            case IDLE -> "il sistema è occupato";
        };
        return "Impossibile avviare la " + operation + ": " + current;
    }
}
