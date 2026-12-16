package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.mqtt.MeasureResultMessage;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.exception.InvalidDeviceMessageException;
import ch.usi.partyboxbe.exception.StaleRequestException;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.model.Measurement;
import ch.usi.partyboxbe.model.MeasurementOverride;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.MeasurementOverrideRepository;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class MeasurementServiceTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");
    static final UserDto MARIO = new UserDto(42, "Mario", "Rossi", NOW);
    static final UUID REQUEST_ID = UUID.randomUUID();
    static final SystemState MEASURING_MARIO = SystemState.measuring(REQUEST_ID, 42, "Mario Rossi", NOW.plusSeconds(15));

    SystemStateService stateService;
    UserService userService;
    UserRepository userRepository;
    MeasurementRepository measurementRepository;
    MeasurementOverrideRepository overrideRepository;
    List<Object> events;
    MeasurementService service;
    DevicePresenceService presenceService;

    @BeforeEach
    void setUp() {
        stateService = mock(SystemStateService.class);
        userService = mock(UserService.class);
        userRepository = mock(UserRepository.class);
        measurementRepository = mock(MeasurementRepository.class);
        overrideRepository = mock(MeasurementOverrideRepository.class);
        presenceService = mock(DevicePresenceService.class);
        events = new ArrayList<>();
        service = new MeasurementService(
                stateService, userService, userRepository, measurementRepository, overrideRepository, presenceService, events::add);
    }

    @Nested
    class CardScanned {

        @Test
        void startsMeasurementForKnownCard() {
            when(stateService.current()).thenReturn(SystemState.idle());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));
            when(stateService.beginMeasurement(42, "Mario Rossi")).thenReturn(MEASURING_MARIO);

            service.onCardScanned("04:a1:b2:c3");

            assertThat(events).containsExactly(new MeasurementStartedEvent(REQUEST_ID, MARIO, NOW.plusSeconds(15)));
        }

        @Test
        void unknownCardPublishesEventWithCanonicalUid() {
            when(stateService.current()).thenReturn(SystemState.idle());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.empty());

            service.onCardScanned("04 a1 b2 c3");

            assertThat(events).containsExactly(new UnknownCardScannedEvent("04A1B2C3"));
            verify(stateService, never()).beginMeasurement(anyLong(), anyString());
        }

        @Test
        void sensorNotReadyRefusesLoginWithoutStartingMeasurement() {
            when(stateService.current()).thenReturn(SystemState.idle());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));
            when(presenceService.sensorNotReady()).thenReturn(true);

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(
                    new MeasurementFailedEvent(null, MARIO, MeasurementFailedEvent.Reason.SENSOR_NOT_READY));
            verify(stateService, never()).beginMeasurement(anyLong(), anyString());
        }

        @Test
        void warmupRefusesLoginAsSensorNotReady() {
            when(stateService.current()).thenReturn(SystemState.warmup());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(
                    new MeasurementFailedEvent(null, MARIO, MeasurementFailedEvent.Reason.SENSOR_NOT_READY));
            verify(stateService, never()).beginMeasurement(anyLong(), anyString());
        }

        @Test
        void warmupStillReportsUnknownCards() {
            when(stateService.current()).thenReturn(SystemState.warmup());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.empty());

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(new UnknownCardScannedEvent("04A1B2C3"));
        }

        @Test
        void warmupStartingDuringBeginIsSensorNotReady() {
            when(stateService.current()).thenReturn(SystemState.idle(), SystemState.warmup());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));
            when(stateService.beginMeasurement(42, "Mario Rossi")).thenThrow(new SystemBusyException("riscaldamento"));

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(
                    new MeasurementFailedEvent(null, MARIO, MeasurementFailedEvent.Reason.SENSOR_NOT_READY));
        }

        @Test
        void sensorOfflineRefusesLoginAsSensorNotReady() {
            when(stateService.current()).thenReturn(SystemState.offline());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));
            when(presenceService.sensorNotReady()).thenReturn(true);

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(
                    new MeasurementFailedEvent(null, MARIO, MeasurementFailedEvent.Reason.SENSOR_NOT_READY));
            verify(stateService, never()).beginMeasurement(anyLong(), anyString());
        }

        @Test
        void offlineReaderWithReadySensorTreatsScanAsBusy() {
            when(stateService.current()).thenReturn(SystemState.offline());
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(new ScanRejectedEvent(Phase.OFFLINE));
            verify(stateService, never()).beginMeasurement(anyLong(), anyString());
        }

        @Test
        void busySystemRejectsScanWithoutLookingUpTheCard() {
            when(stateService.current()).thenReturn(MEASURING_MARIO);

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(new ScanRejectedEvent(Phase.MEASURING));
            verifyNoInteractions(userService);
        }

        @Test
        void raceOnBeginIsTreatedAsBusy() {
            when(stateService.current()).thenReturn(SystemState.idle(), SystemState.signup(UUID.randomUUID(), "Mario Rossi", NOW));
            when(userService.findByCard("04A1B2C3")).thenReturn(Optional.of(MARIO));
            when(stateService.beginMeasurement(42, "Mario Rossi")).thenThrow(new SystemBusyException("occupato"));

            service.onCardScanned("04A1B2C3");

            assertThat(events).containsExactly(new ScanRejectedEvent(Phase.SIGNUP));
        }

        @Test
        void invalidUidIsRejectedAsInvalidDeviceMessage() {
            assertThatThrownBy(() -> service.onCardScanned("xyz")).isInstanceOf(InvalidDeviceMessageException.class);
            assertThat(events).isEmpty();
        }
    }

    @Nested
    class MeasureResult {

        @BeforeEach
        void measuring() {
            when(stateService.current()).thenReturn(MEASURING_MARIO);
        }

        @Test
        void savesValueCompletesAndPublishes() {
            User marioRef = new User("Mario", "Rossi", "04A1B2C3");
            when(userService.getById(42)).thenReturn(MARIO);
            when(userRepository.getReferenceById(42L)).thenReturn(marioRef);
            when(measurementRepository.saveAndFlush(any(Measurement.class))).thenAnswer(inv -> {
                Measurement m = inv.getArgument(0);
                ReflectionTestUtils.setField(m, "measuredAt", NOW);
                return m;
            });

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, 1234, null));

            verify(stateService).complete(REQUEST_ID);
            ArgumentCaptor<Measurement> saved = ArgumentCaptor.forClass(Measurement.class);
            verify(measurementRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getValueMv()).isEqualTo(1234);
            assertThat(saved.getValue().getBaselineMv()).isNull();
            assertThat(saved.getValue().getUser()).isSameAs(marioRef);
            assertThat(events).containsExactly(new MeasurementCompletedEvent(REQUEST_ID, MARIO, 1234, NOW));
        }

        @ParameterizedTest
        @ValueSource(ints = {1234, -1, 3301})
        void overrideReplacesSensorValueEvenWhenInvalid(int sensorValue) {
            when(userService.getById(42)).thenReturn(MARIO);
            when(overrideRepository.findById(42L))
                    .thenReturn(Optional.of(new MeasurementOverride(new User("Mario", "Rossi", "04A1B2C3"), 2000)));
            when(measurementRepository.saveAndFlush(any(Measurement.class))).thenAnswer(inv -> {
                Measurement m = inv.getArgument(0);
                ReflectionTestUtils.setField(m, "measuredAt", NOW);
                return m;
            });

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, sensorValue, 210));

            ArgumentCaptor<Measurement> saved = ArgumentCaptor.forClass(Measurement.class);
            verify(measurementRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getValueMv()).isEqualTo(2000);
            assertThat(saved.getValue().getBaselineMv()).isEqualTo(210);
            assertThat(events).containsExactly(new MeasurementCompletedEvent(REQUEST_ID, MARIO, 2000, NOW));
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 210, 3300})
        void savesBaselineWhenInRange(int baseline) {
            when(userService.getById(42)).thenReturn(MARIO);
            when(measurementRepository.saveAndFlush(any(Measurement.class))).thenAnswer(inv -> inv.getArgument(0));

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, 1234, baseline));

            ArgumentCaptor<Measurement> saved = ArgumentCaptor.forClass(Measurement.class);
            verify(measurementRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getBaselineMv()).isEqualTo(baseline);
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 3301})
        void dropsBaselineOutOfRangeButKeepsTheMeasurement(int baseline) {
            when(userService.getById(42)).thenReturn(MARIO);
            when(measurementRepository.saveAndFlush(any(Measurement.class))).thenAnswer(inv -> inv.getArgument(0));

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, 1234, baseline));

            ArgumentCaptor<Measurement> saved = ArgumentCaptor.forClass(Measurement.class);
            verify(measurementRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getValueMv()).isEqualTo(1234);
            assertThat(saved.getValue().getBaselineMv()).isNull();
        }

        @Test
        void wrongRequestIdIsDiscarded() {
            service.onMeasureResult(new MeasureResultMessage(42L, UUID.randomUUID(), 1234, null));

            assertDiscarded();
        }

        @Test
        void wrongUserIsDiscarded() {
            service.onMeasureResult(new MeasureResultMessage(7L, REQUEST_ID, 1234, null));

            assertDiscarded();
        }

        @Test
        void resultWhileIdleIsDiscarded() {
            when(stateService.current()).thenReturn(SystemState.idle());

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, 1234, null));

            assertDiscarded();
        }

        @Test
        void resultRacingTheTimeoutIsDiscarded() {
            doThrow(new StaleRequestException(REQUEST_ID)).when(stateService).complete(REQUEST_ID);

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, 1234, null));

            verify(measurementRepository, never()).saveAndFlush(any());
            assertThat(events).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 3301, Integer.MAX_VALUE})
        void outOfRangeValueClosesTheMeasurementAsFailed(int value) {
            when(userService.getById(42)).thenReturn(MARIO);

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, value, null));

            verify(stateService).complete(REQUEST_ID);
            verify(measurementRepository, never()).saveAndFlush(any());
            assertThat(events).containsExactly(
                    new MeasurementFailedEvent(REQUEST_ID, MARIO, MeasurementFailedEvent.Reason.INVALID_VALUE));
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 3300})
        void boundaryValuesAreAccepted(int value) {
            when(userService.getById(42)).thenReturn(MARIO);
            when(measurementRepository.saveAndFlush(any(Measurement.class))).thenAnswer(inv -> inv.getArgument(0));

            service.onMeasureResult(new MeasureResultMessage(42L, REQUEST_ID, value, null));

            verify(measurementRepository).saveAndFlush(any());
        }

        private void assertDiscarded() {
            verify(stateService, never()).complete(any());
            verify(measurementRepository, never()).saveAndFlush(any());
            assertThat(events).isEmpty();
        }
    }

    @Nested
    class Timeout {

        @Test
        void expiredMeasurementPublishesTimeoutFailure() {
            when(userService.getById(42)).thenReturn(MARIO);

            service.onStateChanged(new SystemStateChangedEvent(MEASURING_MARIO, SystemState.idle(), Reason.EXPIRED));

            assertThat(events).containsExactly(
                    new MeasurementFailedEvent(REQUEST_ID, MARIO, MeasurementFailedEvent.Reason.TIMEOUT));
        }

        @Test
        void otherTransitionsAreIgnored() {
            SystemState signup = SystemState.signup(UUID.randomUUID(), "Mario Rossi", NOW);
            service.onStateChanged(new SystemStateChangedEvent(signup, SystemState.idle(), Reason.EXPIRED));
            service.onStateChanged(new SystemStateChangedEvent(MEASURING_MARIO, SystemState.idle(), Reason.COMPLETED));
            service.onStateChanged(new SystemStateChangedEvent(SystemState.idle(), MEASURING_MARIO, Reason.STARTED));

            assertThat(events).isEmpty();
            verifyNoInteractions(userService);
        }
    }
}
