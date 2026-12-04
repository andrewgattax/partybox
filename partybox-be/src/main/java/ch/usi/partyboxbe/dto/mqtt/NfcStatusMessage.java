package ch.usi.partyboxbe.dto.mqtt;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * {@code alcolbox/nfc/status} (BE → A1, retained): stato dei LED e del display del lettore.
 * {@code name} è chi si sta registrando ({@code SIGNUP}) o chi sta soffiando ({@code BUSY}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NfcStatusMessage(State state, UUID requestId, Long expiresInS, Long userId, String name) {

    public enum State { IDLE, SIGNUP, BUSY }

    public static NfcStatusMessage idle() {
        return new NfcStatusMessage(State.IDLE, null, null, null, null);
    }

    public static NfcStatusMessage signup(UUID requestId, long expiresInS, String name) {
        return new NfcStatusMessage(State.SIGNUP, requestId, expiresInS, null, name);
    }

    public static NfcStatusMessage busy(long userId, String name) {
        return new NfcStatusMessage(State.BUSY, null, null, userId, name);
    }
}
