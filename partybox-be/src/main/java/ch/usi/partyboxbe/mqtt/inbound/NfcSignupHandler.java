package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.dto.mqtt.NfcSignupMessage;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.SignupService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code nfc/signup}: card da associare al signup in corso. */
@Component
@RequiredArgsConstructor
public class NfcSignupHandler implements InboundMessageHandler<NfcSignupMessage> {

    private final MqttProperties props;
    private final SignupService signupService;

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
        signupService.onCardScanned(message);
    }
}
