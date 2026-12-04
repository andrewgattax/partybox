package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.dto.validation.PersonName;

/** Body di {@code PATCH /api/users/{id}}. */
public record UserUpdateRequest(@PersonName String firstName, @PersonName String lastName) {
}
