package ch.usi.partyboxbe.mqtt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Riceve i messaggi MQTT degli Arduino. Per ora li logga soltanto: la logica di
 * login, signup e misura (PROJECT_SPECS.md, sezione 3) verrà agganciata qui.
 */
@Slf4j
@Component
public class MqttInboundListener {

    @ServiceActivator(inputChannel = "mqttInboundChannel")
    public void onMessage(@Header(MqttHeaders.RECEIVED_TOPIC) String topic, @Payload String payload) {
        log.info("[MQTT] {} <- {}", topic, payload);
    }
}
