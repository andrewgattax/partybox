package ch.usi.partyboxbe.event;

import java.util.UUID;

/** Nessuna card scansionata entro {@code partybox.signup.timeout}. */
public record SignupExpiredEvent(UUID requestId) {
}
