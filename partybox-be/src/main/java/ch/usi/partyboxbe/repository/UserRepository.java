package ch.usi.partyboxbe.repository;

import ch.usi.partyboxbe.model.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByCardUid(String cardUid);

    boolean existsByCardUid(String cardUid);
}
