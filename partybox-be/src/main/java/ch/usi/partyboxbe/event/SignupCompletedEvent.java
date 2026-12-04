package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.UserDto;
import java.util.UUID;

/** Signup riuscito: la card {@code cardUid} (forma canonica) è stata associata al nuovo utente. */
public record SignupCompletedEvent(UUID requestId, UserDto user, String cardUid) {
}
