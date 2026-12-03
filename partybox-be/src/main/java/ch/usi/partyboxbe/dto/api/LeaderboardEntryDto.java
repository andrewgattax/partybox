package ch.usi.partyboxbe.dto.api;

import java.time.Instant;

public record LeaderboardEntryDto(
        int rank,
        long userId,
        String firstName,
        String lastName,
        int bestValueMv,
        long measurementsCount,
        Instant lastMeasuredAt) {
}
