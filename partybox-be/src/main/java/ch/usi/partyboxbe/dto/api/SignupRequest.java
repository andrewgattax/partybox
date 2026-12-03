package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.dto.validation.PersonName;

/** Body di {@code POST /api/signup}. */
public record SignupRequest(@PersonName String firstName, @PersonName String lastName) {
}
