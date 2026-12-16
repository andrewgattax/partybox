package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.repository.UserSummaryRow;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Riga di {@code GET /api/users}. {@code best_*} assenti se l'utente non ha misure, {@code override_*}
 * assenti se non c'è un override.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserSummaryDto(
        long userId,
        String firstName,
        String lastName,
        String cardUid,
        Instant registeredAt,
        long measurementsCount,
        Double bestMgL,
        Integer bestPercent,
        Double overrideMgL,
        Integer overridePercent) {

    /** @param overrideMv valore dell'override in mV, null se assente */
    public static UserSummaryDto from(UserSummaryRow row, Integer overrideMv) {
        AlcoholScale.Reading override = overrideMv == null ? null : AlcoholScale.fromMillivolts(overrideMv);
        AlcoholScale.Reading best = row.bestValueMv() == null ? null : AlcoholScale.fromMillivolts(row.bestValueMv());
        return new UserSummaryDto(
                row.userId(),
                row.firstName(),
                row.lastName(),
                row.cardUid(),
                row.registeredAt(),
                row.measurementsCount(),
                best == null ? null : best.mgL(),
                best == null ? null : best.percent(),
                override == null ? null : override.mgL(),
                override == null ? null : override.percent());
    }
}
