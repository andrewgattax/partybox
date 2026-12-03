package ch.usi.partyboxbe.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.LeaderboardEntryDto;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.service.LeaderboardService;
import ch.usi.partyboxbe.service.SystemStateService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({LeaderboardController.class, StatusController.class})
class ReadApiControllerTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean LeaderboardService leaderboardService;
    @MockitoBean SystemStateService stateService;

    @Test
    void leaderboardInSnakeCase() throws Exception {
        when(leaderboardService.getLeaderboard()).thenReturn(new LeaderboardDto(List.of(
                new LeaderboardEntryDto(1, 42, "Mario", "Rossi", 1234, 3, NOW.minusSeconds(60)),
                new LeaderboardEntryDto(1, 43, "Luigi", "Verdi", 1234, 1, NOW.minusSeconds(30))), NOW));

        mvc.perform(get("/api/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.generated_at").value("2026-12-03T20:00:00Z"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].rank").value(1))
                .andExpect(jsonPath("$.entries[0].user_id").value(42))
                .andExpect(jsonPath("$.entries[0].first_name").value("Mario"))
                .andExpect(jsonPath("$.entries[0].last_name").value("Rossi"))
                .andExpect(jsonPath("$.entries[0].best_value_mv").value(1234))
                .andExpect(jsonPath("$.entries[0].measurements_count").value(3))
                .andExpect(jsonPath("$.entries[0].last_measured_at").value("2026-12-03T19:59:00Z"));
    }

    @Test
    void emptyLeaderboard() throws Exception {
        when(leaderboardService.getLeaderboard()).thenReturn(new LeaderboardDto(List.of(), NOW));

        mvc.perform(get("/api/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries").isEmpty());
    }

    @Test
    void idleStatusHasOnlyState() throws Exception {
        when(stateService.current()).thenReturn(SystemState.idle());

        mvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"state\": \"IDLE\"}", JsonCompareMode.STRICT));
    }

    @Test
    void signupStatusDoesNotExposeRequestId() throws Exception {
        when(stateService.current()).thenReturn(SystemState.signup(UUID.randomUUID(), NOW.plusSeconds(30)));

        mvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(content().json(
                        "{\"state\": \"SIGNUP\", \"expires_at\": \"2026-12-03T20:00:30Z\"}",
                        JsonCompareMode.STRICT));
    }

    @Test
    void measuringStatusIncludesUser() throws Exception {
        when(stateService.current())
                .thenReturn(SystemState.measuring(UUID.randomUUID(), 42, "Mario Rossi", NOW.plusSeconds(15)));

        mvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("MEASURING"))
                .andExpect(jsonPath("$.user_id").value(42))
                .andExpect(jsonPath("$.expires_at").value("2026-12-03T20:00:15Z"))
                .andExpect(jsonPath("$.request_id").doesNotExist());
    }
}
