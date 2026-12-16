package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.model.MeasurementOverride;
import java.time.Instant;

/** Override di un utente, in mg/l e scala 0–100 come le misure. */
public record OverrideDto(long userId, double mgL, int percent, Instant updatedAt) {

    public static OverrideDto from(MeasurementOverride o) {
        AlcoholScale.Reading r = AlcoholScale.fromMillivolts(o.getValueMv());
        return new OverrideDto(o.getUserId(), r.mgL(), r.percent(), o.getUpdatedAt());
    }
}
