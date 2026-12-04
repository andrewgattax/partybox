package ch.usi.partyboxbe.dto.mqtt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * {@code alcolbox/nfc/feedback} (BE → A1, non retained): un esito da mostrare su LED e display
 * (PROJECT_SPECS.md §5). Ogni esito ha il suo messaggio: A1 non deve dedurli dagli status.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NfcFeedbackMessage(Result result, Reason reason, String name, Double mgL) {

    public enum Result {
        /** Login accettato: parte la misura. */
        OK,
        /** Signup completato. */
        REGISTERED,
        /** Signup annullato dal client. */
        CANCELLED,
        /** Misura salvata ({@code name}, {@code mg_l}). */
        MEASURED,
        ERROR,
        /** Scan mentre il sistema non è IDLE. */
        BUSY
    }

    /** Motivo di un {@code ERROR}, serializzato in snake_case (es. {@code card_unknown}). */
    public enum Reason {
        CARD_UNKNOWN, ALREADY_REGISTERED, EXPIRED,
        /** Nessun risultato valido da A2 (timeout o valore fuori scala). */
        MEASURE_FAILED,
        /** Errore generico lato server. */
        ERROR;

        @JsonValue
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Login accettato; {@code name} è il nome da mostrare sul display (es. "Mario Rossi"). */
    public static NfcFeedbackMessage ok(String name) {
        return new NfcFeedbackMessage(Result.OK, null, name, null);
    }

    public static NfcFeedbackMessage registered(String name) {
        return new NfcFeedbackMessage(Result.REGISTERED, null, name, null);
    }

    public static NfcFeedbackMessage cancelled() {
        return new NfcFeedbackMessage(Result.CANCELLED, null, null, null);
    }

    public static NfcFeedbackMessage measured(String name, double mgL) {
        return new NfcFeedbackMessage(Result.MEASURED, null, name, mgL);
    }

    public static NfcFeedbackMessage error(Reason reason) {
        return new NfcFeedbackMessage(Result.ERROR, reason, null, null);
    }

    public static NfcFeedbackMessage busy() {
        return new NfcFeedbackMessage(Result.BUSY, null, null, null);
    }
}
