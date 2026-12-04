package ch.usi.partyboxbe.repository;

import ch.usi.partyboxbe.model.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByCardUid(String cardUid);

    boolean existsByCardUid(String cardUid);

    /** Tutti gli utenti con numero di misure e valore migliore, più recenti prima. */
    @Query("""
            select new ch.usi.partyboxbe.repository.UserSummaryRow(
                u.id, u.firstName, u.lastName, u.cardUid, u.createdAt, count(m), max(m.valueMv))
            from User u left join Measurement m on m.user = u
            group by u.id, u.firstName, u.lastName, u.cardUid, u.createdAt
            order by u.createdAt desc, u.id desc
            """)
    List<UserSummaryRow> findSummaries();

    /** Ultime registrazioni, più recenti prima. */
    List<User> findByOrderByCreatedAtDescIdDesc(Limit limit);
}
