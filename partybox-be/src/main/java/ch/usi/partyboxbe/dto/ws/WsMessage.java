package ch.usi.partyboxbe.dto.ws;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.LeaderboardEntryDto;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.Instant;
import java.util.List;

/**
 * Messaggi WebSocket BE → FE (PROJECT_SPECS §5d): un JSON con campo {@code type}.
 * Va serializzato come {@code WsMessage} ({@code writerFor(WsMessage.class)}) perché
 * il campo {@code type} venga aggiunto.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(WsMessage.WsLeaderboard.class),
    @JsonSubTypes.Type(WsMessage.WsStatus.class),
    @JsonSubTypes.Type(WsMessage.WsMeasureStarted.class),
    @JsonSubTypes.Type(WsMessage.WsMeasureResult.class),
    @JsonSubTypes.Type(WsMessage.WsMeasureFailed.class),
    @JsonSubTypes.Type(WsMessage.WsCardUnknown.class),
})
public sealed interface WsMessage {

    @JsonTypeName("leaderboard")
    record WsLeaderboard(Instant generatedAt, List<LeaderboardEntryDto> entries) implements WsMessage {
        public static WsLeaderboard from(LeaderboardDto leaderboard) {
            return new WsLeaderboard(leaderboard.generatedAt(), leaderboard.entries());
        }
    }

    /** Stato globale; il {@code request_id} non è esposto. */
    @JsonTypeName("status")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record WsStatus(Phase state, Long userId, Instant expiresAt) implements WsMessage {
        public static WsStatus from(SystemState state) {
            return new WsStatus(state.phase(), state.userId(), state.expiresAt());
        }
    }

    @JsonTypeName("measure_started")
    record WsMeasureStarted(long userId, String firstName, String lastName) implements WsMessage {
        public static WsMeasureStarted from(UserDto user) {
            return new WsMeasureStarted(user.id(), user.firstName(), user.lastName());
        }
    }

    @JsonTypeName("measure_result")
    record WsMeasureResult(long userId, int valueMv) implements WsMessage {}

    @JsonTypeName("measure_failed")
    record WsMeasureFailed(long userId, MeasurementFailedEvent.Reason reason) implements WsMessage {}

    @JsonTypeName("card_unknown")
    record WsCardUnknown(String uid) implements WsMessage {}
}
