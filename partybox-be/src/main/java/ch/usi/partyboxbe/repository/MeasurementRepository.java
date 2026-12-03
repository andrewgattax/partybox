package ch.usi.partyboxbe.repository;

import ch.usi.partyboxbe.model.Measurement;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MeasurementRepository extends JpaRepository<Measurement, Long> {

    /**
     * Una riga per ogni utente con almeno una misura, ordinate per valore migliore decrescente
     * (a parità: cognome, nome, id, così l'ordine è stabile).
     */
    @Query("""
            select new ch.usi.partyboxbe.repository.LeaderboardRow(
                u.id, u.firstName, u.lastName, max(m.valueMv), count(m), max(m.measuredAt))
            from Measurement m join m.user u
            group by u.id, u.firstName, u.lastName
            order by max(m.valueMv) desc, u.lastName, u.firstName, u.id
            """)
    List<LeaderboardRow> findLeaderboard();
}
