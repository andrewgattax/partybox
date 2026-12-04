package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.DeviceOnlineMessage;
import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.DevicePresenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Presenza di A1 (lettore NFC). */
@Component
@RequiredArgsConstructor
public class NfcOnlineHandler implements InboundMessageHandler<DeviceOnlineMessage> {

    private final MqttProperties props;
    private final DevicePresenceService presenceService;

    @Override
    public String topic() {
        return props.topics().nfcOnline();
    }

    @Override
    public Class<DeviceOnlineMessage> payloadType() {
        return DeviceOnlineMessage.class;
    }

    @Override
    public void handle(DeviceOnlineMessage message) {
        presenceService.update(Device.NFC, message.online(), null);
    }
}
