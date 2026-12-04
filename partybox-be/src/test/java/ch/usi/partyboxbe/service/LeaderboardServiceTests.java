package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.LeaderboardEntryDto;
import ch.usi.partyboxbe.repository.LeaderboardRow;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LeaderboardServiceTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");

    @Mock MeasurementRepository measurementRepository;

    @Test
    void tiesShareRankAndNextRankIsSkipped() {
        List<LeaderboardEntryDto> entries = LeaderboardService.rank(List.of(
                row(1, 900), row(2, 900), row(3, 500), row(4, 500), row(5, 100)));

        assertThat(entries).extracting(LeaderboardEntryDto::rank).containsExactly(1, 1, 3, 3, 5);
    }

    @Test
    void distinctValuesGetConsecutiveRanks() {
        assertThat(LeaderboardService.rank(List.of(row(1, 3), row(2, 2), row(3, 1))))
                .extracting(LeaderboardEntryDto::rank)
                .containsExactly(1, 2, 3);
    }

    @Test
    void emptyLeaderboard() {
        assertThat(LeaderboardService.rank(List.of())).isEmpty();
    }

    @Test
    void getLeaderboardMapsRowsAndStampsGenerationTime() {
        Instant measuredAt = NOW.minusSeconds(60);
        when(measurementRepository.findLeaderboard()).thenReturn(List.of(
                new LeaderboardRow(42L, "Mario", "Rossi", 1234, 3L, measuredAt)));
        var service = new LeaderboardService(measurementRepository, Clock.fixed(NOW, ZoneOffset.UTC));

        LeaderboardDto dto = service.getLeaderboard();

        assertThat(dto.generatedAt()).isEqualTo(NOW);
        assertThat(dto.entries()).containsExactly(
                new LeaderboardEntryDto(1, 42L, "Mario", "Rossi", 1234, 0.69, 32, 3L, measuredAt));
    }

    private static LeaderboardRow row(long userId, int lastValueMv) {
        return new LeaderboardRow(userId, "Nome" + userId, "Cognome" + userId, lastValueMv, 1L, NOW);
    }
}
