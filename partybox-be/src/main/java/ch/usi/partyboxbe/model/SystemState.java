package ch.usi.partyboxbe.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Stato corrente del sistema, immutabile. In {@code IDLE} tutti gli altri campi sono null;
 * in {@code SIGNUP} e {@code MEASURING} ci sono {@code requestId} ed {@code expiresAt};
 * in {@code MEASURING} anche l'utente ({@code userId}, {@code userName} per i display).
 */
public record SystemState(Phase phase, UUID requestId, Long userId, String userName, Instant expiresAt) {

    private static final SystemState IDLE = new SystemState(Phase.IDLE, null, null, null, null);

    public static SystemState idle() {
        return IDLE;
    }

    public static SystemState signup(UUID requestId, Instant expiresAt) {
        return new SystemState(Phase.SIGNUP, requestId, null, null, expiresAt);
    }

    public static SystemState measuring(UUID requestId, long userId, String userName, Instant expiresAt) {
        return new SystemState(Phase.MEASURING, requestId, userId, userName, expiresAt);
    }

    public boolean isIdle() {
        return phase == Phase.IDLE;
    }

    /** {@code true} se lo stato appartiene alla richiesta indicata. */
    public boolean belongsTo(UUID id) {
        return requestId != null && requestId.equals(id);
    }
}
