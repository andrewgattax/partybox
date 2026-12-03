package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.NfcScanMessage;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** {@code nfc/scan}: login con la card. Da collegare a MeasurementService (capitolo 6). */
@Slf4j
@Component
@RequiredArgsConstructor
public class NfcScanHandler implements InboundMessageHandler<NfcScanMessage> {

    private final MqttProperties props;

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
        log.info("[MQTT] Scan card {} (login non ancora implementato)", message.uid());
    }
}
