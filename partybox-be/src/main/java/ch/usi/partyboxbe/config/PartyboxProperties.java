package ch.usi.partyboxbe.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configurazione applicativa ({@code partybox.*} in application.yaml).
 * La parte MQTT sta in {@link ch.usi.partyboxbe.mqtt.MqttProperties} ({@code partybox.mqtt.*}).
 * Valori non validi fanno fallire l'avvio.
 */
@Validated
@ConfigurationProperties(prefix = "partybox")
public record PartyboxProperties(
        @NotNull @Valid Signup signup,
        @NotNull @Valid Measurement measurement,
        @NotNull @Valid Cors cors) {

    /**
     * Signup: tempo massimo di attesa dello scan della card e intervallo del heartbeat SSE
     * (serve a scoprire che il client ha chiuso lo stream: Tomcat se ne accorge solo scrivendo).
     */
    public record Signup(
            @NotNull @DurationMin(seconds = 1) Duration timeout,
            @NotNull @DurationMin(millis = 100) Duration heartbeat) {}

    /** Misurazione: tempo massimo di attesa del risultato da A2. */
    public record Measurement(@NotNull @DurationMin(seconds = 1) Duration timeout) {}

    /** Origini ammesse per REST e WebSocket (es. Vite dev server). */
    public record Cors(@NotEmpty List<@NotEmpty String> allowedOrigins) {}
}
