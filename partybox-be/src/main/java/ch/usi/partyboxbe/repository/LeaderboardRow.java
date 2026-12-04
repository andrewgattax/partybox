package ch.usi.partyboxbe.repository;

import java.time.Instant;

/** Ultima misura di un utente (più il numero di misure), usata per costruire la leaderboard. */
public record LeaderboardRow(
        Long userId,
        String firstName,
        String lastName,
        Integer lastValueMv,
        Long measurementsCount,
        Instant lastMeasuredAt) {
}
