package ch.usi.partyboxbe.dto.api;

import java.time.Instant;
import java.util.UUID;

/** Signup avviato: è anche il payload dell'evento SSE {@code waiting}. */
public record SignupTicket(UUID requestId, Instant expiresAt) {
}
