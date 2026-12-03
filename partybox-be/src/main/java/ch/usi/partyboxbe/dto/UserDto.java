package ch.usi.partyboxbe.dto;

import ch.usi.partyboxbe.model.User;
import java.time.Instant;

/**
 * Utente come lo vedono FE, eventi e altri service. Lo UID della card non è incluso:
 * resta dentro il backend.
 */
public record UserDto(long id, String firstName, String lastName, Instant createdAt) {

    public static UserDto from(User user) {
        return new UserDto(user.getId(), user.getFirstName(), user.getLastName(), user.getCreatedAt());
    }
}
