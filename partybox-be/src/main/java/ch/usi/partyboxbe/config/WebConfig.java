package ch.usi.partyboxbe.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS per l'API REST (il FE Vite gira su un'altra porta). Le origini del WebSocket si
 * configurano in {@link ch.usi.partyboxbe.websocket.WebSocketConfig} con la stessa property.
 * Abilita le property qui perché i test {@code @WebMvcTest} caricano i WebMvcConfigurer.
 */
@Configuration
@EnableConfigurationProperties(PartyboxProperties.class)
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final PartyboxProperties props;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(props.cors().allowedOriginPatterns().toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("Content-Type", "Accept")
                .maxAge(3600);
    }
}
