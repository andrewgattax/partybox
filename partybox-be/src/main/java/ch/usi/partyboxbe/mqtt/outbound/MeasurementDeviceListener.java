package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Traduce gli eventi del flusso di misura in comandi e feedback per gli Arduino.
 * Lo status dei LED lo gestisce {@link DeviceStatusListener}.
 */
@Component
@RequiredArgsConstructor
public class MeasurementDeviceListener {

    private final DevicePublisher publisher;

    @EventListener
    public void onMeasurementStarted(MeasurementStartedEvent event) {
        publisher.publishMeasureRequest(new MeasureRequestMessage(event.user().id(), event.requestId()));
        publisher.publishNfcFeedback(NfcFeedbackMessage.ok(event.user().fullName()));
    }

    /** Dopo il commit, come la leaderboard: il display mostra solo misure davvero salvate. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMeasurementCompleted(MeasurementCompletedEvent event) {
        double mgL = AlcoholScale.fromMillivolts(event.valueMv()).mgL();
        publisher.publishNfcFeedback(NfcFeedbackMessage.measured(event.user().fullName(), mgL));
    }

    @EventListener
    public void onMeasurementFailed(MeasurementFailedEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.MEASURE_FAILED));
    }

    @EventListener
    public void onUnknownCard(UnknownCardScannedEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.CARD_UNKNOWN));
    }

    @EventListener
    public void onScanRejected(ScanRejectedEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.busy());
    }
}
