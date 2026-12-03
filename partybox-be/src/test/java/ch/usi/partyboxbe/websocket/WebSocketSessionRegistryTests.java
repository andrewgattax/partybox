package ch.usi.partyboxbe.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.ws.WsMessage.WsCardUnknown;
import ch.usi.partyboxbe.support.TestJson;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

class WebSocketSessionRegistryTests {

    WebSocketSessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new WebSocketSessionRegistry(TestJson.mapper());
    }

    @Test
    void broadcastReachesEveryOpenSession() throws Exception {
        WebSocketSession a = session("a");
        WebSocketSession b = session("b");
        registry.add(a);
        registry.add(b);

        registry.broadcast(new WsCardUnknown("04A1B2C3"));

        TextMessage expected = new TextMessage("{\"type\":\"card_unknown\",\"uid\":\"04A1B2C3\"}");
        verify(a).sendMessage(expected);
        verify(b).sendMessage(expected);
    }

    @Test
    void sendTargetsOnlyOneSession() throws Exception {
        WebSocketSession a = session("a");
        WebSocketSession b = session("b");
        registry.add(a);
        registry.add(b);

        registry.send(a, new WsCardUnknown("04A1B2C3"));

        verify(a).sendMessage(any());
        verify(b, never()).sendMessage(any());
    }

    @Test
    void failingSessionIsClosedAndRemovedWithoutAffectingOthers() throws Exception {
        WebSocketSession broken = session("broken");
        WebSocketSession ok = session("ok");
        doThrow(new IOException("broken pipe")).when(broken).sendMessage(any());
        registry.add(broken);
        registry.add(ok);

        registry.broadcast(new WsCardUnknown("04A1B2C3"));

        verify(ok).sendMessage(any());
        verify(broken).close(CloseStatus.SERVER_ERROR);
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void closedSessionIsDroppedOnNextBroadcast() throws Exception {
        WebSocketSession closed = session("closed");
        when(closed.isOpen()).thenReturn(false);
        registry.add(closed);

        registry.broadcast(new WsCardUnknown("04A1B2C3"));

        verify(closed, never()).sendMessage(any());
        assertThat(registry.size()).isZero();
    }

    @Test
    void removeIsIdempotent() {
        WebSocketSession a = session("a");
        registry.add(a);

        registry.remove(a);
        registry.remove(a);

        assertThat(registry.size()).isZero();
    }

    private static WebSocketSession session(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
