package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.config.PartyboxProperties;
import ch.usi.partyboxbe.config.SchedulingConfig;
import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorStatusMessage;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.SystemStateService;
import java.time.Clock;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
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
public class DeviceStatusListener {

    private final SystemStateService stateService;
    private final DevicePublisher publisher;
    private final Clock clock;
    private final TaskScheduler scheduler;
    private final Duration signupRefresh;

    public DeviceStatusListener(
            SystemStateService stateService,
            DevicePublisher publisher,
            Clock clock,
            @Qualifier(SchedulingConfig.TIMEOUT_SCHEDULER) TaskScheduler scheduler,
            PartyboxProperties props) {
        this.stateService = stateService;
        this.publisher = publisher;
        this.clock = clock;
        this.scheduler = scheduler;
        this.signupRefresh = props.signup().statusRefresh();
    }

    /**
     * All'avvio sovrascrive eventuali retained rimasti da un'esecuzione precedente e avvia la
     * ripubblicazione periodica dello status {@code SIGNUP}.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        log.info("[MQTT] Avvio: pubblico lo stato iniziale dei dispositivi");
        publishCurrentState();
        scheduler.scheduleAtFixedRate(this::refreshSignupStatus, clock.instant().plus(signupRefresh), signupRefresh);
    }

    /**
     * Durante un signup ripubblica lo status di A1 con i secondi rimasti (PROJECT_SPECS §5): uno
     * status retained ricevuto dopo una riconnessione avrebbe ancora quelli iniziali.
     */
    synchronized void refreshSignupStatus() {
        SystemState state = stateService.current();
        if (state.phase() == Phase.SIGNUP) {
            publisher.publishNfcStatus(nfcStatus(state));
        }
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
        // WARMUP e OFFLINE non esistono per A1: resta IDLE e un login riceve ERROR sensor_not_ready
        // (PROJECT_SPECS §4.2); se è A1 a essere offline, troverà il retained IDLE quando torna
        return switch (state.phase()) {
            case IDLE, WARMUP, OFFLINE -> NfcStatusMessage.idle();
            case SIGNUP -> NfcStatusMessage.signup(state.requestId(), secondsLeft(state), state.userName());
            case MEASURING -> NfcStatusMessage.busy(state.userId(), state.userName());
        };
    }

    static SensorStatusMessage sensorStatus(SystemState state) {
        return switch (state.phase()) {
            // in WARMUP A2 è già viola per conto suo (stato locale): dal BE riceve IDLE
            case IDLE, WARMUP, OFFLINE, SIGNUP -> SensorStatusMessage.idle();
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
