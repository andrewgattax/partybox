package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.SystemStateService;
import ch.usi.partyboxbe.service.UserService;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Flusso di misura completo (PROJECT_SPECS §3.1) su Mosquitto e MySQL di compose.yaml.
 * Due client Paho fanno la parte di A1 (lettore NFC) e A2 (etilometro).
 */
/*
 * @DirtiesContext: ogni contesto si connette a MQTT con lo stesso client id e agli stessi topic;
 * più contesti vivi insieme (cache dei test) gestirebbero gli stessi messaggi due volte.
 */
@SpringBootTest
@DirtiesContext
class MeasurementFlowIntegrationTests {

    @Autowired MqttProperties props;
    @Autowired UserService userService;
    @Autowired SystemStateService stateService;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;

    MqttClient a1;
    MqttClient a2;
    final BlockingQueue<String> feedback = new LinkedBlockingQueue<>();
    final BlockingQueue<String> measureRequests = new LinkedBlockingQueue<>();
    final BlockingQueue<String> nfcStatus = new LinkedBlockingQueue<>();
    final BlockingQueue<String> sensorStatus = new LinkedBlockingQueue<>();
    UserDto mario;

    @BeforeEach
    void setUp() throws Exception {
        a1 = connect("test-a1");
        a2 = connect("test-a2");
        a1.subscribe(props.topics().nfcFeedback(), 1, (t, m) -> feedback.add(text(m.getPayload())));
        a1.subscribe(props.topics().nfcStatus(), 1, (t, m) -> nfcStatus.add(text(m.getPayload())));
        a2.subscribe(props.topics().measureRequest(), 1, (t, m) -> measureRequests.add(text(m.getPayload())));
        a2.subscribe(props.topics().sensorStatus(), 1, (t, m) -> sensorStatus.add(text(m.getPayload())));

        mario = userService.register("Mario", "Rossi", randomUid());
        awaitBackendListening();
    }

    @AfterEach
    void tearDown() throws Exception {
        SystemState state = stateService.current();
        if (!state.isIdle()) {
            stateService.cancel(state.requestId());
        }
        jdbc.update("delete from measurements where user_id = ?", mario.id());
        jdbc.update("delete from users where id = ?", mario.id());
        for (MqttClient c : new MqttClient[] {a1, a2}) {
            c.disconnect();
            c.close();
        }
    }

    @Test
    void scanMeasureAndStore() throws Exception {
        scan(cardOf(mario));

        // A1 riceve OK con il nome, A2 riceve la richiesta
        assertThat(feedback.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"result\":\"OK\",\"name\":\"Mario Rossi\"}");
        Map<?, ?> request = json.readValue(measureRequests.poll(5, TimeUnit.SECONDS), Map.class);
        assertThat(request.get("user_id")).isEqualTo(((Number) mario.id()).intValue());
        String requestId = (String) request.get("request_id");

        // A2 risponde con la misura
        a2.publish(props.topics().measureResult(), bytes(
                "{\"user_id\": " + mario.id() + ", \"request_id\": \"" + requestId + "\", \"value_mv\": 1234}"), 1, false);

        awaitIdle();
        assertThat(jdbc.queryForList("select value_mv from measurements where user_id = ?", Integer.class, mario.id()))
                .containsExactly(1234);
        assertThat(lastOf(nfcStatus)).isEqualTo("{\"state\":\"IDLE\"}");
        assertThat(lastOf(sensorStatus)).isEqualTo("{\"state\":\"IDLE\"}");
    }

    @Test
    void secondScanDuringMeasurementGetsBusy() throws Exception {
        scan(cardOf(mario));
        assertThat(feedback.poll(5, TimeUnit.SECONDS)).contains("\"OK\"");

        scan(cardOf(mario));

        assertThat(feedback.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"result\":\"BUSY\"}");
    }

    @Test
    void unknownCardGetsError() throws Exception {
        scan(randomUid());

        assertThat(feedback.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"result\":\"ERROR\",\"reason\":\"card_unknown\"}");
        assertThat(stateService.current().isIdle()).isTrue();
    }

    // ---- Helper ----

    /** Lo UID registrato non è esposto da UserDto: lo si rilegge dal DB per lo scan. */
    private String cardOf(UserDto user) {
        return jdbc.queryForObject("select card_uid from users where id = ?", String.class, user.id());
    }

    /**
     * L'adapter MQTT in ingresso si connette in modo asincrono: si scansiona una card sconosciuta
     * finché arriva il feedback, poi si svuotano le code.
     */
    private void awaitBackendListening() throws Exception {
        for (int i = 0; i < 20; i++) {
            scan(randomUid());
            if (feedback.poll(500, TimeUnit.MILLISECONDS) != null) {
                Thread.sleep(200);
                feedback.clear();
                nfcStatus.clear();
                sensorStatus.clear();
                return;
            }
        }
        throw new AssertionError("Il backend non risponde su MQTT");
    }

    private void awaitIdle() throws Exception {
        for (int i = 0; i < 50 && !stateService.current().isIdle(); i++) {
            Thread.sleep(100);
        }
        assertThat(stateService.current().isIdle()).as("sistema tornato IDLE").isTrue();
        Thread.sleep(300); // status retained in volo
    }

    private void scan(String uid) throws Exception {
        a1.publish(props.topics().nfcScan(), bytes("{\"uid\": \"" + uid + "\"}"), 1, false);
    }

    private MqttClient connect(String prefix) throws Exception {
        MqttClient client = new MqttClient(props.brokerUrl(), prefix + "-" + UUID.randomUUID(), new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        client.connect(options);
        return client;
    }

    private static String lastOf(BlockingQueue<String> queue) {
        String last = null;
        for (String s : queue) {
            last = s;
        }
        return last;
    }

    private static String randomUid() {
        return "FE%06X".formatted(ThreadLocalRandom.current().nextInt(0x1000000));
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] payload) {
        return new String(payload, StandardCharsets.UTF_8);
    }
}
