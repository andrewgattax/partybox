package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.mqtt.MqttGateway;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.SubscribableChannel;

/**
 * Richiede Mosquitto di compose.yaml in esecuzione. Un client Paho esterno fa la parte
 * dell'Arduino e verifica entrambe le direzioni.
 */
@SpringBootTest
class MqttIntegrationTests {

    @Autowired MqttGateway gateway;
    @Autowired MqttProperties props;
    @Autowired SubscribableChannel mqttInboundChannel;

    MqttClient device;

    @BeforeEach
    void connectDevice() throws Exception {
        device = new MqttClient(props.brokerUrl(), "test-device-" + UUID.randomUUID(), new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        device.connect(options);
    }

    @AfterEach
    void disconnectDevice() throws Exception {
        device.disconnect();
        device.close();
    }

    @Test
    void backendReceivesDeviceMessages() throws Exception {
        BlockingQueue<Message<?>> received = new LinkedBlockingQueue<>();
        MessageHandler collector = received::add;
        mqttInboundChannel.subscribe(collector);
        try {
            String payload = "{\"uid\": \"TEST" + UUID.randomUUID() + "\"}";
            // L'adapter in ingresso si connette in modo asincrono all'avvio: ripubblica finché non arriva.
            Message<?> msg = null;
            for (int i = 0; i < 20 && msg == null; i++) {
                device.publish(props.topics().nfcScan(), payload.getBytes(StandardCharsets.UTF_8), 1, false);
                msg = received.poll(500, TimeUnit.MILLISECONDS);
            }
            assertThat(msg).as("messaggio ricevuto dal backend").isNotNull();
            assertThat(msg.getHeaders().get(MqttHeaders.RECEIVED_TOPIC)).isEqualTo(props.topics().nfcScan());
            assertThat(msg.getPayload()).isEqualTo(payload);
        } finally {
            mqttInboundChannel.unsubscribe(collector);
        }
    }

    @Test
    void backendPublishesToDevices() throws Exception {
        String topic = "alcolbox/test/" + UUID.randomUUID();
        BlockingQueue<MqttMessage> received = new LinkedBlockingQueue<>();
        device.subscribe(topic, 1, (t, m) -> received.add(m));

        gateway.publish(topic, "{\"state\": \"IDLE\"}");

        MqttMessage msg = received.poll(5, TimeUnit.SECONDS);
        assertThat(msg).as("messaggio ricevuto dal dispositivo").isNotNull();
        assertThat(new String(msg.getPayload(), StandardCharsets.UTF_8)).isEqualTo("{\"state\": \"IDLE\"}");
        assertThat(msg.isRetained()).isFalse();
    }

    @Test
    void retainedStatusIsDeliveredToLateSubscribers() throws Exception {
        String topic = "alcolbox/test/" + UUID.randomUUID();
        try {
            gateway.publish(topic, true, "{\"state\": \"SIGNUP\"}");
            Thread.sleep(500); // publish asincrono

            // Simula un Arduino che si iscrive dopo (es. al riavvio)
            BlockingQueue<MqttMessage> received = new LinkedBlockingQueue<>();
            device.subscribe(topic, 1, (t, m) -> received.add(m));

            MqttMessage msg = received.poll(5, TimeUnit.SECONDS);
            assertThat(msg).isNotNull();
            assertThat(msg.isRetained()).isTrue();
            assertThat(new String(msg.getPayload(), StandardCharsets.UTF_8)).isEqualTo("{\"state\": \"SIGNUP\"}");
        } finally {
            device.publish(topic, new byte[0], 1, true); // cancella il retained di test
        }
    }
}
