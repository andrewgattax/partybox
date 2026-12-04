package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.User;
import java.time.Instant;

/** Riga del log registrazioni, con lo UID della card associata. */
public record RegistrationDto(long userId, String firstName, String lastName, String cardUid, Instant registeredAt) {

    public static RegistrationDto from(User user) {
        return new RegistrationDto(
                user.getId(), user.getFirstName(), user.getLastName(), user.getCardUid(), user.getCreatedAt());
    }
}
