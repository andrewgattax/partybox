package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.model.Measurement;
import java.time.Instant;

/** Riga del log misure (nuove entrate in classifica). */
public record MeasurementLogDto(
        long measurementId,
        long userId,
        String firstName,
        String lastName,
        int valueMv,
        double mgL,
        int percent,
        Instant measuredAt) {

    public static MeasurementLogDto from(Measurement m) {
        AlcoholScale.Reading r = AlcoholScale.fromMillivolts(m.getValueMv());
        return new MeasurementLogDto(m.getId(), m.getUser().getId(), m.getUser().getFirstName(),
                m.getUser().getLastName(), m.getValueMv(), r.mgL(), r.percent(), m.getMeasuredAt());
    }
}
