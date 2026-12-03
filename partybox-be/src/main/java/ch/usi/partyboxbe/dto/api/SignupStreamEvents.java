package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.event.SignupFailedEvent;
import java.util.UUID;

/** Payload degli eventi SSE di esito del signup (PROJECT_SPECS §5c). */
public final class SignupStreamEvents {

    private SignupStreamEvents() {
    }

    /** {@code event: done} */
    public record Done(UUID requestId, long userId) {}

    /** {@code event: failed} */
    public record Failed(UUID requestId, SignupFailedEvent.Reason reason) {}

    /** {@code event: expired} */
    public record Expired(UUID requestId) {}

    /** {@code event: cancelled} */
    public record Cancelled(UUID requestId) {}
}
