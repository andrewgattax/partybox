package ch.usi.partyboxbe.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.usi.partyboxbe.config.PropertiesConfig;
import ch.usi.partyboxbe.config.SchedulingConfig;
import ch.usi.partyboxbe.controller.sse.SignupStreamRegistry;
import ch.usi.partyboxbe.dto.api.SignupTicket;
import ch.usi.partyboxbe.exception.ReaderOfflineException;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.service.SignupService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(SignupController.class)
@Import({SignupStreamRegistry.class, PropertiesConfig.class, SchedulingConfig.class})
class SignupControllerTests {

    static final UUID REQUEST_ID = UUID.fromString("3f2b8c1e-0000-4000-8000-000000000001");

    @Autowired MockMvc mvc;
    @MockitoBean SignupService signupService;

    @Test
    void opensStreamAndSendsWaitingImmediately() throws Exception {
        when(signupService.start("Mario", "Rossi"))
                .thenReturn(new SignupTicket(REQUEST_ID, Instant.parse("2026-12-03T20:00:30Z")));

        MvcResult result = mvc.perform(signup("{\"first_name\": \"Mario\", \"last_name\": \"Rossi\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        // gli eventi inviati prima del return vengono scritti subito, lo stream resta aperto
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(body)
                .contains("event:waiting")
                .contains("\"request_id\":\"" + REQUEST_ID + "\"")
                .contains("\"expires_at\":\"2026-12-03T20:00:30Z\"");
    }

    @Test
    void invalidNamesAreRejectedBeforeOpeningTheStream() throws Exception {
        mvc.perform(signup("{\"first_name\": \"  \", \"last_name\": \"" + "x".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("first_name"))
                .andExpect(jsonPath("$.errors[1].field").value("last_name"));
        verifyNoInteractions(signupService);
    }

    @Test
    void busySystemIsConflictAsProblemJson() throws Exception {
        when(signupService.start("Mario", "Rossi")).thenThrow(new SystemBusyException("è in corso una misura"));

        mvc.perform(signup("{\"first_name\": \"Mario\", \"last_name\": \"Rossi\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("system_busy"))
                .andExpect(jsonPath("$.detail").value(containsString("misura")));
    }

    @Test
    void offlineReaderIsConflictWithItsOwnCode() throws Exception {
        when(signupService.start("Mario", "Rossi")).thenThrow(new ReaderOfflineException());

        mvc.perform(signup("{\"first_name\": \"Mario\", \"last_name\": \"Rossi\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("reader_offline"));
    }

    @Test
    void cancelIsNoContentWithoutBody() throws Exception {
        mvc.perform(post("/api/signup/{id}/cancel", REQUEST_ID))
                .andExpect(status().isNoContent());
        verify(signupService).cancel(REQUEST_ID);
    }

    @Test
    void cancelWithInvalidIdIsBadRequest() throws Exception {
        mvc.perform(post("/api/signup/non-un-uuid/cancel"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(signupService);
    }

    private static MockHttpServletRequestBuilder signup(String body) {
        return post("/api/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON)
                .content(body);
    }
}
