package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.NfcScanMessage;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.MeasurementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code nfc/scan}: login con la card e avvio della misura. */
@Component
@RequiredArgsConstructor
public class NfcScanHandler implements InboundMessageHandler<NfcScanMessage> {

    private final MqttProperties props;
    private final MeasurementService measurementService;

    @Override
    public String topic() {
        return props.topics().nfcScan();
    }

    @Override
    public Class<NfcScanMessage> payloadType() {
        return NfcScanMessage.class;
    }

    @Override
    public void handle(NfcScanMessage message) {
        measurementService.onCardScanned(message.uid());
    }
}
