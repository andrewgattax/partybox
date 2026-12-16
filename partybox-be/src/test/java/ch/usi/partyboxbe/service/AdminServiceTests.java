package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.api.UserSummaryDto;
import ch.usi.partyboxbe.event.DataChangedEvent;
import ch.usi.partyboxbe.event.DataChangedEvent.Scope;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.exception.UserNotFoundException;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import ch.usi.partyboxbe.repository.UserSummaryRow;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AdminServiceTests {

    static final Instant NOW = Instant.parse("2026-12-04T20:00:00Z");

    UserRepository users;
    MeasurementRepository measurements;
    SystemStateService stateService;
    List<Object> events;
    AdminService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        measurements = mock(MeasurementRepository.class);
        stateService = mock(SystemStateService.class);
        when(stateService.current()).thenReturn(SystemState.idle());
        events = new ArrayList<>();
        service = new AdminService(users, measurements, stateService, events::add);
    }

    @Test
    void listMapsBestValueOnlyWhenThereAreMeasurements() {
        when(users.findSummaries()).thenReturn(List.of(
                new UserSummaryRow(1L, "Mario", "Rossi", "04A1B2C3", NOW, 2L, 1234),
                new UserSummaryRow(2L, "Luigi", "Verdi", "04A1B2C4", NOW, 0L, null)));

        assertThat(service.listUsers()).containsExactly(
                new UserSummaryDto(1, "Mario", "Rossi", "04A1B2C3", NOW, 2, 0.69, 32),
                new UserSummaryDto(2, "Luigi", "Verdi", "04A1B2C4", NOW, 0, null, null));
    }

    @Test
    void updateTrimsNamesAndPublishesChange() {
        User mario = withId(new User("Mario", "Rossi", "04A1B2C3"), 1L);
        when(users.findById(1L)).thenReturn(Optional.of(mario));

        var updated = service.updateUser(1, "  Marco ", " Bianchi ");

        assertThat(mario.getFirstName()).isEqualTo("Marco");
        assertThat(mario.getLastName()).isEqualTo("Bianchi");
        assertThat(updated.firstName()).isEqualTo("Marco");
        assertThat(events).containsExactly(new DataChangedEvent(Scope.USERS));
    }

    @Test
    void updateOfMissingUserFails() {
        when(users.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateUser(9, "A", "B")).isInstanceOf(UserNotFoundException.class);
        assertThat(events).isEmpty();
    }

    @Test
    void deleteUserRemovesMeasurementsFirst() {
        when(users.existsById(1L)).thenReturn(true);

        service.deleteUser(1);

        var order = inOrder(measurements, users);
        order.verify(measurements).deleteByUserId(1L);
        order.verify(users).deleteById(1L);
        assertThat(events).containsExactly(new DataChangedEvent(Scope.USERS));
    }

    @Test
    void deleteOfMissingUserFails() {
        when(users.existsById(9L)).thenReturn(false);

        assertThatThrownBy(() -> service.deleteUser(9)).isInstanceOf(UserNotFoundException.class);
        verify(users, never()).deleteById(9L);
    }

    @Test
    void resetsDeleteEverythingAndPublish() {
        service.deleteAllMeasurements();
        service.deleteAllUsers();

        verify(measurements, org.mockito.Mockito.times(2)).deleteAllInBatch();
        verify(users).deleteAllInBatch();
        assertThat(events).containsExactly(new DataChangedEvent(Scope.MEASUREMENTS), new DataChangedEvent(Scope.USERS));
    }

    @Test
    void deletionsAreAllowedInEveryRestingPhase() {
        when(stateService.current()).thenReturn(SystemState.warmup(), SystemState.offline());

        service.deleteAllMeasurements();
        service.deleteAllMeasurements();

        verify(measurements, org.mockito.Mockito.times(2)).deleteAllInBatch();
        assertThat(events).containsExactly(
                new DataChangedEvent(Scope.MEASUREMENTS), new DataChangedEvent(Scope.MEASUREMENTS));
    }

    @Test
    void deletionsAreRefusedWhileBusy() {
        when(stateService.current()).thenReturn(SystemState.measuring(UUID.randomUUID(), 1, "Mario Rossi", NOW));

        assertThatThrownBy(() -> service.deleteUser(1)).isInstanceOf(SystemBusyException.class).hasMessageContaining("misura");
        assertThatThrownBy(() -> service.deleteAllUsers()).isInstanceOf(SystemBusyException.class);
        assertThatThrownBy(() -> service.deleteAllMeasurements()).isInstanceOf(SystemBusyException.class);
        verify(measurements, never()).deleteAllInBatch();
        verify(users, never()).deleteAllInBatch();
        assertThat(events).isEmpty();
    }

    private static User withId(User user, long id) {
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
