package ch.usi.partyboxbe.exception;

/** Un campo non valido nella risposta {@code validation_failed}. {@code field} è in snake_case. */
public record FieldViolation(String field, String message) {
}
