package ch.usi.partyboxbe.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.usi.partyboxbe.dto.api.ActivityDto;
import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.dto.api.DevicesDto;
import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.MeasurementLogDto;
import ch.usi.partyboxbe.dto.api.RegistrationDto;
import ch.usi.partyboxbe.service.ActivityService;
import ch.usi.partyboxbe.service.DevicePresenceService;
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

@WebMvcTest({LeaderboardController.class, StatusController.class, DevicesController.class, ActivityController.class})
class ReadApiControllerTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean LeaderboardService leaderboardService;
    @MockitoBean SystemStateService stateService;
    @MockitoBean DevicePresenceService presenceService;
    @MockitoBean ActivityService activityService;

    @Test
    void devicesInSnakeCase() throws Exception {
        when(presenceService.snapshot()).thenReturn(new DevicesDto(new DevicePresenceDto(true, null, NOW), DevicePresenceDto.unknown()));

        mvc.perform(get("/api/devices"))
                .andExpect(status().isOk())
                .andExpect(content().json(
                        "{\"nfc\": {\"online\": true, \"since\": \"2026-12-03T20:00:00Z\"}, \"sensor\": {\"online\": false, \"since\": null}}",
                        JsonCompareMode.STRICT));
    }

    @Test
    void activityUsesDefaultAndValidatedLimit() throws Exception {
        when(activityService.recent(20)).thenReturn(new ActivityDto(
                List.of(new RegistrationDto(43, "Luigi", "Verdi", "04A1B2C3", NOW)),
                List.of(new MeasurementLogDto(7, 43, "Luigi", "Verdi", 1500, 0.87, 41, NOW))));

        mvc.perform(get("/api/activity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrations[0].registered_at").value("2026-12-03T20:00:00Z"))
                .andExpect(jsonPath("$.registrations[0].card_uid").value("04A1B2C3"))
                .andExpect(jsonPath("$.measurements[0].measurement_id").value(7))
                .andExpect(jsonPath("$.measurements[0].value_mv").value(1500))
                .andExpect(jsonPath("$.measurements[0].mg_l").value(0.87))
                .andExpect(jsonPath("$.measurements[0].percent").value(41));

        mvc.perform(get("/api/activity").param("limit", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"));
    }

    @Test
    void leaderboardInSnakeCase() throws Exception {
        when(leaderboardService.getLeaderboard()).thenReturn(new LeaderboardDto(List.of(
                new LeaderboardEntryDto(1, 42, "Mario", "Rossi", 1234, 0.69, 32, 3, NOW.minusSeconds(60)),
                new LeaderboardEntryDto(1, 43, "Luigi", "Verdi", 1234, 0.69, 32, 1, NOW.minusSeconds(30))), NOW));

        mvc.perform(get("/api/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.generated_at").value("2026-12-03T20:00:00Z"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].rank").value(1))
                .andExpect(jsonPath("$.entries[0].user_id").value(42))
                .andExpect(jsonPath("$.entries[0].first_name").value("Mario"))
                .andExpect(jsonPath("$.entries[0].last_name").value("Rossi"))
                .andExpect(jsonPath("$.entries[0].last_value_mv").value(1234))
                .andExpect(jsonPath("$.entries[0].last_mg_l").value(0.69))
                .andExpect(jsonPath("$.entries[0].last_percent").value(32))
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
        when(stateService.current()).thenReturn(SystemState.signup(UUID.randomUUID(), "Mario Rossi", NOW.plusSeconds(30)));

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
