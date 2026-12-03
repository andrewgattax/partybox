package ch.usi.partyboxbe.event;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;
import java.util.UUID;

/** Signup concluso senza creare l'utente. */
public record SignupFailedEvent(UUID requestId, Reason reason) {

    public enum Reason {
        /** La card scansionata è già associata a un altro utente. */
        ALREADY_REGISTERED,
        /** Errore inatteso durante la registrazione (es. DB non raggiungibile). */
        INTERNAL_ERROR;

        @JsonValue
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
