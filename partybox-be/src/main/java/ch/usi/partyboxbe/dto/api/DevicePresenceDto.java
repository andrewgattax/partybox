package ch.usi.partyboxbe.dto.api;

import java.time.Instant;

/** Presenza di un Arduino. {@code since} è null finché il BE non ha ricevuto nulla. */
public record DevicePresenceDto(boolean online, Instant since) {

    public static DevicePresenceDto unknown() {
        return new DevicePresenceDto(false, null);
    }
}
