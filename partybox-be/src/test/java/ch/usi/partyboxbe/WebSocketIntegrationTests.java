package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.mqtt.MeasureResultMessage;
import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.service.DevicePresenceService;
import ch.usi.partyboxbe.service.MeasurementService;
import ch.usi.partyboxbe.service.SystemStateService;
import ch.usi.partyboxbe.service.UserService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket reale su {@code /ws} con due client. La misura si guida chiamando direttamente
 * MeasurementService (il percorso MQTT è già coperto da MeasurementFlowIntegrationTests).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class WebSocketIntegrationTests {

    @LocalServerPort int port;
    @Autowired UserService userService;
    @Autowired MeasurementService measurementService;
    @Autowired SystemStateService stateService;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired DevicePresenceService presenceService;

    final List<WebSocketSession> sessions = new ArrayList<>();
    final List<Long> createdUsers = new ArrayList<>();

    /**
     * Arduino online e sensore pronto, a prescindere dalla presenza retained sul broker: un A2 vero sullo
     * stesso broker (o il suo Last Will) farebbe rifiutare i login con sensor_not_ready, senza A1 il
     * sistema sarebbe OFFLINE. Prima di aprire i WebSocket,
     * così l'eventuale messaggio devices finisce nello snapshot.
     */
    @BeforeEach
    void sensorReady() {
        presenceService.update(Device.NFC, true, null);
        presenceService.update(Device.SENSOR, true, true);
    }

    @AfterEach
    void tearDown() throws Exception {
        var state = stateService.current();
        if (!state.isResting()) {
            stateService.cancel(state.requestId());
        }
        for (WebSocketSession s : sessions) {
            s.close();
        }
        for (long id : createdUsers) {
            jdbc.update("delete from measurements where user_id = ?", id);
            jdbc.update("delete from users where id = ?", id);
        }
    }

    @Test
    void newClientGetsLeaderboardStatusDevicesAndSettingsSnapshot() throws Exception {
        Client client = connect();

        List<String> types = List.of(client.next().get("type").toString(), client.next().get("type").toString(),
                client.next().get("type").toString(), client.next().get("type").toString());

        assertThat(types).containsExactlyInAnyOrder("leaderboard", "status", "devices", "settings");
    }

    @Test
    void completedMeasurementIsBroadcastToAllClients() throws Exception {
        String uid = randomUid();
        UserDto mario = register("Mario", "Rossi", uid);
        Client first = connect();
        Client second = connect();
        first.skipSnapshot();
        second.skipSnapshot();

        measurementService.onCardScanned(uid);
        UUID requestId = stateService.current().requestId();
        measurementService.onMeasureResult(new MeasureResultMessage(mario.id(), requestId, 1234, null));

        for (Client client : List.of(first, second)) {
            Map<?, ?> result = client.nextOfType("measure_result");
            assertThat(((Number) result.get("user_id")).longValue()).isEqualTo(mario.id());
            assertThat(result.get("value_mv")).isEqualTo(1234);
            assertThat(result.get("first_name")).isEqualTo("Mario");
            assertThat(result.get("measured_at")).isNotNull();

            Map<?, ?> leaderboard = client.nextOfType("leaderboard");
            assertThat((List<?>) leaderboard.get("entries")).anySatisfy(entry -> {
                Map<?, ?> e = (Map<?, ?>) entry;
                assertThat(((Number) e.get("user_id")).longValue()).isEqualTo(mario.id());
                assertThat(e.get("last_value_mv")).isEqualTo(1234);
            });
        }
    }

    @Test
    void measurementLifecycleMessagesInOrder() throws Exception {
        String uid = randomUid();
        UserDto mario = register("Mario", "Rossi", uid);
        Client client = connect();
        client.skipSnapshot();

        measurementService.onCardScanned(uid);
        UUID requestId = stateService.current().requestId();
        measurementService.onMeasureResult(new MeasureResultMessage(mario.id(), requestId, 900, null));

        List<String> types = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            types.add(client.next().get("type").toString());
        }
        // status MEASURING, measure_started, status IDLE, measure_result, leaderboard
        assertThat(types).containsExactly("status", "measure_started", "status", "measure_result", "leaderboard");
    }

    @Test
    void unknownCardIsBroadcast() throws Exception {
        Client client = connect();
        client.skipSnapshot();
        String uid = randomUid();

        measurementService.onCardScanned(uid);

        assertThat(client.nextOfType("card_unknown").get("uid")).isEqualTo(uid);
    }

    // ---- Helper ----

    private UserDto register(String first, String last, String uid) {
        UserDto user = userService.register(first, last, uid);
        createdUsers.add(user.id());
        return user;
    }

    private Client connect() throws Exception {
        Client client = new Client();
        WebSocketSession session = new StandardWebSocketClient()
                .execute(client, "ws://localhost:" + port + "/ws")
                .get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return client;
    }

    private static String randomUid() {
        return "FC%06X".formatted(ThreadLocalRandom.current().nextInt(0x1000000));
    }

    final class Client extends TextWebSocketHandler {

        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            messages.add(message.getPayload());
        }

        Map<?, ?> next() throws InterruptedException {
            String raw = messages.poll(5, TimeUnit.SECONDS);
            assertThat(raw).as("messaggio WebSocket ricevuto").isNotNull();
            return json.readValue(raw, Map.class);
        }

        Map<?, ?> nextOfType(String type) throws InterruptedException {
            for (int i = 0; i < 10; i++) {
                Map<?, ?> message = next();
                if (type.equals(message.get("type"))) {
                    return message;
                }
            }
            throw new AssertionError("Nessun messaggio di tipo " + type);
        }

        void skipSnapshot() throws InterruptedException {
            next(); // leaderboard
            next(); // status
            next(); // devices
            next(); // settings
        }
    }
}
