package ch.usi.partyboxbe.repository;

import ch.usi.partyboxbe.model.MeasurementOverride;
import org.springframework.data.jpa.repository.JpaRepository;

/** Override delle misure, per id utente. */
public interface MeasurementOverrideRepository extends JpaRepository<MeasurementOverride, Long> {
}
