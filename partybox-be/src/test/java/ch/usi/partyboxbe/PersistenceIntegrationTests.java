package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.usi.partyboxbe.model.Measurement;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

/** Richiede MySQL di compose.yaml in esecuzione. Ogni test fa rollback. */
@SpringBootTest
@Transactional
class PersistenceIntegrationTests {

    @Autowired UserRepository users;
    @Autowired MeasurementRepository measurements;

    @Test
    void savesUserAndMeasurement() {
        User user = users.saveAndFlush(new User("Mario", "Rossi", "TEST04A1B2C3"));
        Measurement m = measurements.saveAndFlush(new Measurement(user, 1234));

        assertThat(users.findByCardUid("TEST04A1B2C3")).get().extracting(User::getId).isEqualTo(user.getId());
        assertThat(user.getCreatedAt()).isNotNull();
        assertThat(measurements.findById(m.getId())).get()
                .satisfies(found -> {
                    assertThat(found.getValueMv()).isEqualTo(1234);
                    assertThat(found.getUser().getId()).isEqualTo(user.getId());
                    assertThat(found.getMeasuredAt()).isNotNull();
                });
    }

    @Test
    void cardUidIsUnique() {
        users.saveAndFlush(new User("Mario", "Rossi", "TESTDUP"));
        assertThatThrownBy(() -> users.saveAndFlush(new User("Luigi", "Verdi", "TESTDUP")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
