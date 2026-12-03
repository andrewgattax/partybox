package ch.usi.partyboxbe.event;

/** Scan di una card non registrata. {@code uid} è in forma canonica. */
public record UnknownCardScannedEvent(String uid) {
}
