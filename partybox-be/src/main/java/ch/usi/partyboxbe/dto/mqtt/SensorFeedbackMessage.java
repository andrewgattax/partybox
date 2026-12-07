package ch.usi.partyboxbe.dto.mqtt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * {@code alcolbox/sensor/feedback} (BE → A2, non retained): esito della misura per LED e display di A2
 * (PROJECT_SPECS.md §5). Come per A1, ogni esito ha il suo messaggio.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SensorFeedbackMessage(Result result, Reason reason, String name, Double mgL) {

    public enum Result {
        /** Misura salvata ({@code name}, {@code mg_l}). */
        MEASURED,
        ERROR
    }

    /** Motivo di un {@code ERROR}, serializzato in snake_case. */
    public enum Reason {
        /** Nessun risultato valido entro il timeout (anche perché l'utente non ha soffiato) o valore non valido. */
        MEASURE_FAILED;

        @JsonValue
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static SensorFeedbackMessage measured(String name, double mgL) {
        return new SensorFeedbackMessage(Result.MEASURED, null, name, mgL);
    }

    public static SensorFeedbackMessage measureFailed() {
        return new SensorFeedbackMessage(Result.ERROR, Reason.MEASURE_FAILED, null, null);
    }
}
