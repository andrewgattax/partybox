package ch.usi.partyboxbe.mqtt;

import org.springframework.integration.annotation.MessagingGateway;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.handler.annotation.Header;

/** Punto unico per pubblicare messaggi MQTT dal backend. */
@MessagingGateway(defaultRequestChannel = "mqttOutboundChannel")
public interface MqttGateway {

    /** Pubblica un evento (non retained), es. comandi di misura e feedback. */
    void publish(@Header(MqttHeaders.TOPIC) String topic, String payload);

    /** Pubblica con flag retained esplicito, es. gli status dei dispositivi. */
    void publish(
            @Header(MqttHeaders.TOPIC) String topic,
            @Header(MqttHeaders.RETAINED) boolean retained,
            String payload);
}
