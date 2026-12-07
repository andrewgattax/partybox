package ch.usi.partyboxbe.mqtt.outbound;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorFeedbackMessage;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.service.LeaderboardService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MeasurementDeviceListenerTests {

    @Mock DevicePublisher publisher;
    @Mock LeaderboardService leaderboardService;
    static final Instant NOW = Instant.parse("2026-12-07T21:00:00Z");
    MeasurementDeviceListener listener;

    @BeforeEach
    void setUp() {
        listener = new MeasurementDeviceListener(publisher, leaderboardService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void startedSendsRequestToSensorAndOkWithNameToReader() {
        UUID requestId = UUID.randomUUID();
        listener.onMeasurementStarted(new MeasurementStartedEvent(
                requestId, new UserDto(42, "Mario", "Rossi", NOW), NOW.plusSeconds(30)));

        var order = inOrder(publisher);
        order.verify(publisher).publishMeasureRequest(new MeasureRequestMessage(42, requestId, "Mario Rossi", 30));
        order.verify(publisher).publishNfcFeedback(NfcFeedbackMessage.ok("Mario Rossi"));
    }

    @Test
    void completedGivesMeasuredWithNameMgLAndRank() {
        when(leaderboardService.rankOf(42)).thenReturn(Optional.of(3));
        // 1235 mV → (1235 − 200) / 1500 = 0.69 mg/l
        listener.onMeasurementCompleted(new MeasurementCompletedEvent(
                UUID.randomUUID(), new UserDto(42, "Mario", "Rossi", Instant.now()), 1235, Instant.now()));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.measured("Mario Rossi", 0.69, 3));
        verify(publisher).publishSensorFeedback(SensorFeedbackMessage.measured("Mario Rossi", 0.69));
    }

    @Test
    void secondsLeftAreRoundedUp() {
        UUID requestId = UUID.randomUUID();
        listener.onMeasurementStarted(new MeasurementStartedEvent(
                requestId, new UserDto(42, "Mario", "Rossi", NOW), NOW.plusMillis(29_200)));

        verify(publisher).publishMeasureRequest(new MeasureRequestMessage(42, requestId, "Mario Rossi", 30));
    }

    @Test
    void completedWithoutRankStillGivesMeasured() {
        when(leaderboardService.rankOf(42)).thenReturn(Optional.empty());
        listener.onMeasurementCompleted(new MeasurementCompletedEvent(
                UUID.randomUUID(), new UserDto(42, "Mario", "Rossi", Instant.now()), 1235, Instant.now()));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.measured("Mario Rossi", 0.69, null));
    }

    @Test
    void failedMeasurementGivesMeasureFailedError() {
        UserDto mario = new UserDto(42, "Mario", "Rossi", Instant.now());
        listener.onMeasurementFailed(new MeasurementFailedEvent(UUID.randomUUID(), mario, MeasurementFailedEvent.Reason.TIMEOUT));
        listener.onMeasurementFailed(new MeasurementFailedEvent(UUID.randomUUID(), mario, MeasurementFailedEvent.Reason.INVALID_VALUE));

        verify(publisher, times(2)).publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.MEASURE_FAILED));
        verify(publisher, times(2)).publishSensorFeedback(SensorFeedbackMessage.measureFailed());
    }

    @Test
    void sensorNotReadyGivesSpecificError() {
        listener.onMeasurementFailed(new MeasurementFailedEvent(
                null, new UserDto(42, "Mario", "Rossi", Instant.now()), MeasurementFailedEvent.Reason.SENSOR_NOT_READY));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.SENSOR_NOT_READY));
        verify(publisher, never()).publishSensorFeedback(any());  // la misura non è mai partita
    }

    @Test
    void unknownCardGivesErrorFeedback() {
        listener.onUnknownCard(new UnknownCardScannedEvent("04A1B2C3"));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.CARD_UNKNOWN));
    }

    @Test
    void rejectedScanGivesBusyFeedback() {
        listener.onScanRejected(new ScanRejectedEvent(Phase.MEASURING));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.busy());
    }
}
