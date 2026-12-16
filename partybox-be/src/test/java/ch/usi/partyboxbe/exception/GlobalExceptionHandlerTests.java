package ch.usi.partyboxbe.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Verifica il formato degli errori (BACKEND_SPECS.md, A.3) e la configurazione JSON. */
@WebMvcTest(controllers = GlobalExceptionHandlerTests.ErrorTestController.class)
@Import(GlobalExceptionHandlerTests.ErrorTestController.class)
class GlobalExceptionHandlerTests {

    @Autowired MockMvc mvc;

    @ParameterizedTest(name = "{0} → {1} {2}")
    @CsvSource({
        "user_not_found,          404, user_not_found",
        "card_not_registered,     404, card_not_registered",
        "card_already_registered, 409, card_already_registered",
        "system_busy,             409, system_busy",
        "reader_offline,          409, reader_offline",
        "stale_request,           409, stale_request",
        "invalid_device_message,  400, invalid_device_message",
    })
    void domainExceptionsBecomeProblemDetails(String type, int status, String code) throws Exception {
        mvc.perform(get("/test/domain/{type}", type))
                .andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.title").value(ErrorCode.valueOf(code.toUpperCase()).title()))
                .andExpect(jsonPath("$.detail").value(notNullValue()))
                .andExpect(jsonPath("$.instance").value("/test/domain/" + type))
                .andExpect(jsonPath("$.timestamp").value(notNullValue()));
    }

    @Test
    void invalidBodyListsFieldsInSnakeCase() throws Exception {
        mvc.perform(post("/test/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"first_name\": \"\", \"value_mv\": -5}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].field").value("first_name"))
                .andExpect(jsonPath("$.errors[0].message").value(notNullValue()))
                .andExpect(jsonPath("$.errors[1].field").value("value_mv"));
    }

    @Test
    void invalidRequestParamIsValidationFailed() throws Exception {
        mvc.perform(get("/test/params").param("pageSize", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("page_size"));
    }

    @Test
    void brokenJsonIsMalformedRequest() throws Exception {
        mvc.perform(post("/test/validation").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("malformed_request"));
    }

    @Test
    void unexpectedErrorDoesNotLeakInternalMessage() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("internal_error"))
                .andExpect(content().string(not(containsString("segreto"))));
    }

    @Test
    void standardMvcErrorsAreProblemDetailsToo() throws Exception {
        mvc.perform(get("/test/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("not_found"));

        mvc.perform(post("/test/boom"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("method_not_allowed"));
    }

    /** Caso del signup (A.3): errore prima di aprire lo stream SSE → JSON, non event-stream. */
    @Test
    void errorBeforeSseStreamIsProblemJson() throws Exception {
        mvc.perform(post("/test/sse")
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("system_busy"));
    }

    @Test
    void jsonIsSnakeCaseWithIsoDates() throws Exception {
        mvc.perform(get("/test/echo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first_name").value("Mario"))
                .andExpect(jsonPath("$.created_at").value("2026-12-03T20:00:00Z"));
    }

    @Test
    void unknownJsonFieldsAreIgnored() throws Exception {
        mvc.perform(post("/test/echo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"first_name\": \"Luigi\", \"created_at\": \"2026-12-03T20:00:00Z\", \"firmware\": \"1.2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first_name").value("Luigi"));
    }

    // ---- Controller di test ----

    record ValidatedRequest(@NotBlank @Size(max = 100) String firstName, @NotNull @Min(0) Integer valueMv) {}

    record Echo(String firstName, Instant createdAt) {}

    @RestController
    static class ErrorTestController {

        @GetMapping("/test/domain/{type}")
        void domain(@PathVariable String type) {
            throw switch (type) {
                case "user_not_found" -> new UserNotFoundException(42);
                case "card_not_registered" -> new CardNotRegisteredException();
                case "card_already_registered" -> new CardAlreadyRegisteredException();
                case "system_busy" -> new SystemBusyException("Misura in corso");
                case "reader_offline" -> new ReaderOfflineException();
                case "stale_request" -> new StaleRequestException(UUID.randomUUID());
                case "invalid_device_message" -> new InvalidDeviceMessageException("UID malformato");
                default -> new IllegalArgumentException(type);
            };
        }

        @PostMapping("/test/validation")
        ValidatedRequest validation(@Valid @RequestBody ValidatedRequest request) {
            return request;
        }

        @GetMapping("/test/params")
        int params(@RequestParam @Min(1) int pageSize) {
            return pageSize;
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("dettaglio interno segreto");
        }

        @PostMapping(value = "/test/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        SseEmitter sse() {
            throw new SystemBusyException("Misura in corso");
        }

        @GetMapping("/test/echo")
        Echo echo() {
            return new Echo("Mario", Instant.parse("2026-12-03T20:00:00Z"));
        }

        @PostMapping("/test/echo")
        Echo echo(@RequestBody Echo echo) {
            return echo;
        }
    }
}
