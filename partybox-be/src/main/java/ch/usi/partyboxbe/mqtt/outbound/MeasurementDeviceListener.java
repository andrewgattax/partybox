package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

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

    @EventListener
    public void onUnknownCard(UnknownCardScannedEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.CARD_UNKNOWN));
    }

    @EventListener
    public void onScanRejected(ScanRejectedEvent event) {
        publisher.publishNfcFeedback(NfcFeedbackMessage.busy());
    }
}
