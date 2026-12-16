package ch.usi.partyboxbe.dto.ws;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.dto.api.DevicesDto;
import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.dto.api.LeaderboardEntryDto;
import ch.usi.partyboxbe.dto.api.SettingsDto;
import ch.usi.partyboxbe.event.DataChangedEvent;
import ch.usi.partyboxbe.event.MeasurementFailedEvent;
import ch.usi.partyboxbe.model.AlcoholScale;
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
    @JsonSubTypes.Type(WsMessage.WsUserRegistered.class),
    @JsonSubTypes.Type(WsMessage.WsDevices.class),
    @JsonSubTypes.Type(WsMessage.WsDataChanged.class),
    @JsonSubTypes.Type(WsMessage.WsSettings.class),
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
    record WsMeasureResult(
            long userId, String firstName, String lastName, int valueMv, double mgL, int percent, Instant measuredAt)
            implements WsMessage {
        public static WsMeasureResult from(UserDto user, int valueMv, Instant measuredAt) {
            AlcoholScale.Reading r = AlcoholScale.fromMillivolts(valueMv);
            return new WsMeasureResult(
                    user.id(), user.firstName(), user.lastName(), valueMv, r.mgL(), r.percent(), measuredAt);
        }
    }

    @JsonTypeName("measure_failed")
    record WsMeasureFailed(long userId, MeasurementFailedEvent.Reason reason) implements WsMessage {}

    @JsonTypeName("card_unknown")
    record WsCardUnknown(String uid) implements WsMessage {}

    /** Nuovo utente registrato (per i log della dashboard; l'esito del signup resta su SSE). */
    @JsonTypeName("user_registered")
    record WsUserRegistered(long userId, String firstName, String lastName, String cardUid, Instant registeredAt)
            implements WsMessage {
        public static WsUserRegistered from(UserDto user, String cardUid) {
            return new WsUserRegistered(user.id(), user.firstName(), user.lastName(), cardUid, user.createdAt());
        }
    }

    /** Dati modificati dalla dashboard: i client ricaricano liste e log. */
    @JsonTypeName("data_changed")
    record WsDataChanged(DataChangedEvent.Scope scope) implements WsMessage {}

    /** Presenza dei due Arduino. */
    @JsonTypeName("devices")
    record WsDevices(DevicePresenceDto nfc, DevicePresenceDto sensor) implements WsMessage {
        public static WsDevices from(DevicesDto devices) {
            return new WsDevices(devices.nfc(), devices.sensor());
        }
    }

    /** Impostazioni della serata (annuncio del nuovo primo sul TV attivo o no). */
    @JsonTypeName("settings")
    record WsSettings(boolean takeoverEnabled) implements WsMessage {
        public static WsSettings from(SettingsDto settings) {
            return new WsSettings(settings.takeoverEnabled());
        }
    }
}
