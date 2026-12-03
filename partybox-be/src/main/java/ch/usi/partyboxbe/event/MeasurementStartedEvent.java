package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.UserDto;
import java.util.UUID;

/** Login riuscito, misura avviata per l'utente. */
public record MeasurementStartedEvent(UUID requestId, UserDto user) {
}
