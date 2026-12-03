package ch.usi.partyboxbe.mqtt.inbound;

import ch.usi.partyboxbe.exception.InvalidDeviceMessageException;
import ch.usi.partyboxbe.exception.PartyboxException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Confine di ingresso MQTT: instrada ogni messaggio all'{@link InboundMessageHandler} del suo topic
 * dopo averlo deserializzato e validato. Non propaga mai eccezioni, così un messaggio sbagliato
 * non fa cadere il client Paho (BACKEND_SPECS.md, A.3).
 */
@Slf4j
@Component
public class MqttInboundDispatcher {

    private final Map<String, InboundMessageHandler<?>> handlersByTopic;
    private final JsonMapper jsonMapper;
    private final Validator validator;

    public MqttInboundDispatcher(List<InboundMessageHandler<?>> handlers, JsonMapper jsonMapper, Validator validator) {
        this.handlersByTopic = handlers.stream().collect(Collectors.toUnmodifiableMap(
                InboundMessageHandler::topic,
                Function.identity(),
                (a, b) -> {
                    throw new IllegalStateException("Due handler MQTT per il topic " + a.topic()
                            + ": " + a.getClass().getSimpleName() + ", " + b.getClass().getSimpleName());
                }));
        this.jsonMapper = jsonMapper;
        this.validator = validator;
    }

    @ServiceActivator(inputChannel = "mqttInboundChannel")
    public void dispatch(@Header(MqttHeaders.RECEIVED_TOPIC) String topic, @Payload String payload) {
        log.debug("[MQTT] {} <- {}", topic, payload);
        InboundMessageHandler<?> handler = handlersByTopic.get(topic);
        if (handler == null) {
            log.warn("[MQTT] Nessun handler per il topic {}, messaggio scartato", topic);
            return;
        }
        try {
            invoke(handler, payload);
        } catch (InvalidDeviceMessageException e) {
            log.warn("[MQTT] Messaggio non valido su {} ({}): {}", topic, e.getMessage(), payload);
        } catch (PartyboxException e) {
            log.warn("[MQTT] {} su {}: {}", e.getErrorCode().code(), topic, e.getMessage());
        } catch (Exception e) {
            log.error("[MQTT] Errore inatteso gestendo {}: {}", topic, payload, e);
        }
    }

    private <T> void invoke(InboundMessageHandler<T> handler, String payload) {
        handler.handle(parse(payload, handler.payloadType()));
    }

    private <T> T parse(String payload, Class<T> type) {
        T message;
        try {
            message = jsonMapper.readValue(payload, type);
        } catch (JacksonException e) {
            throw new InvalidDeviceMessageException("JSON non valido: " + e.getOriginalMessage(), e);
        }
        if (message == null) {
            throw new InvalidDeviceMessageException("Payload vuoto");
        }
        Set<ConstraintViolation<T>> violations = validator.validate(message);
        if (!violations.isEmpty()) {
            String detail = violations.stream()
                    .sorted(Comparator.comparing(v -> v.getPropertyPath().toString()))
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .collect(Collectors.joining(", "));
            throw new InvalidDeviceMessageException("Campi non validi: " + detail);
        }
        return message;
    }
}
