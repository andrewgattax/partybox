package ch.usi.partyboxbe.dto.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Presenza di un Arduino. {@code since} è null finché il BE non ha ricevuto nulla. {@code ready}
 * (solo il sensore) dice se ha finito il riscaldamento; omesso se il dispositivo non l'ha dichiarato.
 */
public record DevicePresenceDto(boolean online, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean ready, Instant since) {

    public static DevicePresenceDto unknown() {
        return new DevicePresenceDto(false, null, null);
    }
}
