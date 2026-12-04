package ch.usi.partyboxbe.mqtt.outbound;

import static org.mockito.Mockito.verify;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.event.SignupCancelledEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.event.SignupExpiredEvent;
import ch.usi.partyboxbe.event.SignupFailedEvent;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SignupDeviceListenerTests {

    @Mock DevicePublisher publisher;
    @InjectMocks SignupDeviceListener listener;

    @Test
    void completedGivesRegisteredWithName() {
        listener.onCompleted(new SignupCompletedEvent(UUID.randomUUID(), new UserDto(43, "Mario", "Rossi", Instant.now()), "04A1B2C3"));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.registered("Mario Rossi"));
    }

    @Test
    void alreadyRegisteredGivesSpecificError() {
        listener.onFailed(new SignupFailedEvent(UUID.randomUUID(), SignupFailedEvent.Reason.ALREADY_REGISTERED));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.ALREADY_REGISTERED));
    }

    @Test
    void internalErrorGivesGenericError() {
        listener.onFailed(new SignupFailedEvent(UUID.randomUUID(), SignupFailedEvent.Reason.INTERNAL_ERROR));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.ERROR));
    }

    @Test
    void cancelledGivesCancelled() {
        listener.onCancelled(new SignupCancelledEvent(UUID.randomUUID()));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.cancelled());
    }

    @Test
    void expiredGivesExpiredError() {
        listener.onExpired(new SignupExpiredEvent(UUID.randomUUID()));

        verify(publisher).publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.EXPIRED));
    }
}
