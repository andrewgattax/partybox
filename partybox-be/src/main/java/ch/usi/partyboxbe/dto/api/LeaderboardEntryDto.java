package ch.usi.partyboxbe.dto.api;

import java.time.Instant;

public record LeaderboardEntryDto(
        int rank,
        long userId,
        String firstName,
        String lastName,
        int lastValueMv,
        double lastMgL,
        int lastPercent,
        long measurementsCount,
        Instant lastMeasuredAt) {
}
