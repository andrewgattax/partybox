package ch.usi.partyboxbe.websocket;

import ch.usi.partyboxbe.dto.ws.WsMessage;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sessioni WebSocket aperte dal FE. Gli invii arrivano da thread diversi (MQTT, timer, HTTP),
 * quindi ogni sessione è avvolta in un {@link ConcurrentWebSocketSessionDecorator}.
 * Una sessione che fallisce un invio viene chiusa e rimossa.
 */
@Slf4j
@Component
public class WebSocketSessionRegistry {

    /** Un client lento non deve bloccare gli altri: oltre questi limiti la sessione viene chiusa. */
    static final int SEND_TIME_LIMIT_MS = 5_000;
    static final int BUFFER_SIZE_LIMIT = 512 * 1024;

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final ObjectWriter writer;

    public WebSocketSessionRegistry(JsonMapper jsonMapper) {
        this.writer = jsonMapper.writerFor(WsMessage.class);
    }

    public void add(WebSocketSession session) {
        sessions.put(session.getId(),
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT));
        log.info("[WS] Client connesso {} ({} attivi)", session.getId(), sessions.size());
    }

    public void remove(WebSocketSession session) {
        if (sessions.remove(session.getId()) != null) {
            log.info("[WS] Client disconnesso {} ({} attivi)", session.getId(), sessions.size());
        }
    }

    /** Invia a una sola sessione (es. snapshot alla connessione). */
    public void send(WebSocketSession session, WsMessage message) {
        WebSocketSession target = sessions.get(session.getId());
        if (target != null) {
            deliver(target, serialize(message));
        }
    }

    /** Invia a tutte le sessioni; il JSON si serializza una volta sola. */
    public void broadcast(WsMessage message) {
        if (sessions.isEmpty()) {
            return;
        }
        TextMessage text = serialize(message);
        sessions.values().forEach(session -> deliver(session, text));
    }

    public int size() {
        return sessions.size();
    }

    private TextMessage serialize(WsMessage message) {
        return new TextMessage(writer.writeValueAsString(message));
    }

    private void deliver(WebSocketSession session, TextMessage text) {
        if (!session.isOpen()) {
            remove(session);
            return;
        }
        try {
            session.sendMessage(text);
        } catch (IOException | RuntimeException e) {
            log.debug("[WS] Invio fallito a {}, chiudo la sessione: {}", session.getId(), e.getMessage());
            remove(session);
            try {
                session.close(CloseStatus.SERVER_ERROR);
            } catch (IOException ignored) {
                // già chiusa
            }
        }
    }
}
