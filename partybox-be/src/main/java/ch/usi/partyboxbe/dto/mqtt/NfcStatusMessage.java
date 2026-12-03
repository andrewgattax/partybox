package ch.usi.partyboxbe.dto.mqtt;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/** {@code alcolbox/nfc/status} (BE → A1, retained): stato dei LED del lettore. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NfcStatusMessage(State state, UUID requestId, Long expiresInS) {

    public enum State { IDLE, SIGNUP, BUSY }

    public static NfcStatusMessage idle() {
        return new NfcStatusMessage(State.IDLE, null, null);
    }

    public static NfcStatusMessage signup(UUID requestId, long expiresInS) {
        return new NfcStatusMessage(State.SIGNUP, requestId, expiresInS);
    }

    public static NfcStatusMessage busy() {
        return new NfcStatusMessage(State.BUSY, null, null);
    }
}
