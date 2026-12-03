package ch.usi.partyboxbe.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.usi.partyboxbe.model.Measurement;
import ch.usi.partyboxbe.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Repository contro il MySQL di compose.yaml (niente DB in memoria: si testa lo schema reale).
 * Ogni test fa rollback.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RepositoryTests {

    @Autowired UserRepository users;
    @Autowired MeasurementRepository measurements;

    @Test
    void findsUserByCard() {
        User user = users.saveAndFlush(new User("Mario", "Rossi", "AA0000000001"));

        assertThat(users.findByCardUid("AA0000000001")).get().extracting(User::getId).isEqualTo(user.getId());
        assertThat(users.existsByCardUid("AA0000000001")).isTrue();
        assertThat(users.existsByCardUid("AA0000000002")).isFalse();
        assertThat(user.getCreatedAt()).isNotNull();
    }

    @Test
    void cardUidIsUnique() {
        users.saveAndFlush(new User("Mario", "Rossi", "AA00000000FF"));

        assertThatThrownBy(() -> users.saveAndFlush(new User("Luigi", "Verdi", "AA00000000FF")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void savesMeasurementForUser() {
        User user = users.saveAndFlush(new User("Mario", "Rossi", "AA0000000003"));
        Measurement m = measurements.saveAndFlush(new Measurement(user, 1234));

        assertThat(measurements.findById(m.getId())).get().satisfies(found -> {
            assertThat(found.getValueMv()).isEqualTo(1234);
            assertThat(found.getUser().getId()).isEqualTo(user.getId());
            assertThat(found.getMeasuredAt()).isNotNull();
        });
    }
}
