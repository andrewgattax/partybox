package ch.usi.partyboxbe.dto.mqtt;

import com.fasterxml.jackson.annotation.JsonInclude;

/** {@code alcolbox/sensor/status} (BE → A2, retained): stato dei LED/display dell'etilometro. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SensorStatusMessage(State state, Long userId, String name) {

    public enum State { IDLE, MEASURING }

    public static SensorStatusMessage idle() {
        return new SensorStatusMessage(State.IDLE, null, null);
    }

    public static SensorStatusMessage measuring(long userId, String name) {
        return new SensorStatusMessage(State.MEASURING, userId, name);
    }
}
