package ch.usi.partyboxbe.mqtt.inbound;

/**
 * Gestisce i messaggi di un topic MQTT in ingresso. È il "controller" del lato MQTT:
 * riceve il DTO già deserializzato e validato e chiama un solo metodo di service.
 */
public interface InboundMessageHandler<T> {

    String topic();

    Class<T> payloadType();

    void handle(T message);
}
