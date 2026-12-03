package ch.usi.partyboxbe.repository;

import java.time.Instant;

/** Aggregato per utente calcolato dal DB, usato per costruire la leaderboard. */
public record LeaderboardRow(
        Long userId,
        String firstName,
        String lastName,
        Integer bestValueMv,
        Long measurementsCount,
        Instant lastMeasuredAt) {
}
