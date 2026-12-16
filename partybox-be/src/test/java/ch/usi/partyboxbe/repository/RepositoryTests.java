package ch.usi.partyboxbe.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.usi.partyboxbe.model.Measurement;
import ch.usi.partyboxbe.model.MeasurementOverride;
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
    @Autowired MeasurementOverrideRepository overrides;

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
    void leaderboardUsesLastMeasurementPerUserAndExcludesUsersWithoutMeasurements() {
        User alice = users.saveAndFlush(new User("Alice", "Bianchi", "AA0000000010"));
        User bruno = users.saveAndFlush(new User("Bruno", "Verdi", "AA0000000011"));
        User carla = users.saveAndFlush(new User("Carla", "Neri", "AA0000000012"));  // nessuna misura
        User dario = users.saveAndFlush(new User("Dario", "Conti", "AA0000000013"));
        User elena = users.saveAndFlush(new User("Elena", "Bassi", "AA0000000014"));
        measurements.saveAndFlush(new Measurement(alice, 900));
        measurements.saveAndFlush(new Measurement(alice, 100));   // ha smaltito: conta l'ultima
        measurements.saveAndFlush(new Measurement(bruno, 500));
        measurements.saveAndFlush(new Measurement(dario, 200));
        measurements.saveAndFlush(new Measurement(dario, 900));   // è salito: conta l'ultima
        measurements.saveAndFlush(new Measurement(elena, 900));

        // il DB di sviluppo può contenere altri dati: si guardano solo gli utenti del test
        Set<Long> ours = Set.of(alice.getId(), bruno.getId(), carla.getId(), dario.getId(), elena.getId());
        List<LeaderboardRow> rows = measurements.findLeaderboard().stream()
                .filter(r -> ours.contains(r.userId()))
                .toList();

        // 900 a pari merito ordinati per cognome (Bassi, Conti), poi 500, poi Alice scesa a 100
        assertThat(rows).extracting(LeaderboardRow::userId)
                .containsExactly(elena.getId(), dario.getId(), bruno.getId(), alice.getId());
        assertThat(rows).extracting(LeaderboardRow::lastValueMv).containsExactly(900, 900, 500, 100);
        LeaderboardRow aliceRow = rows.getLast();
        assertThat(aliceRow.measurementsCount()).isEqualTo(2L);
        assertThat(aliceRow.lastMeasuredAt()).isNotNull();
        assertThat(aliceRow.firstName()).isEqualTo("Alice");
        assertThat(aliceRow.lastName()).isEqualTo("Bianchi");
    }

    @Test
    void recentActivityIsNewestFirstWithUsersLoaded() {
        User a = users.saveAndFlush(new User("Prima", "Persona", "AA0000000020"));
        User b = users.saveAndFlush(new User("Seconda", "Persona", "AA0000000021"));
        measurements.saveAndFlush(new Measurement(a, 100));
        measurements.saveAndFlush(new Measurement(b, 200));

        var recentUsers = users.findByOrderByCreatedAtDescIdDesc(org.springframework.data.domain.Limit.of(2));
        assertThat(recentUsers).extracting(User::getId).containsExactly(b.getId(), a.getId());

        var recent = measurements.findByOrderByMeasuredAtDescIdDesc(org.springframework.data.domain.Limit.of(2));
        assertThat(recent).extracting(Measurement::getValueMv).containsExactly(200, 100);
        assertThat(recent.getFirst().getUser().getFirstName()).isEqualTo("Seconda");
    }

    @Test
    void summariesIncludeUsersWithoutMeasurements() {
        User with = users.saveAndFlush(new User("Con", "Misure", "AA0000000030"));
        User without = users.saveAndFlush(new User("Senza", "Misure", "AA0000000031"));
        measurements.save(new Measurement(with, 500));
        measurements.saveAndFlush(new Measurement(with, 900));

        var byId = users.findSummaries().stream()
                .collect(java.util.stream.Collectors.toMap(UserSummaryRow::userId, r -> r));

        assertThat(byId.get(with.getId()).cardUid()).isEqualTo("AA0000000030");
        assertThat(byId.get(with.getId()).measurementsCount()).isEqualTo(2L);
        assertThat(byId.get(with.getId()).bestValueMv()).isEqualTo(900);
        assertThat(byId.get(without.getId()).measurementsCount()).isZero();
        assertThat(byId.get(without.getId()).bestValueMv()).isNull();
    }

    @Test
    void deleteByUserIdRemovesOnlyThatUsersMeasurements() {
        User a = users.saveAndFlush(new User("A", "A", "AA0000000040"));
        User b = users.saveAndFlush(new User("B", "B", "AA0000000041"));
        measurements.save(new Measurement(a, 100));
        measurements.saveAndFlush(new Measurement(b, 200));

        assertThat(measurements.deleteByUserId(a.getId())).isEqualTo(1);

        assertThat(measurements.findAll()).extracting(m -> m.getUser().getId()).contains(b.getId()).doesNotContain(a.getId());
    }

    @Test
    void overrideIsKeyedByUser() {
        User user = users.saveAndFlush(new User("Mario", "Rossi", "AA0000000040"));
        overrides.saveAndFlush(new MeasurementOverride(user, 1475));

        assertThat(overrides.findById(user.getId())).get().satisfies(found -> {
            assertThat(found.getValueMv()).isEqualTo(1475);
            assertThat(found.getUpdatedAt()).isNotNull();
        });
    }
}
