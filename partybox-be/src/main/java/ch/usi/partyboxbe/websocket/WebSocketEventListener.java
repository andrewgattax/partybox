package ch.usi.partyboxbe.websocket;

import ch.usi.partyboxbe.dto.ws.WsMessage.WsCardUnknown;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsDataChanged;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsDevices;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsUserRegistered;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsLeaderboard;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureFailed;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureResult;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureStarted;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsSettings;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsStatus;
import ch.usi.partyboxbe.event.DataChangedEvent;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.SettingsChangedEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.service.DevicePresenceService;
import ch.usi.partyboxbe.service.LeaderboardService;
import ch.usi.partyboxbe.service.SettingsService;
import ch.usi.partyboxbe.service.SystemStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Traduce gli eventi di dominio in messaggi WebSocket per tutti i client.
 * Gli esiti del signup non passano di qui: vanno solo sullo stream SSE di chi l'ha avviato.
 */
@Component
@RequiredArgsConstructor
public class WebSocketEventListener {

    private final WebSocketSessionRegistry registry;
    private final SystemStateService stateService;
    private final LeaderboardService leaderboardService;
    private final DevicePresenceService presenceService;
    private final SettingsService settingsService;

    /**
     * Manda lo stato <em>corrente</em>, letto sotto lock, non quello dell'evento: due transizioni
     * ravvicinate possono arrivare in ordine inverso (stesso motivo di DeviceStatusListener).
     */
    @EventListener
    public synchronized void onStateChanged(SystemStateChangedEvent event) {
        registry.broadcast(WsStatus.from(stateService.current()));
    }

    @EventListener
    public void onMeasurementStarted(MeasurementStartedEvent event) {
        registry.broadcast(WsMeasureStarted.from(event.user()));
    }

    /** Dopo il commit, così la leaderboard riletta dal DB contiene la nuova misura. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMeasurementCompleted(MeasurementCompletedEvent event) {
        registry.broadcast(WsMeasureResult.from(event.user(), event.valueMv(), event.measuredAt()));
        registry.broadcast(WsLeaderboard.from(leaderboardService.getLeaderboard()));
    }

    @EventListener
    public void onMeasurementFailed(MeasurementFailedEvent event) {
        registry.broadcast(new WsMeasureFailed(event.user().id(), event.reason()));
    }

    @EventListener
    public void onUnknownCard(UnknownCardScannedEvent event) {
        registry.broadcast(new WsCardUnknown(event.uid()));
    }

    /** Dopo il commit della registrazione (fallback se pubblicato fuori transazione). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onUserRegistered(SignupCompletedEvent event) {
        registry.broadcast(WsUserRegistered.from(event.user(), event.cardUid()));
    }

    /** Modifica dalla dashboard, dopo il commit: classifica aggiornata e invito a ricaricare liste e log. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDataChanged(DataChangedEvent event) {
        registry.broadcast(WsLeaderboard.from(leaderboardService.getLeaderboard()));
        registry.broadcast(new WsDataChanged(event.scope()));
    }

    /** Presenza corrente letta sotto lock, come per lo status (eventi possibili in ordine inverso). */
    @EventListener
    public synchronized void onPresenceChanged(DevicePresenceChangedEvent event) {
        registry.broadcast(WsDevices.from(presenceService.snapshot()));
    }

    /** Impostazioni correnti lette sotto lock, come per lo status. */
    @EventListener
    public synchronized void onSettingsChanged(SettingsChangedEvent event) {
        registry.broadcast(WsSettings.from(settingsService.current()));
    }
}
