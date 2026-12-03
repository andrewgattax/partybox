package ch.usi.partyboxbe.dto.api;

import java.time.Instant;
import java.util.List;

/** Risposta di {@code GET /api/leaderboard}, stesso formato del messaggio WS {@code leaderboard}. */
public record LeaderboardDto(List<LeaderboardEntryDto> entries, Instant generatedAt) {
}
