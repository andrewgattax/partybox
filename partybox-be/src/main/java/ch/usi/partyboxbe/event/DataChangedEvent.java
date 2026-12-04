package ch.usi.partyboxbe.event;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** Dati modificati dalla dashboard (utente rinominato o eliminato, reset). */
public record DataChangedEvent(Scope scope) {

    public enum Scope {
        /** Utenti (e quindi anche le loro misure). */
        USERS,
        /** Solo misure. */
        MEASUREMENTS;

        @JsonValue
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
