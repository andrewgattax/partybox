package ch.usi.partyboxbe.websocket;

import ch.usi.partyboxbe.config.PartyboxProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** WebSocket puro su {@code /ws} (BACKEND_SPECS.md, capitolo 8). */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    public static final String PATH = "/ws";

    private final LeaderboardWebSocketHandler handler;
    private final PartyboxProperties props;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, PATH)
                .setAllowedOriginPatterns(props.cors().allowedOriginPatterns().toArray(String[]::new));
    }
}
