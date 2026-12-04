package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.User;
import java.time.Instant;

/** Riga del log registrazioni. */
public record RegistrationDto(long userId, String firstName, String lastName, Instant registeredAt) {

    public static RegistrationDto from(User user) {
        return new RegistrationDto(user.getId(), user.getFirstName(), user.getLastName(), user.getCreatedAt());
    }
}
