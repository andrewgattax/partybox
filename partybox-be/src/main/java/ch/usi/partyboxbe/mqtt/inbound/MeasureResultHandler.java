package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.MeasureResultMessage;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** {@code measure/result}: misura completata da A2. Da collegare a MeasurementService (capitolo 6). */
@Slf4j
@Component
@RequiredArgsConstructor
public class MeasureResultHandler implements InboundMessageHandler<MeasureResultMessage> {

    private final MqttProperties props;

    @Override
    public String topic() {
        return props.topics().measureResult();
    }

    @Override
    public Class<MeasureResultMessage> payloadType() {
        return MeasureResultMessage.class;
    }

    @Override
    public void handle(MeasureResultMessage message) {
        log.info("[MQTT] Risultato misura utente {}: {} mV (richiesta {}, non ancora implementato)",
                message.userId(), message.valueMv(), message.requestId());
    }
}
