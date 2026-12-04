package ch.usi.partyboxbe.repository;

import ch.usi.partyboxbe.model.Measurement;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface MeasurementRepository extends JpaRepository<Measurement, Long> {

    /**
     * Una riga per ogni utente con almeno una misura: la sua <b>ultima</b> misura (istante più recente,
     * a pari istante id più alto), ordinate per valore decrescente (a parità: cognome, nome, id, così
     * l'ordine è stabile).
     */
    @Query("""
            select new ch.usi.partyboxbe.repository.LeaderboardRow(
                u.id, u.firstName, u.lastName, m.valueMv,
                (select count(c) from Measurement c where c.user = u),
                m.measuredAt)
            from Measurement m join m.user u
            where not exists (
                select 1 from Measurement n
                where n.user = u
                  and (n.measuredAt > m.measuredAt or (n.measuredAt = m.measuredAt and n.id > m.id)))
            order by m.valueMv desc, u.lastName, u.firstName, u.id
            """)
    List<LeaderboardRow> findLeaderboard();

    /** Elimina tutte le misure di un utente. */
    @Modifying
    @Query("delete from Measurement m where m.user.id = :userId")
    int deleteByUserId(@Param("userId") long userId);

    /** Ultime misure con il loro utente (una sola query), più recenti prima. */
    @EntityGraph(attributePaths = "user")
    List<Measurement> findByOrderByMeasuredAtDescIdDesc(Limit limit);
}
