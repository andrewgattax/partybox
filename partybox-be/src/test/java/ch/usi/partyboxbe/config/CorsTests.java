package ch.usi.partyboxbe.config;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.usi.partyboxbe.controller.LeaderboardController;
import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.service.LeaderboardService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** CORS su /api/** per il FE (application.yaml: http://*:5173, qualsiasi host sulla 5173). */
@WebMvcTest(LeaderboardController.class)
class CorsTests {

    static final String FE = "http://localhost:5173";

    @Autowired MockMvc mvc;
    @MockitoBean LeaderboardService leaderboardService;

    @Test
    void preflightFromFrontendIsAllowed() throws Exception {
        mvc.perform(options("/api/signup")
                        .header(HttpHeaders.ORIGIN, FE)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FE))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET,POST,PUT,PATCH,DELETE,OPTIONS"));
    }

    @Test
    void simpleRequestFromFrontendGetsAllowOriginHeader() throws Exception {
        when(leaderboardService.getLeaderboard()).thenReturn(new LeaderboardDto(List.of(), Instant.now()));

        mvc.perform(get("/api/leaderboard").header(HttpHeaders.ORIGIN, FE))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FE));
    }

    @Test
    void frontendOnAnotherLanHostIsAllowed() throws Exception {
        for (String origin : new String[] {"http://192.168.1.50:5173", "http://127.0.0.1:5173", "http://partybox.local:5173"}) {
            mvc.perform(options("/api/signup")
                            .header(HttpHeaders.ORIGIN, origin)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin));
        }
    }

    @Test
    void otherPortsAreRejected() throws Exception {
        mvc.perform(options("/api/leaderboard")
                        .header(HttpHeaders.ORIGIN, "http://192.168.1.50:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void otherOriginsAreRejected() throws Exception {
        mvc.perform(options("/api/leaderboard")
                        .header(HttpHeaders.ORIGIN, "http://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden());
    }
}
