package ch.usi.partyboxbe.dto.api;

import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Risposta di {@code GET /api/status}. Il {@code request_id} non è esposto: serve solo
 * tra backend e lettore NFC.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StatusDto(Phase state, Long userId, Instant expiresAt) {

    public static StatusDto from(SystemState state) {
        return new StatusDto(state.phase(), state.userId(), state.expiresAt());
    }
}
