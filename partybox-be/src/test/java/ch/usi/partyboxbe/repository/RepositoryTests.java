package ch.usi.partyboxbe.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.usi.partyboxbe.model.Measurement;
import ch.usi.partyboxbe.model.User;
import java.util.List;
import java.util.Set;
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

    @Test
    void leaderboardAggregatesPerUserAndExcludesUsersWithoutMeasurements() {
        User alice = users.saveAndFlush(new User("Alice", "Bianchi", "AA0000000010"));
        User bruno = users.saveAndFlush(new User("Bruno", "Verdi", "AA0000000011"));
        User carla = users.saveAndFlush(new User("Carla", "Neri", "AA0000000012"));  // nessuna misura
        User dario = users.saveAndFlush(new User("Dario", "Conti", "AA0000000013"));
        measurements.save(new Measurement(alice, 100));
        measurements.save(new Measurement(alice, 900));
        measurements.save(new Measurement(bruno, 500));
        measurements.saveAndFlush(new Measurement(dario, 900));

        // il DB di sviluppo può contenere altri dati: si guardano solo gli utenti del test
        Set<Long> ours = Set.of(alice.getId(), bruno.getId(), carla.getId(), dario.getId());
        List<LeaderboardRow> rows = measurements.findLeaderboard().stream()
                .filter(r -> ours.contains(r.userId()))
                .toList();

        // 900 a pari merito ordinati per cognome (Bianchi, Conti), poi 500
        assertThat(rows).extracting(LeaderboardRow::userId)
                .containsExactly(alice.getId(), dario.getId(), bruno.getId());
        LeaderboardRow aliceRow = rows.getFirst();
        assertThat(aliceRow.bestValueMv()).isEqualTo(900);
        assertThat(aliceRow.measurementsCount()).isEqualTo(2L);
        assertThat(aliceRow.lastMeasuredAt()).isNotNull();
        assertThat(aliceRow.firstName()).isEqualTo("Alice");
        assertThat(aliceRow.lastName()).isEqualTo("Bianchi");
    }
}
