package ch.usi.partyboxbe.mqtt.outbound;

import static org.mockito.Mockito.verify;

import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorFeedbackMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcFeedbackMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.dto.mqtt.SensorStatusMessage;
import ch.usi.partyboxbe.mqtt.MqttGateway;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.support.TestJson;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Topic, flag retained e JSON esatto di ogni messaggio in uscita (PROJECT_SPECS §5). */
@ExtendWith(MockitoExtension.class)
class DevicePublisherTests {

    static final UUID REQUEST_ID = UUID.fromString("3f2b8c1e-0000-4000-8000-000000000001");

    @Mock MqttGateway gateway;
    DevicePublisher publisher;

    @BeforeEach
    void setUp() {
        var topics = new MqttProperties.Topics(
                "alcolbox/nfc/scan", "alcolbox/nfc/signup", "alcolbox/nfc/status", "alcolbox/nfc/feedback",
                "alcolbox/measure/request", "alcolbox/measure/result", "alcolbox/sensor/status",
                "alcolbox/sensor/feedback", "alcolbox/nfc/online", "alcolbox/sensor/online");
        var props = new MqttProperties("tcp://localhost:1883", "test", 1, topics);
        publisher = new DevicePublisher(gateway, props, TestJson.mapper());
    }

    @Test
    void nfcStatusIsRetainedAndOmitsNullFields() {
        publisher.publishNfcStatus(NfcStatusMessage.idle());
        verify(gateway).publish("alcolbox/nfc/status", true, "{\"state\":\"IDLE\"}");

        publisher.publishNfcStatus(NfcStatusMessage.signup(REQUEST_ID, 30, "Mario Rossi"));
        verify(gateway).publish("alcolbox/nfc/status", true,
                "{\"state\":\"SIGNUP\",\"request_id\":\"" + REQUEST_ID + "\",\"expires_in_s\":30,\"name\":\"Mario Rossi\"}");

        publisher.publishNfcStatus(NfcStatusMessage.busy(42, "Mario Rossi"));
        verify(gateway).publish("alcolbox/nfc/status", true,
                "{\"state\":\"BUSY\",\"user_id\":42,\"name\":\"Mario Rossi\"}");
    }

    @Test
    void sensorStatusIsRetained() {
        publisher.publishSensorStatus(SensorStatusMessage.measuring(42, "Mario Rossi"));

        verify(gateway).publish("alcolbox/sensor/status", true,
                "{\"state\":\"MEASURING\",\"user_id\":42,\"name\":\"Mario Rossi\"}");
    }

    @Test
    void feedbackIsNotRetainedAndUsesSnakeCaseReasons() {
        publisher.publishNfcFeedback(NfcFeedbackMessage.ok("Mario Rossi"));
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"OK\",\"name\":\"Mario Rossi\"}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.CARD_UNKNOWN));
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"ERROR\",\"reason\":\"card_unknown\"}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.busy());
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"BUSY\"}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.registered("Mario Rossi"));
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"REGISTERED\",\"name\":\"Mario Rossi\"}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.cancelled());
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"CANCELLED\"}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.measured("Mario Rossi", 0.69, 3));
        verify(gateway).publish("alcolbox/nfc/feedback", false,
                "{\"result\":\"MEASURED\",\"name\":\"Mario Rossi\",\"mg_l\":0.69,\"rank\":3}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.SENSOR_NOT_READY));
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"ERROR\",\"reason\":\"sensor_not_ready\"}");

        publisher.publishNfcFeedback(NfcFeedbackMessage.error(NfcFeedbackMessage.Reason.MEASURE_FAILED));
        verify(gateway).publish("alcolbox/nfc/feedback", false, "{\"result\":\"ERROR\",\"reason\":\"measure_failed\"}");
    }

    @Test
    void measureRequestIsNotRetained() {
        publisher.publishMeasureRequest(new MeasureRequestMessage(42, REQUEST_ID, "Mario Rossi", 30));

        verify(gateway).publish("alcolbox/measure/request", false,
                "{\"user_id\":42,\"request_id\":\"" + REQUEST_ID + "\",\"name\":\"Mario Rossi\",\"expires_in_s\":30}");
    }

    @Test
    void sensorFeedbackIsNotRetainedAndOmitsNullFields() {
        publisher.publishSensorFeedback(SensorFeedbackMessage.measured("Mario Rossi", 0.69));
        verify(gateway).publish("alcolbox/sensor/feedback", false,
                "{\"result\":\"MEASURED\",\"name\":\"Mario Rossi\",\"mg_l\":0.69}");

        publisher.publishSensorFeedback(SensorFeedbackMessage.measureFailed());
        verify(gateway).publish("alcolbox/sensor/feedback", false, "{\"result\":\"ERROR\",\"reason\":\"measure_failed\"}");
    }
}
