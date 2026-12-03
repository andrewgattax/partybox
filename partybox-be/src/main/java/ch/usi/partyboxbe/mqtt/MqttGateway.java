package ch.usi.partyboxbe.mqtt;

import org.springframework.integration.annotation.MessagingGateway;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.handler.annotation.Header;

/**
 * Accesso grezzo al broker. Il codice applicativo usa
 * {@link ch.usi.partyboxbe.mqtt.outbound.DevicePublisher}, che conosce topic e payload.
 * Gli errori di pubblicazione finiscono su {@code mqttErrorChannel} (loggati) e non
 * arrivano al chiamante: le notifiche ai dispositivi sono best-effort.
 */
@MessagingGateway(defaultRequestChannel = "mqttOutboundChannel", errorChannel = "mqttErrorChannel")
public interface MqttGateway {

    /** Pubblica un evento (non retained), es. comandi di misura e feedback. */
    void publish(@Header(MqttHeaders.TOPIC) String topic, String payload);

    /** Pubblica con flag retained esplicito, es. gli status dei dispositivi. */
    void publish(
            @Header(MqttHeaders.TOPIC) String topic,
            @Header(MqttHeaders.RETAINED) boolean retained,
            String payload);
}
