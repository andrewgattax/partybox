package ch.usi.partyboxbe.mqtt.outbound;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorStatusMessage;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.SystemStateService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DeviceStatusListenerTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");
    static final UUID REQUEST_ID = UUID.randomUUID();

    @Mock SystemStateService stateService;
    @Mock DevicePublisher publisher;
    DeviceStatusListener listener;

    @BeforeEach
    void setUp() {
        listener = new DeviceStatusListener(stateService, publisher, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void idleTurnsBothDevicesIdle() {
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.onStartup();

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
    void publishesCurrentStateNotTheOneInTheEvent() {
        // evento in ritardo: dice MEASURING, ma nel frattempo il sistema è già tornato IDLE
        SystemState measuring = SystemState.measuring(REQUEST_ID, 42, "Mario Rossi", NOW.plusSeconds(15));
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.onStateChanged(new SystemStateChangedEvent(SystemState.idle(), measuring, Reason.STARTED));

        verify(publisher).publishNfcStatus(NfcStatusMessage.idle());
        verify(publisher).publishSensorStatus(SensorStatusMessage.idle());
    }
}
