package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.DeviceOnlineMessage;
import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.DevicePresenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Presenza di A2 (etilometro). */
@Component
@RequiredArgsConstructor
public class SensorOnlineHandler implements InboundMessageHandler<DeviceOnlineMessage> {

    private final MqttProperties props;
    private final DevicePresenceService presenceService;

    @Override
    public String topic() {
        return props.topics().sensorOnline();
    }

    @Override
    public Class<DeviceOnlineMessage> payloadType() {
        return DeviceOnlineMessage.class;
    }

    @Override
    public void handle(DeviceOnlineMessage message) {
        presenceService.update(Device.SENSOR, message.online(), message.ready());
    }
}
