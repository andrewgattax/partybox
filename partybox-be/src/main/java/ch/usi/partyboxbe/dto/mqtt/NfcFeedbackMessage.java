package ch.usi.partyboxbe.dto.mqtt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** {@code alcolbox/nfc/feedback} (BE → A1, non retained): esito breve di uno scan. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NfcFeedbackMessage(Result result, Reason reason, String name) {

    public enum Result { OK, ERROR, BUSY }

    /** Motivo di un {@code ERROR}, serializzato in snake_case (es. {@code card_unknown}). */
    public enum Reason {
        CARD_UNKNOWN, ALREADY_REGISTERED, EXPIRED,
        /** Errore generico lato server. */
        ERROR;

        @JsonValue
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Scan accettato; {@code name} è il nome da mostrare sul display (es. "Mario Rossi"). */
    public static NfcFeedbackMessage ok(String name) {
        return new NfcFeedbackMessage(Result.OK, null, name);
    }

    public static NfcFeedbackMessage error(Reason reason) {
        return new NfcFeedbackMessage(Result.ERROR, reason, null);
    }

    public static NfcFeedbackMessage busy() {
        return new NfcFeedbackMessage(Result.BUSY, null, null);
    }
}
