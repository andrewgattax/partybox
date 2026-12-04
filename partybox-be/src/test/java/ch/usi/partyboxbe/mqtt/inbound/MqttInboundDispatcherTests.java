package ch.usi.partyboxbe.mqtt.inbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.usi.partyboxbe.dto.mqtt.MeasureResultMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcScanMessage;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.support.TestJson;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MqttInboundDispatcherTests {

    static final String SCAN = "alcolbox/nfc/scan";
    static final String RESULT = "alcolbox/measure/result";

    ValidatorFactory validatorFactory;
    RecordingHandler<NfcScanMessage> scanHandler;
    RecordingHandler<MeasureResultMessage> resultHandler;
    MqttInboundDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        scanHandler = new RecordingHandler<>(SCAN, NfcScanMessage.class);
        resultHandler = new RecordingHandler<>(RESULT, MeasureResultMessage.class);
        dispatcher = new MqttInboundDispatcher(
                List.of(scanHandler, resultHandler), TestJson.mapper(), validatorFactory.getValidator());
    }

    @AfterEach
    void tearDown() {
        validatorFactory.close();
    }

    @Test
    void routesValidMessageToTheHandlerOfItsTopic() {
        dispatcher.dispatch(SCAN, "{\"uid\": \"04A1B2C3\"}");

        assertThat(scanHandler.received).containsExactly(new NfcScanMessage("04A1B2C3"));
        assertThat(resultHandler.received).isEmpty();
    }

    @Test
    void mapsSnakeCaseFieldsAndIgnoresUnknownOnes() {
        UUID requestId = UUID.randomUUID();
        dispatcher.dispatch(RESULT, """
                {"user_id": 42, "request_id": "%s", "value_mv": 1234, "firmware": "1.0"}""".formatted(requestId));

        assertThat(resultHandler.received).containsExactly(new MeasureResultMessage(42L, requestId, 1234, null));
    }

    @ParameterizedTest(name = "scartato: {0}")
    @ValueSource(strings = {
        "{not json",
        "",
        "null",
        "[]",
        "{}",                                   // uid mancante
        "{\"uid\": \"   \"}",                   // uid vuoto
    })
    void discardsInvalidPayloadsWithoutThrowing(String payload) {
        assertThatCode(() -> dispatcher.dispatch(SCAN, payload)).doesNotThrowAnyException();
        assertThat(scanHandler.received).isEmpty();
    }

    @Test
    void discardsMessageWithInvalidUuid() {
        dispatcher.dispatch(RESULT, "{\"user_id\": 42, \"request_id\": \"not-a-uuid\", \"value_mv\": 1}");

        assertThat(resultHandler.received).isEmpty();
    }

    @Test
    void discardsMessageOnUnknownTopic() {
        assertThatCode(() -> dispatcher.dispatch("alcolbox/unknown", "{\"uid\": \"04A1B2C3\"}"))
                .doesNotThrowAnyException();
        assertThat(scanHandler.received).isEmpty();
    }

    @Test
    void containsDomainExceptionsFromHandler() {
        scanHandler.failWith = new SystemBusyException("occupato");

        assertThatCode(() -> dispatcher.dispatch(SCAN, "{\"uid\": \"04A1B2C3\"}")).doesNotThrowAnyException();
    }

    @Test
    void containsUnexpectedExceptionsFromHandler() {
        scanHandler.failWith = new IllegalStateException("bug");

        assertThatCode(() -> dispatcher.dispatch(SCAN, "{\"uid\": \"04A1B2C3\"}")).doesNotThrowAnyException();
    }

    @Test
    void rejectsTwoHandlersForTheSameTopic() {
        var duplicate = new RecordingHandler<>(SCAN, NfcScanMessage.class);

        assertThatThrownBy(() -> new MqttInboundDispatcher(
                        List.of(scanHandler, duplicate), TestJson.mapper(), validatorFactory.getValidator()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(SCAN);
    }

    static class RecordingHandler<T> implements InboundMessageHandler<T> {

        final String topic;
        final Class<T> type;
        final List<T> received = new ArrayList<>();
        RuntimeException failWith;

        RecordingHandler(String topic, Class<T> type) {
            this.topic = topic;
            this.type = type;
        }

        @Override
        public String topic() {
            return topic;
        }

        @Override
        public Class<T> payloadType() {
            return type;
        }

        @Override
        public void handle(T message) {
            if (failWith != null) {
                throw failWith;
            }
            received.add(message);
        }
    }
}
