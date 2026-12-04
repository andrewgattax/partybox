package ch.usi.partyboxbe.repository;

import java.time.Instant;

/** Utente con le sue statistiche, per il tab Utenti della dashboard. {@code bestValueMv} null se nessuna misura. */
public record UserSummaryRow(
        Long userId, String firstName, String lastName, String cardUid, Instant registeredAt, Long measurementsCount, Integer bestValueMv) {
}
