package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.repository.UserSummaryRow;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/** Riga di {@code GET /api/users}. {@code best_*} assenti se l'utente non ha misure. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserSummaryDto(
        long userId,
        String firstName,
        String lastName,
        String cardUid,
        Instant registeredAt,
        long measurementsCount,
        Double bestMgL,
        Integer bestPercent) {

    public static UserSummaryDto from(UserSummaryRow row) {
        AlcoholScale.Reading best = row.bestValueMv() == null ? null : AlcoholScale.fromMillivolts(row.bestValueMv());
        return new UserSummaryDto(
                row.userId(),
                row.firstName(),
                row.lastName(),
                row.cardUid(),
                row.registeredAt(),
                row.measurementsCount(),
                best == null ? null : best.mgL(),
                best == null ? null : best.percent());
    }
}
