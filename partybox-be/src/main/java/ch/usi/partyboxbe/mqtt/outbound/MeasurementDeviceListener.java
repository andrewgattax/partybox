package ch.usi.partyboxbe.mqtt.outbound;

import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorFeedbackMessage;
import ch.usi.partyboxbe.event.MeasurementCompletedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.event.MeasurementStartedEvent;
import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.service.LeaderboardService;
import ch.usi.partyboxbe.event.ScanRejectedEvent;
import ch.usi.partyboxbe.event.UnknownCardScannedEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
    private final LeaderboardService leaderboardService;
    private final Clock clock;

    @EventListener
    public void onMeasurementStarted(MeasurementStartedEvent event) {
        publisher.publishMeasureRequest(new MeasureRequestMessage(
                event.user().id(), event.requestId(), event.user().fullName(), secondsLeft(event.expiresAt())));
        publisher.publishNfcFeedback(NfcFeedbackMessage.ok(event.user().fullName()));
    }

    /**
     * Dopo il commit, come la leaderboard: il display mostra solo misure davvero salvate, con la
     * posizione in classifica che già le include.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMeasurementCompleted(MeasurementCompletedEvent event) {
        double mgL = AlcoholScale.fromMillivolts(event.valueMv()).mgL();
        Integer rank = leaderboardService.rankOf(event.user().id()).orElse(null);
        publisher.publishNfcFeedback(NfcFeedbackMessage.measured(event.user().fullName(), mgL, rank));
        publisher.publishSensorFeedback(SensorFeedbackMessage.measured(event.user().fullName(), mgL));
    }

    @EventListener
    public void onMeasurementFailed(MeasurementFailedEvent event) {
        if (event.reason() == MeasurementFailedEvent.Reason.SENSOR_NOT_READY) {
            // la misura non è mai partita: A2 non sta misurando, niente esito per lui
            publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.SENSOR_NOT_READY));
            return;
        }
        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.MEASURE_FAILED));
        publisher.publishSensorFeedback(SensorFeedbackMessage.measureFailed());
    }

    /** Secondi rimanenti arrotondati per eccesso (mai negativi), per il countdown di A2. */
    private long secondsLeft(Instant expiresAt) {
        Duration left = Duration.between(clock.instant(), expiresAt);
        if (left.isNegative()) {
            return 0;
        }
        return left.getSeconds() + (left.getNano() > 0 ? 1 : 0);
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
