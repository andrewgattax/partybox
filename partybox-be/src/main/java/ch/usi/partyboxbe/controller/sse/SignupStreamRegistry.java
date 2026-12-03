package ch.usi.partyboxbe.controller.sse;

import ch.usi.partyboxbe.config.PartyboxProperties;
import ch.usi.partyboxbe.config.SchedulingConfig;
import ch.usi.partyboxbe.dto.api.SignupStreamEvents;
import ch.usi.partyboxbe.dto.api.SignupTicket;
import ch.usi.partyboxbe.event.SignupCancelledEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.event.SignupExpiredEvent;
import ch.usi.partyboxbe.event.SignupFailedEvent;
import ch.usi.partyboxbe.service.SignupService;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Stream SSE aperti dal signup, uno per {@code requestId}. Traduce gli eventi di esito in
 * eventi SSE ({@code done}, {@code failed}, {@code expired}, {@code cancelled}) e chiude lo stream.
 *
 * <p>Il FE annulla esplicitamente con {@code POST /api/signup/{id}/cancel}. Come rete di sicurezza
 * ogni stream ha un heartbeat (commento SSE): Tomcat si accorge che il client ha chiuso la
 * connessione solo scrivendo, e la scrittura fallita annulla il signup. Dietro un proxy (es. la
 * porta pubblicata da Docker) può però accorgersene solo dopo diversi heartbeat.
 */
@Slf4j
@Component
public class SignupStreamRegistry {

    /** Margine oltre la scadenza del signup, per lasciare il tempo all'evento {@code expired}. */
    private static final long TIMEOUT_MARGIN_MS = 5_000;

    private final SignupService signupService;
    private final PartyboxProperties props;
    private final TaskScheduler scheduler;
    private final Map<UUID, Stream> streams = new ConcurrentHashMap<>();

    private record Stream(SseEmitter emitter, ScheduledFuture<?> heartbeat) {}

    public SignupStreamRegistry(
            SignupService signupService,
            PartyboxProperties props,
            @Qualifier(SchedulingConfig.TIMEOUT_SCHEDULER) TaskScheduler scheduler) {
        this.signupService = signupService;
        this.props = props;
        this.scheduler = scheduler;
    }

    /** Apre lo stream del signup e invia subito {@code waiting}. */
    public SseEmitter open(SignupTicket ticket) {
        UUID requestId = ticket.requestId();
        SseEmitter emitter = new SseEmitter(props.signup().timeout().toMillis() + TIMEOUT_MARGIN_MS);
        Duration every = props.signup().heartbeat();
        ScheduledFuture<?> heartbeat = scheduler.scheduleAtFixedRate(
                () -> heartbeat(requestId), Instant.now().plus(every), every);
        streams.put(requestId, new Stream(emitter, heartbeat));

        emitter.onCompletion(() -> closed(requestId));
        emitter.onTimeout(() -> {
            closed(requestId);
            emitter.complete();
        });
        emitter.onError(e -> closed(requestId));

        send(requestId, "waiting", ticket);
        return emitter;
    }

    @EventListener
    public void onCompleted(SignupCompletedEvent event) {
        finish(event.requestId(), "done", new SignupStreamEvents.Done(event.requestId(), event.user().id()));
    }

    @EventListener
    public void onFailed(SignupFailedEvent event) {
        finish(event.requestId(), "failed", new SignupStreamEvents.Failed(event.requestId(), event.reason()));
    }

    @EventListener
    public void onExpired(SignupExpiredEvent event) {
        finish(event.requestId(), "expired", new SignupStreamEvents.Expired(event.requestId()));
    }

    @EventListener
    public void onCancelled(SignupCancelledEvent event) {
        finish(event.requestId(), "cancelled", new SignupStreamEvents.Cancelled(event.requestId()));
    }

    /** Per i test: numero di stream aperti. */
    int openStreams() {
        return streams.size();
    }

    private void finish(UUID requestId, String name, Object payload) {
        Stream stream = streams.get(requestId);
        if (stream == null) {
            log.debug("[SSE] Esito {} per richiesta {} senza stream aperto", name, requestId);
            return;
        }
        if (send(requestId, name, payload)) {
            stream.emitter().complete();
        }
    }

    private boolean send(UUID requestId, String name, Object payload) {
        Stream stream = streams.get(requestId);
        if (stream == null) {
            return false;
        }
        try {
            stream.emitter().send(SseEmitter.event().name(name).data(payload, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            clientGone(requestId, stream, e);
            return false;
        }
    }

    private void heartbeat(UUID requestId) {
        Stream stream = streams.get(requestId);
        if (stream == null) {
            return;
        }
        try {
            stream.emitter().send(SseEmitter.event().comment("ping"));
        } catch (IOException | IllegalStateException e) {
            clientGone(requestId, stream, e);
        }
    }

    private void clientGone(UUID requestId, Stream stream, Exception e) {
        log.debug("[SSE] Client del signup {} non più raggiungibile: {}", requestId, e.getMessage());
        closed(requestId);
        stream.emitter().completeWithError(e);
    }

    /** Chiusura dello stream per qualunque motivo: annulla il signup se ancora attivo. Idempotente. */
    private void closed(UUID requestId) {
        Stream stream = streams.remove(requestId);
        if (stream == null) {
            return;
        }
        stream.heartbeat().cancel(false);
        signupService.cancel(requestId);
    }
}
