package ch.usi.partyboxbe.mqtt;

import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.context.event.EventListener;
import org.springframework.integration.mqtt.event.MqttConnectionFailedEvent;
import org.springframework.integration.mqtt.event.MqttSubscribedEvent;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.stereotype.Component;

/**
 * Componente {@code mqtt} di {@code /actuator/health}: UP quando l'adapter in ingresso è
 * connesso e iscritto ai topic degli Arduino. L'adapter Paho non espone lo stato della
 * connessione, quindi lo si ricava dai suoi eventi (iscrizione / connessione persa).
 * Gli eventi del client in uscita sono ignorati: si connette solo al primo publish.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MqttHealthIndicator extends AbstractHealthIndicator {

    private final MqttProperties props;
    /** {@code null} = connesso; altrimenti il motivo per cui non lo è. */
    private final AtomicReference<String> problem = new AtomicReference<>("non ancora connesso");

    @EventListener
    public void onSubscribed(MqttSubscribedEvent event) {
        if (event.getSource() instanceof MqttPahoMessageDrivenChannelAdapter) {
            problem.set(null);
        }
    }

    @EventListener
    public void onConnectionFailed(MqttConnectionFailedEvent event) {
        if (event.getSource() instanceof MqttPahoMessageDrivenChannelAdapter) {
            Throwable cause = event.getCause();
            problem.set(cause != null && cause.getMessage() != null ? cause.getMessage() : "connessione persa");
        }
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        builder.withDetail("broker", props.brokerUrl());
        String current = problem.get();
        if (current == null) {
            builder.up();
        } else {
            builder.down().withDetail("error", current);
        }
    }
}
