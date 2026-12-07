package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.UserDto;
import java.time.Instant;
import java.util.UUID;

/** Login riuscito, misura avviata per l'utente; {@code expiresAt} è la scadenza del timeout misura. */
public record MeasurementStartedEvent(UUID requestId, UserDto user, Instant expiresAt) {
}
