package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verify;

import ch.usi.partyboxbe.dto.mqtt.MeasureRequestMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcScanMessage;
import ch.usi.partyboxbe.dto.mqtt.NfcStatusMessage;
import ch.usi.partyboxbe.mqtt.MqttGateway;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.mqtt.inbound.NfcScanHandler;
import ch.usi.partyboxbe.mqtt.outbound.DevicePublisher;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.SystemStateService;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.SubscribableChannel;
import org.springframework.messaging.support.ErrorMessage;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Richiede Mosquitto di compose.yaml in esecuzione. Un client Paho esterno fa la parte
 * dell'Arduino e verifica entrambe le direzioni con i messaggi tipizzati.
 */
/*
 * @DirtiesContext: ogni contesto si connette a MQTT con lo stesso client id e agli stessi topic;
 * più contesti vivi insieme (cache dei test) gestirebbero gli stessi messaggi due volte.
 */
@SpringBootTest
@DirtiesContext
class MqttIntegrationTests {

    @Autowired MqttProperties props;
    @Autowired DevicePublisher publisher;
    @Autowired MqttGateway gateway;
    @Autowired SystemStateService stateService;
    @Autowired ch.usi.partyboxbe.service.DevicePresenceService presenceService;
    @Autowired @Qualifier("mqttErrorChannel") SubscribableChannel mqttErrorChannel;
    @MockitoSpyBean NfcScanHandler scanHandler;

    MqttClient device;

    @BeforeEach
    void connectDevice() throws Exception {
        device = new MqttClient(props.brokerUrl(), "test-device-" + UUID.randomUUID(), new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        device.connect(options);
        // Arduino online a prescindere dai retained sul broker, così il sistema parte da IDLE
        presenceService.update(ch.usi.partyboxbe.model.Device.NFC, true, null);
        presenceService.update(ch.usi.partyboxbe.model.Device.SENSOR, true, true);
    }

    @AfterEach
    void disconnectDevice() throws Exception {
        // uno scan arrivato al vero flusso di misura non deve lasciare il sistema occupato
        SystemState state = stateService.current();
        if (!state.isResting()) {
            stateService.cancel(state.requestId());
        }
        device.disconnect();
        device.close();
    }

    @Test
    void deviceMessageReachesHandlerAsTypedDto() throws Exception {
        // UID mai registrato: lo scan arriva al vero MeasurementService, che non deve avviare misure
        String uid = "FB%06X".formatted(java.util.concurrent.ThreadLocalRandom.current().nextInt(0x1000000));
        byte[] payload = ("{\"uid\": \"" + uid + "\"}").getBytes(StandardCharsets.UTF_8);
        // l'adapter in ingresso si connette in modo asincrono all'avvio: ripubblica finché non arriva
        for (int i = 0; i < 20 && mockingDetails(scanHandler).getInvocations().stream()
                .noneMatch(inv -> inv.getMethod().getName().equals("handle")); i++) {
            device.publish(props.topics().nfcScan(), payload, 1, false);
            Thread.sleep(250);
        }
        verify(scanHandler, org.mockito.Mockito.atLeastOnce()).handle(new NfcScanMessage(uid));
    }

    @Test
    void malformedDeviceMessageDoesNotReachHandler() throws Exception {
        device.publish(props.topics().nfcScan(), "{broken".getBytes(StandardCharsets.UTF_8), 1, false);
        Thread.sleep(500);
        verify(scanHandler, org.mockito.Mockito.never()).handle(any());
    }

    @Test
    void retainedStatusReachesLateSubscriber() throws Exception {
        String topic = props.topics().nfcStatus();
        UUID requestId = UUID.randomUUID();
        try {
            publisher.publishNfcStatus(NfcStatusMessage.signup(requestId, 30, "Mario Rossi"));
            Thread.sleep(500); // publish asincrono

            // simula un Arduino che si iscrive dopo (es. al riavvio)
            BlockingQueue<MqttMessage> received = new LinkedBlockingQueue<>();
            device.subscribe(topic, 1, (t, m) -> received.add(m));

            MqttMessage msg = received.poll(5, TimeUnit.SECONDS);
            assertThat(msg).isNotNull();
            assertThat(msg.isRetained()).isTrue();
            assertThat(new String(msg.getPayload(), StandardCharsets.UTF_8))
                    .isEqualTo("{\"state\":\"SIGNUP\",\"request_id\":\"" + requestId + "\",\"expires_in_s\":30,\"name\":\"Mario Rossi\"}");
        } finally {
            device.publish(topic, new byte[0], 1, true); // cancella il retained di test
        }
    }

    @Test
    void eventReachesSubscribedDevice() throws Exception {
        BlockingQueue<MqttMessage> received = new LinkedBlockingQueue<>();
        device.subscribe(props.topics().measureRequest(), 1, (t, m) -> received.add(m));
        UUID requestId = UUID.randomUUID();

        publisher.publishMeasureRequest(new MeasureRequestMessage(42, requestId, "Mario Rossi", 30));

        MqttMessage msg = received.poll(5, TimeUnit.SECONDS);
        assertThat(msg).isNotNull();
        assertThat(msg.isRetained()).isFalse();
        assertThat(new String(msg.getPayload(), StandardCharsets.UTF_8))
                .isEqualTo("{\"user_id\":42,\"request_id\":\"" + requestId
                        + "\",\"name\":\"Mario Rossi\",\"expires_in_s\":30}");
    }

    @Test
    void publishFailureGoesToErrorChannelNotToCaller() throws Exception {
        BlockingQueue<Message<?>> errors = new LinkedBlockingQueue<>();
        MessageHandler collector = errors::add;
        mqttErrorChannel.subscribe(collector);
        try {
            // i wildcard non sono ammessi in publish: Paho rifiuta il topic
            assertThatCode(() -> gateway.publish("alcolbox/#", false, "x")).doesNotThrowAnyException();

            Message<?> error = errors.poll(5, TimeUnit.SECONDS);
            assertThat(error).isInstanceOf(ErrorMessage.class);
        } finally {
            mqttErrorChannel.unsubscribe(collector);
        }
    }

    @Test
    void retainedStatusFollowsStateMachine() throws Exception {
        BlockingQueue<String> nfc = new LinkedBlockingQueue<>();
        BlockingQueue<String> sensor = new LinkedBlockingQueue<>();
        device.subscribe(props.topics().nfcStatus(), 1, (t, m) -> nfc.add(new String(m.getPayload(), StandardCharsets.UTF_8)));
        device.subscribe(props.topics().sensorStatus(), 1, (t, m) -> sensor.add(new String(m.getPayload(), StandardCharsets.UTF_8)));
        nfc.poll(2, TimeUnit.SECONDS); // retained IDLE corrente, se presente
        sensor.poll(2, TimeUnit.SECONDS);
        nfc.clear();
        sensor.clear();

        SystemState measuring = stateService.beginMeasurement(42, "Mario Rossi");
        try {
            assertThat(nfc.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"state\":\"BUSY\",\"user_id\":42,\"name\":\"Mario Rossi\"}");
            assertThat(sensor.poll(5, TimeUnit.SECONDS))
                    .isEqualTo("{\"state\":\"MEASURING\",\"user_id\":42,\"name\":\"Mario Rossi\"}");
        } finally {
            stateService.cancel(measuring.requestId());
        }
        assertThat(nfc.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"state\":\"IDLE\"}");
        assertThat(sensor.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"state\":\"IDLE\"}");
    }

    @Test
    void retainedPresenceUpdatesDevices() throws Exception {
        String topic = props.topics().sensorOnline();
        try {
            device.publish(topic, "{\"online\": true}".getBytes(StandardCharsets.UTF_8), 1, true);
            for (int i = 0; i < 30 && !presenceService.get(ch.usi.partyboxbe.model.Device.SENSOR).online(); i++) {
                Thread.sleep(100);
            }
            assertThat(presenceService.get(ch.usi.partyboxbe.model.Device.SENSOR).online()).isTrue();

            device.publish(topic, "{\"online\": false}".getBytes(StandardCharsets.UTF_8), 1, true);
            for (int i = 0; i < 30 && presenceService.get(ch.usi.partyboxbe.model.Device.SENSOR).online(); i++) {
                Thread.sleep(100);
            }
            assertThat(presenceService.get(ch.usi.partyboxbe.model.Device.SENSOR).online()).isFalse();
        } finally {
            device.publish(topic, new byte[0], 1, true); // cancella il retained di test
        }
    }
}
