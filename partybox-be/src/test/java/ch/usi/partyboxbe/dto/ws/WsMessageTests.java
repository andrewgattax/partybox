package ch.usi.partyboxbe.dto.ws;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.LeaderboardEntryDto;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsCardUnknown;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsLeaderboard;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureFailed;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureResult;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsMeasureStarted;
import ch.usi.partyboxbe.dto.ws.WsMessage.WsStatus;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.support.TestJson;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectWriter;

/** JSON esatto di ogni messaggio WebSocket (PROJECT_SPECS §5d). */
class WsMessageTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");
    final ObjectWriter writer = TestJson.mapper().writerFor(WsMessage.class);

    @Test
    void leaderboard() {
        var dto = new LeaderboardDto(List.of(new LeaderboardEntryDto(1, 42, "Mario", "Rossi", 1234, 3, NOW)), NOW);

        assertThat(writer.writeValueAsString(WsLeaderboard.from(dto))).isEqualTo(
                "{\"type\":\"leaderboard\",\"generated_at\":\"2026-12-03T20:00:00Z\",\"entries\":[{\"rank\":1,"
                + "\"user_id\":42,\"first_name\":\"Mario\",\"last_name\":\"Rossi\",\"best_value_mv\":1234,"
                + "\"measurements_count\":3,\"last_measured_at\":\"2026-12-03T20:00:00Z\"}]}");
    }

    @Test
    void statusOmitsNullsAndRequestId() {
        assertThat(writer.writeValueAsString(WsStatus.from(SystemState.idle())))
                .isEqualTo("{\"type\":\"status\",\"state\":\"IDLE\"}");
        assertThat(writer.writeValueAsString(WsStatus.from(SystemState.signup(UUID.randomUUID(), NOW))))
                .isEqualTo("{\"type\":\"status\",\"state\":\"SIGNUP\",\"expires_at\":\"2026-12-03T20:00:00Z\"}");
        assertThat(writer.writeValueAsString(WsStatus.from(SystemState.measuring(UUID.randomUUID(), 42, "Mario Rossi", NOW))))
                .isEqualTo("{\"type\":\"status\",\"state\":\"MEASURING\",\"user_id\":42,\"expires_at\":\"2026-12-03T20:00:00Z\"}");
    }

    @Test
    void measurementMessages() {
        assertThat(writer.writeValueAsString(WsMeasureStarted.from(new UserDto(42, "Mario", "Rossi", NOW))))
                .isEqualTo("{\"type\":\"measure_started\",\"user_id\":42,\"first_name\":\"Mario\",\"last_name\":\"Rossi\"}");
        assertThat(writer.writeValueAsString(new WsMeasureResult(42, 1234)))
                .isEqualTo("{\"type\":\"measure_result\",\"user_id\":42,\"value_mv\":1234}");
        assertThat(writer.writeValueAsString(new WsMeasureFailed(42, MeasurementFailedEvent.Reason.TIMEOUT)))
                .isEqualTo("{\"type\":\"measure_failed\",\"user_id\":42,\"reason\":\"timeout\"}");
    }

    @Test
    void cardUnknown() {
        assertThat(writer.writeValueAsString(new WsCardUnknown("04A1B2C3")))
                .isEqualTo("{\"type\":\"card_unknown\",\"uid\":\"04A1B2C3\"}");
    }
}
