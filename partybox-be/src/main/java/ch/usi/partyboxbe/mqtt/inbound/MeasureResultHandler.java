package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.MeasureResultMessage;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.MeasurementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code measure/result}: misura completata da A2. */
@Component
@RequiredArgsConstructor
public class MeasureResultHandler implements InboundMessageHandler<MeasureResultMessage> {

    private final MqttProperties props;
    private final MeasurementService measurementService;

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
        measurementService.onMeasureResult(message);
    }
}
