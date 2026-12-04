package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.UserDto;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;
import java.util.UUID;

/**
 * Misura conclusa senza un valore salvato. Con {@code SENSOR_NOT_READY} la misura non è mai partita
 * e {@code requestId} è null.
 */
public record MeasurementFailedEvent(UUID requestId, UserDto user, Reason reason) {

    public enum Reason {
        /** A2 non ha risposto entro {@code partybox.measurement.timeout}. */
        TIMEOUT,
        /** A2 ha risposto con un valore fuori scala. */
        INVALID_VALUE,
        /** A2 offline o ancora in riscaldamento: la misura non è partita. */
        SENSOR_NOT_READY;

        @JsonValue
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
