package ch.usi.partyboxbe.dto;

import ch.usi.partyboxbe.model.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;

/**
 * Utente come lo vedono eventi, display e altri service. Lo UID della card non è incluso: lo
 * espongono solo i DTO della dashboard (log registrazioni, tab Utenti).
 */
public record UserDto(long id, String firstName, String lastName, Instant createdAt) {

    public static UserDto from(User user) {
        return new UserDto(user.getId(), user.getFirstName(), user.getLastName(), user.getCreatedAt());
    }

    /** Nome da mostrare su display e feedback, es. "Mario Rossi". */
    @JsonIgnore
    public String fullName() {
        return firstName + " " + lastName;
    }
}
