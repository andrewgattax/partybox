package ch.usi.partyboxbe.repository;

import ch.usi.partyboxbe.model.Measurement;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeasurementRepository extends JpaRepository<Measurement, Long> {
}
