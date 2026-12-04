package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.model.Device;

/** Un Arduino è diventato online o offline. */
public record DevicePresenceChangedEvent(Device device, DevicePresenceDto presence) {
}
