package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.LeaderboardEntryDto;
import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.repository.LeaderboardRow;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Classifica: per ogni utente con almeno una misura, il valore della sua ultima misura in mV
 * (chi ha smaltito scende).
 * Ranking "standard competition": a pari valore stesso rank, poi si salta (1, 1, 3).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LeaderboardService {

    private final MeasurementRepository measurementRepository;
    private final Clock clock;

    public LeaderboardDto getLeaderboard() {
        return new LeaderboardDto(rank(measurementRepository.findLeaderboard()), clock.instant());
    }

    /** Assegna i rank a righe già ordinate per valore decrescente. */
    static List<LeaderboardEntryDto> rank(List<LeaderboardRow> rows) {
        List<LeaderboardEntryDto> entries = new ArrayList<>(rows.size());
        int rank = 0;
        Integer previousValue = null;
        for (int i = 0; i < rows.size(); i++) {
            LeaderboardRow row = rows.get(i);
            if (!row.lastValueMv().equals(previousValue)) {
                rank = i + 1;
                previousValue = row.lastValueMv();
            }
            AlcoholScale.Reading last = AlcoholScale.fromMillivolts(row.lastValueMv());
            entries.add(new LeaderboardEntryDto(
                    rank,
                    row.userId(),
                    row.firstName(),
                    row.lastName(),
                    row.lastValueMv(),
                    last.mgL(),
                    last.percent(),
                    row.measurementsCount(),
                    row.lastMeasuredAt()));
        }
        return List.copyOf(entries);
    }
}
