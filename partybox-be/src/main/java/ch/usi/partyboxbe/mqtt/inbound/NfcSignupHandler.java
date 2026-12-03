package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.NfcSignupMessage;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** {@code nfc/signup}: card da associare al signup in corso. Da collegare a SignupService (capitolo 7). */
@Slf4j
@Component
@RequiredArgsConstructor
public class NfcSignupHandler implements InboundMessageHandler<NfcSignupMessage> {

    private final MqttProperties props;

    @Override
    public String topic() {
        return props.topics().nfcSignup();
    }

    @Override
    public Class<NfcSignupMessage> payloadType() {
        return NfcSignupMessage.class;
    }

    @Override
    public void handle(NfcSignupMessage message) {
        log.info("[MQTT] Scan signup {} per richiesta {} (signup non ancora implementato)",
                message.uid(), message.requestId());
    }
}
