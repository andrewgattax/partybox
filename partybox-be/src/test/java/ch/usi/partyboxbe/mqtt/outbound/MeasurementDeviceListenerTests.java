package ch.usi.partyboxbe.mqtt.outbound;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import ch.usi.partyboxbe.model.Phase;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MeasurementDeviceListenerTests {

    @Mock DevicePublisher publisher;
    @InjectMocks MeasurementDeviceListener listener;

    @Test
    void startedSendsRequestToSensorAndOkWithNameToReader() {
        UUID requestId = UUID.randomUUID();
        listener.onMeasurementStarted(new MeasurementStartedEvent(
                requestId, new UserDto(42, "Mario", "Rossi", Instant.now())));

        var order = inOrder(publisher);
        order.verify(publisher).publishMeasureRequest(new MeasureRequestMessage(42, requestId));
        order.verify(publisher).publishNfcFeedback(NfcFeedbackMessage.ok("Mario Rossi"));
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
