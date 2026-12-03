package ch.usi.partyboxbe.mqtt.outbound;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.mqtt.event.MqttConnectionFailedEvent;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.support.ErrorMessage;
import org.springframework.stereotype.Component;

/** Logga gli errori MQTT che non arrivano a nessun chiamante. */
@Slf4j
@Component
public class MqttErrorLogger {

    @ServiceActivator(inputChannel = "mqttErrorChannel")
    public void onPublishError(ErrorMessage error) {
        Throwable cause = error.getPayload();
        Object failed = cause instanceof MessagingException me && me.getFailedMessage() != null
                ? me.getFailedMessage().getPayload()
                : "?";
        log.error("[MQTT] Pubblicazione fallita ({}): {}", failed, cause.getMessage(), cause);
    }

    @EventListener
    public void onConnectionFailed(MqttConnectionFailedEvent event) {
        log.warn("[MQTT] Connessione al broker persa o fallita: {}",
                event.getCause() != null ? event.getCause().getMessage() : "motivo sconosciuto");
    }
}
