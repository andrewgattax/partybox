package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.UserDto;
import java.time.Instant;
import java.util.UUID;

/**
 * Misura salvata. Pubblicato dentro la transazione: chi deve leggere il DB aggiornato
 * (es. leaderboard) usi {@code @TransactionalEventListener(phase = AFTER_COMMIT)}.
 */
public record MeasurementCompletedEvent(UUID requestId, UserDto user, int valueMv, Instant measuredAt) {
}
