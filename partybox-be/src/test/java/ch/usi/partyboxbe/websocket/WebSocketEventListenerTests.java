package ch.usi.partyboxbe.websocket;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.dto.api.DevicesDto;
import ch.usi.partyboxbe.dto.api.SettingsDto;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsSettings;
import ch.usi.partyboxbe.event.SettingsChangedEvent;
import ch.usi.partyboxbe.service.SettingsService;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsCardUnknown;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsDevices;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsUserRegistered;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.service.DevicePresenceService;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsLeaderboard;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureFailed;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureResult;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureStarted;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsStatus;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.LeaderboardService;
import ch.usi.partyboxbe.service.SystemStateService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WebSocketEventListenerTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");
    static final UserDto MARIO = new UserDto(42, "Mario", "Rossi", NOW);
    static final UUID REQUEST_ID = UUID.randomUUID();

    @Mock WebSocketSessionRegistry registry;
    @Mock SystemStateService stateService;
    @Mock LeaderboardService leaderboardService;
    @Mock DevicePresenceService presenceService;
    @Mock SettingsService settingsService;
    @InjectMocks WebSocketEventListener listener;

    @Test
    void stateChangeBroadcastsCurrentStateNotTheEventOne() {
        SystemState measuring = SystemState.measuring(REQUEST_ID, 42, "Mario Rossi", NOW);
        when(stateService.current()).thenReturn(SystemState.idle());

        listener.onStateChanged(new SystemStateChangedEvent(SystemState.idle(), measuring,
                SystemStateChangedEvent.Reason.STARTED));

        verify(registry).broadcast(WsStatus.from(SystemState.idle()));
    }

    @Test
    void measurementStarted() {
        listener.onMeasurementStarted(new MeasurementStartedEvent(REQUEST_ID, MARIO, NOW.plusSeconds(30)));

        verify(registry).broadcast(new WsMeasureStarted(42, "Mario", "Rossi"));
    }

    @Test
    void measurementCompletedSendsResultThenFreshLeaderboard() {
        LeaderboardDto leaderboard = new LeaderboardDto(List.of(), NOW);
        when(leaderboardService.getLeaderboard()).thenReturn(leaderboard);

        listener.onMeasurementCompleted(new MeasurementCompletedEvent(REQUEST_ID, MARIO, 1234, NOW));

        var order = inOrder(registry);
        order.verify(registry).broadcast(new WsMeasureResult(42, "Mario", "Rossi", 1234, 0.69, 32, NOW));
        order.verify(registry).broadcast(WsLeaderboard.from(leaderboard));
    }

    @Test
    void measurementFailed() {
        listener.onMeasurementFailed(new MeasurementFailedEvent(REQUEST_ID, MARIO, MeasurementFailedEvent.Reason.TIMEOUT));

        verify(registry).broadcast(new WsMeasureFailed(42, MeasurementFailedEvent.Reason.TIMEOUT));
    }

    @Test
    void userRegisteredIsBroadcast() {
        listener.onUserRegistered(new SignupCompletedEvent(REQUEST_ID, MARIO, "04A1B2C3"));

        verify(registry).broadcast(new WsUserRegistered(42, "Mario", "Rossi", "04A1B2C3", NOW));
    }

    @Test
    void presenceChangeBroadcastsCurrentSnapshot() {
        var devices = new DevicesDto(new DevicePresenceDto(true, null, NOW), DevicePresenceDto.unknown());
        when(presenceService.snapshot()).thenReturn(devices);

        listener.onPresenceChanged(new DevicePresenceChangedEvent(Device.NFC, new DevicePresenceDto(true, null, NOW)));

        verify(registry).broadcast(WsDevices.from(devices));
    }

    @Test
    void unknownCard() {
        listener.onUnknownCard(new UnknownCardScannedEvent("04A1B2C3"));

        verify(registry).broadcast(new WsCardUnknown("04A1B2C3"));
    }

    @Test
    void settingsChangeBroadcastsCurrentSettings() {
        when(settingsService.current()).thenReturn(new SettingsDto(true));

        listener.onSettingsChanged(new SettingsChangedEvent(new SettingsDto(false)));

        verify(registry).broadcast(new WsSettings(true));
    }
}
