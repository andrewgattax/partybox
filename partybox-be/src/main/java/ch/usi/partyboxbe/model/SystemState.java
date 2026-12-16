package ch.usi.partyboxbe.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Stato corrente del sistema, immutabile. In {@code IDLE} e {@code WARMUP} tutti gli altri campi sono null;
 * in {@code SIGNUP} e {@code MEASURING} ci sono {@code requestId}, {@code expiresAt} e {@code userName}
 * (per il display di A1: chi si sta registrando o chi sta soffiando); in {@code MEASURING} anche
 * {@code userId}.
 */
public record SystemState(Phase phase, UUID requestId, Long userId, String userName, Instant expiresAt) {

    private static final SystemState IDLE = new SystemState(Phase.IDLE, null, null, null, null);
    private static final SystemState WARMUP = new SystemState(Phase.WARMUP, null, null, null, null);

    public static SystemState idle() {
        return IDLE;
    }

    public static SystemState warmup() {
        return WARMUP;
    }

    public static SystemState signup(UUID requestId, String userName, Instant expiresAt) {
        return new SystemState(Phase.SIGNUP, requestId, null, userName, expiresAt);
    }

    public static SystemState measuring(UUID requestId, long userId, String userName, Instant expiresAt) {
        return new SystemState(Phase.MEASURING, requestId, userId, userName, expiresAt);
    }

    public boolean isIdle() {
        return phase == Phase.IDLE;
    }

    /** {@code true} se non c'è nessuna operazione in corso ({@code IDLE} o {@code WARMUP}). */
    public boolean isResting() {
        return phase == Phase.IDLE || phase == Phase.WARMUP;
    }

    /** {@code true} se lo stato appartiene alla richiesta indicata. */
    public boolean belongsTo(UUID id) {
        return requestId != null && requestId.equals(id);
    }
}
