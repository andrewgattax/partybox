package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.mqtt.MqttProperties;
import ch.usi.partyboxbe.service.DevicePresenceService;
import ch.usi.partyboxbe.service.SystemStateService;
import ch.usi.partyboxbe.service.UserService;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * Signup completo (PROJECT_SPECS §3.2) via HTTP reale: un client SSE fa la parte del FE,
 * un client Paho quella di A1. Timeout e heartbeat corti per non rallentare i test.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"partybox.signup.timeout=3s", "partybox.signup.heartbeat=300ms"})
@DirtiesContext
class SignupFlowIntegrationTests {

    @LocalServerPort int port;
    @Autowired MqttProperties props;
    @Autowired SystemStateService stateService;
    @Autowired UserService userService;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired DevicePresenceService presenceService;

    final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    final BlockingQueue<String> feedback = new LinkedBlockingQueue<>();
    final List<String> createdUids = new ArrayList<>();
    MqttClient a1;

    record SseEvent(String name, String data) {}

    @BeforeEach
    void setUp() throws Exception {
        a1 = new MqttClient(props.brokerUrl(), "test-a1-" + UUID.randomUUID(), new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        a1.connect(options);
        a1.subscribe(props.topics().nfcFeedback(), 1, (t, m) -> feedback.add(new String(m.getPayload(), StandardCharsets.UTF_8)));
        awaitBackendListening();
        // Arduino online a prescindere dai retained sul broker: senza A1 il signup è rifiutato
        presenceService.update(Device.NFC, true, null);
        presenceService.update(Device.SENSOR, true, true);
    }

    @AfterEach
    void tearDown() throws Exception {
        var state = stateService.current();
        if (!state.isResting()) {
            stateService.cancel(state.requestId());
        }
        for (String uid : createdUids) {
            jdbc.update("delete from users where card_uid = ?", uid);
        }
        a1.disconnect();
        a1.close();
    }

    @Test
    void offlineReaderRefusesSignup() throws Exception {
        presenceService.update(Device.NFC, false, null);
        assertThat(stateService.current().phase()).isEqualTo(Phase.OFFLINE);

        HttpResponse<String> response = http.send(signupRequest("Mario", "Rossi"), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(json.readValue(response.body(), Map.class).get("code")).isEqualTo("reader_offline");
        assertThat(stateService.current().phase()).isEqualTo(Phase.OFFLINE);

        presenceService.update(Device.NFC, true, null);
        assertThat(stateService.current().phase()).isEqualTo(Phase.IDLE);
    }

    @Test
    void scanCompletesSignupAndCreatesUser() throws Exception {
        String uid = newUid();
        try (SseStream stream = openSignup("Mario", "Rossi")) {
            String requestId = requestIdOf(stream.next());

            scanForSignup(uid, requestId);

            SseEvent done = stream.next();
            assertThat(done.name()).isEqualTo("done");
            Map<?, ?> data = json.readValue(done.data(), Map.class);
            assertThat(data.get("request_id")).isEqualTo(requestId);
            long userId = ((Number) data.get("user_id")).longValue();
            assertThat(userService.getById(userId).fullName()).isEqualTo("Mario Rossi");
            assertThat(stream.isClosedByServer()).isTrue();
        }
        assertThat(feedback.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"result\":\"REGISTERED\",\"name\":\"Mario Rossi\"}");
        assertThat(stateService.current().isResting()).isTrue();
    }

    @Test
    void alreadyRegisteredCardFailsTheSignup() throws Exception {
        String uid = newUid();
        userService.register("Luigi", "Verdi", uid);

        try (SseStream stream = openSignup("Mario", "Rossi")) {
            scanForSignup(uid, requestIdOf(stream.next()));

            SseEvent failed = stream.next();
            assertThat(failed.name()).isEqualTo("failed");
            assertThat(failed.data()).contains("\"reason\":\"already_registered\"");
        }
        assertThat(feedback.poll(5, TimeUnit.SECONDS))
                .isEqualTo("{\"result\":\"ERROR\",\"reason\":\"already_registered\"}");
    }

    @Test
    void signupExpiresWithoutScan() throws Exception {
        try (SseStream stream = openSignup("Mario", "Rossi")) {
            String requestId = requestIdOf(stream.next());

            SseEvent expired = stream.next(); // timeout di test: 3s
            assertThat(expired.name()).isEqualTo("expired");
            assertThat(expired.data()).contains(requestId);
        }
        assertThat(stateService.current().isResting()).isTrue();
        assertThat(feedback.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"result\":\"ERROR\",\"reason\":\"expired\"}");
    }

    @Test
    void secondSignupWhileBusyIsConflict() throws Exception {
        try (SseStream first = openSignup("Mario", "Rossi")) {
            first.next();

            HttpResponse<String> second = http.send(signupRequest("Luigi", "Verdi"), HttpResponse.BodyHandlers.ofString());

            assertThat(second.statusCode()).isEqualTo(409);
            assertThat(second.headers().firstValue("Content-Type")).hasValueSatisfying(
                    ct -> assertThat(ct).startsWith("application/problem+json"));
            assertThat(second.body()).contains("\"code\":\"system_busy\"");
        }
    }

    @Test
    void explicitCancelReturnsToIdleImmediately() throws Exception {
        try (SseStream stream = openSignup("Mario", "Rossi")) {
            String requestId = requestIdOf(stream.next());

            HttpResponse<String> cancel = http.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/signup/" + requestId + "/cancel"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(cancel.statusCode()).isEqualTo(204);
            // subito, senza aspettare heartbeat o timeout
            assertThat(stateService.current().isResting()).isTrue();
            SseEvent cancelled = stream.next();
            assertThat(cancelled.name()).isEqualTo("cancelled");
            assertThat(cancelled.data()).contains(requestId);
            assertThat(stream.isClosedByServer()).isTrue();
        }
        // A1 lo sa da un feedback dedicato, non deve dedurlo dallo status
        assertThat(feedback.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"result\":\"CANCELLED\"}");
    }

    @Test
    void closingTheStreamCancelsTheSignup() throws Exception {
        SseStream stream = openSignup("Mario", "Rossi");
        stream.next();
        assertThat(stateService.current().isResting()).isFalse();

        stream.close(); // il FE chiude la pagina

        // il server se ne accorge al prossimo heartbeat (300ms nei test)
        for (int i = 0; i < 25 && !stateService.current().isResting(); i++) {
            Thread.sleep(100);
        }
        assertThat(stateService.current().isResting()).as("signup annullato dopo la chiusura del client").isTrue();
    }

    // ---- Helper ----

    private SseStream openSignup(String firstName, String lastName) throws Exception {
        HttpResponse<InputStream> response = http.send(signupRequest(firstName, lastName), HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                ct -> assertThat(ct).startsWith("text/event-stream"));
        return new SseStream(response.body());
    }

    private HttpRequest signupRequest(String firstName, String lastName) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/signup"))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream, application/problem+json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"first_name\": \"" + firstName + "\", \"last_name\": \"" + lastName + "\"}"))
                .build();
    }

    private String requestIdOf(SseEvent waiting) {
        assertThat(waiting.name()).isEqualTo("waiting");
        Map<?, ?> data = json.readValue(waiting.data(), Map.class);
        assertThat(data.get("expires_at")).isNotNull();
        return (String) data.get("request_id");
    }

    private void scanForSignup(String uid, String requestId) throws Exception {
        String payload = "{\"uid\": \"" + uid + "\", \"request_id\": \"" + requestId + "\"}";
        a1.publish(props.topics().nfcSignup(), payload.getBytes(StandardCharsets.UTF_8), 1, false);
    }

    private void awaitBackendListening() throws Exception {
        for (int i = 0; i < 20; i++) {
            String probe = "{\"uid\": \"" + randomUid() + "\"}";
            a1.publish(props.topics().nfcScan(), probe.getBytes(StandardCharsets.UTF_8), 1, false);
            if (feedback.poll(500, TimeUnit.MILLISECONDS) != null) {
                Thread.sleep(200);
                feedback.clear();
                return;
            }
        }
        throw new AssertionError("Il backend non risponde su MQTT");
    }

    private String newUid() {
        String uid = randomUid();
        createdUids.add(uid);
        return uid;
    }

    private static String randomUid() {
        return "FD%06X".formatted(ThreadLocalRandom.current().nextInt(0x1000000));
    }

    /** Lettore SSE minimale: un thread legge le righe e accoda gli eventi completi. */
    static final class SseStream implements AutoCloseable {

        private static final SseEvent END = new SseEvent("<end>", "");
        private final InputStream body;
        private final BlockingQueue<SseEvent> events = new LinkedBlockingQueue<>();
        private volatile boolean closedByServer;

        SseStream(InputStream body) {
            this.body = body;
            Thread reader = new Thread(this::read, "sse-reader");
            reader.setDaemon(true);
            reader.start();
        }

        private void read() {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                String name = null;
                StringBuilder data = new StringBuilder();
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.isEmpty()) {
                        if (name != null || !data.isEmpty()) {
                            events.add(new SseEvent(name != null ? name : "message", data.toString()));
                        }
                        name = null;
                        data.setLength(0);
                    } else if (line.startsWith("event:")) {
                        name = line.substring(6).trim();
                    } else if (line.startsWith("data:")) {
                        data.append(line.substring(5));
                    } // le righe ":" sono commenti (heartbeat)
                }
                closedByServer = true;
            } catch (Exception ignored) {
                // chiusura lato client
            } finally {
                events.add(END);
            }
        }

        SseEvent next() throws InterruptedException {
            SseEvent event = events.poll(6, TimeUnit.SECONDS);
            assertThat(event).as("evento SSE ricevuto").isNotNull().isNotEqualTo(END);
            return event;
        }

        boolean isClosedByServer() throws InterruptedException {
            SseEvent end = events.poll(3, TimeUnit.SECONDS);
            return end == END && closedByServer;
        }

        @Override
        public void close() throws Exception {
            body.close();
        }
    }
}
