package ch.usi.partyboxbe.websocket;

import ch.usi.partyboxbe.dto.ws.WsMessage.WsCardUnknown;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsLeaderboard;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureFailed;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureResult;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureStarted;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsStatus;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.service.LeaderboardService;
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
        registry.broadcast(new WsMeasureResult(event.user().id(), event.valueMv()));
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
}
