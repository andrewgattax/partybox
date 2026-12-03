package ch.usi.partyboxbe.websocket;

import ch.usi.partyboxbe.dto.ws.WsMessage.WsLeaderboard;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsStatus;
import ch.usi.partyboxbe.service.LeaderboardService;
import ch.usi.partyboxbe.service.SystemStateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Endpoint {@code /ws} (canale solo server → client). Alla connessione manda lo snapshot di
 * leaderboard e status; gli aggiornamenti arrivano da {@link WebSocketEventListener}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LeaderboardWebSocketHandler extends TextWebSocketHandler {

    private final WebSocketSessionRegistry registry;
    private final LeaderboardService leaderboardService;
    private final SystemStateService stateService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        registry.add(session);
        registry.send(session, WsLeaderboard.from(leaderboardService.getLeaderboard()));
        registry.send(session, WsStatus.from(stateService.current()));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        log.debug("[WS] Messaggio dal client {} ignorato: {}", session.getId(), message.getPayload());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.debug("[WS] Errore di trasporto su {}: {}", session.getId(), exception.getMessage());
        registry.remove(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        registry.remove(session);
    }
}
