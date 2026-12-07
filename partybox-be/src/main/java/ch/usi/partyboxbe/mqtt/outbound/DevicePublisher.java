package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorFeedbackMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorStatusMessage;
import ch.usi.partyboxbe.mqtt.MqttGateway;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Unico punto che conosce i topic in uscita, il flag retained e la serializzazione JSON.
 * Gli status sono retained (un Arduino che si riavvia riceve subito lo stato), gli eventi no.
 * Verrà chiamato solo dai listener degli eventi di dominio.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DevicePublisher {

    private final MqttGateway gateway;
    private final MqttProperties props;
    private final JsonMapper jsonMapper;

    public void publishNfcStatus(NfcStatusMessage status) {
        send(props.topics().nfcStatus(), status, true);
    }

    public void publishSensorStatus(SensorStatusMessage status) {
        send(props.topics().sensorStatus(), status, true);
    }

    public void publishNfcFeedback(NfcFeedbackMessage feedback) {
        send(props.topics().nfcFeedback(), feedback, false);
    }

    public void publishSensorFeedback(SensorFeedbackMessage feedback) {
        send(props.topics().sensorFeedback(), feedback, false);
    }

    public void publishMeasureRequest(MeasureRequestMessage request) {
        send(props.topics().measureRequest(), request, false);
    }

    private void send(String topic, Object message, boolean retained) {
        String payload = jsonMapper.writeValueAsString(message);
        log.debug("[MQTT] {} -> {}{}", topic, payload, retained ? " (retained)" : "");
        gateway.publish(topic, retained, payload);
    }
}
