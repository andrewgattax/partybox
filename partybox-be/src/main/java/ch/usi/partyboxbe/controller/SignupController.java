package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.controller.sse.SignupStreamRegistry;
import ch.usi.partyboxbe.dto.api.SignupRequest;
import ch.usi.partyboxbe.dto.api.SignupTicket;
import ch.usi.partyboxbe.service.SignupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * {@code POST /api/signup}: risponde con uno stream SSE (PROJECT_SPECS §5c).
 * Il signup parte <em>prima</em> di aprire lo stream, così validazione e sistema occupato
 * escono come {@code application/problem+json} (BACKEND_SPECS.md, A.3).
 */
@RestController
@RequestMapping("/api/signup")
@RequiredArgsConstructor
public class SignupController {

    private final SignupService signupService;
    private final SignupStreamRegistry streams;

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter signup(@Valid @RequestBody SignupRequest request) {
        SignupTicket ticket = signupService.start(request.firstName(), request.lastName());
        return streams.open(ticket);
    }
}
