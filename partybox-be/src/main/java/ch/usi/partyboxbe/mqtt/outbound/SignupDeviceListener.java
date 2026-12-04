package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.event.SignupCancelledEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.event.SignupExpiredEvent;
import ch.usi.partyboxbe.event.SignupFailedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Feedback ad A1 sull'esito del signup. Lo status dei LED lo gestisce {@link DeviceStatusListener}. */
@Component
@RequiredArgsConstructor
public class SignupDeviceListener {

    private final DevicePublisher publisher;

    @EventListener
    public void onCompleted(SignupCompletedEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.registered(event.user().fullName()));
    }

    @EventListener
    public void onFailed(SignupFailedEvent event) {
        // per A1 conta solo "card già registrata": gli altri errori sono lato server
        publisher.publishNfcFeedback(NfcFeedbackMessage.error(
                event.reason() == SignupFailedEvent.Reason.ALREADY_REGISTERED
                        ? NfcFeedbackMessage.Reason.ALREADY_REGISTERED
                        : NfcFeedbackMessage.Reason.ERROR));
    }

    @EventListener
    public void onCancelled(SignupCancelledEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.cancelled());
    }

    @EventListener
    public void onExpired(SignupExpiredEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.EXPIRED));
    }
}
