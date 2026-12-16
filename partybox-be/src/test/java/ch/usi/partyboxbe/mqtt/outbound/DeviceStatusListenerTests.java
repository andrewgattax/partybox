package ch.usi.partyboxbe.mqtt.outbound;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.config.PartyboxProperties;
import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorStatusMessage;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.SystemStateService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

@ExtendWith(MockitoExtension.class)
class DeviceStatusListenerTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");
    static final UUID REQUEST_ID = UUID.randomUUID();

    @Mock SystemStateService stateService;
    @Mock DevicePublisher publisher;
    @Mock TaskScheduler scheduler;
    DeviceStatusListener listener;

    @BeforeEach
    void setUp() {
        var props = new PartyboxProperties(
                new PartyboxProperties.Signup(Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(5)),
                new PartyboxProperties.Measurement(Duration.ofSeconds(15)),
                new PartyboxProperties.Cors(List.of("http://*:5173")));
        listener = new DeviceStatusListener(stateService, publisher, Clock.fixed(NOW, ZoneOffset.UTC), scheduler, props);
    }

    @Test
    void idleTurnsBothDevicesIdle() {
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.onStartup();

        verify(publisher).publishNfcStatus(NfcStatusMessage.idle());
        verify(publisher).publishSensorStatus(SensorStatusMessage.idle());
    }

    @ParameterizedTest
    @ValueSource(strings = {"WARMUP", "OFFLINE"})
    void restingPhasesLookIdleToBothDevices(String phase) {
        when(stateService.current()).thenReturn(
                phase.equals("WARMUP") ? SystemState.warmup() : SystemState.offline());

        listener.publishCurrentState();

        verify(publisher).publishNfcStatus(NfcStatusMessage.idle());
        verify(publisher).publishSensorStatus(SensorStatusMessage.idle());
    }

    @Test
    void signupLightsReaderWithCountdownRoundedUpAndName() {
        when(stateService.current()).thenReturn(SystemState.signup(REQUEST_ID, "Mario Rossi", NOW.plusMillis(29_400)));

        listener.publishCurrentState();

        verify(publisher).publishNfcStatus(NfcStatusMessage.signup(REQUEST_ID, 30, "Mario Rossi"));
        verify(publisher).publishSensorStatus(SensorStatusMessage.idle());
    }

    @Test
    void signupAlreadyPastExpiryShowsZero() {
        when(stateService.current()).thenReturn(SystemState.signup(REQUEST_ID, "Mario Rossi", NOW.minusSeconds(1)));

        listener.publishCurrentState();

        verify(publisher).publishNfcStatus(NfcStatusMessage.signup(REQUEST_ID, 0, "Mario Rossi"));
    }

    @Test
    void measuringMakesReaderBusyAndShowsUserOnBothDevices() {
        when(stateService.current())
                .thenReturn(SystemState.measuring(REQUEST_ID, 42, "Mario Rossi", NOW.plusSeconds(15)));

        listener.publishCurrentState();

        verify(publisher).publishNfcStatus(NfcStatusMessage.busy(42, "Mario Rossi"));
        verify(publisher).publishSensorStatus(SensorStatusMessage.measuring(42, "Mario Rossi"));
    }

    @Test
    void startupSchedulesSignupRefreshEveryFiveSeconds() {
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.onStartup();

        verify(scheduler).scheduleAtFixedRate(any(Runnable.class), eq(NOW.plusSeconds(5)), eq(Duration.ofSeconds(5)));
    }

    @Test
    void signupRefreshRepublishesReaderStatusWithSecondsLeft() {
        when(stateService.current()).thenReturn(SystemState.signup(REQUEST_ID, "Mario Rossi", NOW.plusSeconds(12)));

        listener.refreshSignupStatus();

        verify(publisher).publishNfcStatus(NfcStatusMessage.signup(REQUEST_ID, 12, "Mario Rossi"));
        verifyNoMoreInteractions(publisher);
    }

    @Test
    void signupRefreshDoesNothingOutsideSignup() {
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.refreshSignupStatus();

        verifyNoInteractions(publisher);
    }

    @Test
    void publishesCurrentStateNotTheOneInTheEvent() {
        // evento in ritardo: dice MEASURING, ma nel frattempo il sistema è già tornato IDLE
        SystemState measuring = SystemState.measuring(REQUEST_ID, 42, "Mario Rossi", NOW.plusSeconds(15));
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.onStateChanged(new SystemStateChangedEvent(SystemState.idle(), measuring, Reason.STARTED));

        verify(publisher).publishNfcStatus(NfcStatusMessage.idle());
        verify(publisher).publishSensorStatus(SensorStatusMessage.idle());
    }
}
