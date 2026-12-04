package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.dto.api.DevicesDto;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.model.Device;
import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Presenza degli Arduino (PROJECT_SPECS §4.3), ricavata dai topic {@code nfc/online} e {@code sensor/online}.
 * Pubblica {@link DevicePresenceChangedEvent} solo quando lo stato cambia davvero.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DevicePresenceService {

    private final Clock clock;
    private final ApplicationEventPublisher events;

    private final Map<Device, DevicePresenceDto> presence = new EnumMap<>(Device.class);

    public void update(Device device, boolean online) {
        DevicePresenceDto next;
        synchronized (presence) {
            DevicePresenceDto current = presence.getOrDefault(device, DevicePresenceDto.unknown());
            if (current.since() != null && current.online() == online) {
                return; // nessun cambiamento (es. retained ricevuto di nuovo)
            }
            next = new DevicePresenceDto(online, clock.instant());
            presence.put(device, next);
        }
        log.info("[DEVICE] {} {}", device, online ? "online" : "offline");
        events.publishEvent(new DevicePresenceChangedEvent(device, next));
    }

    public DevicePresenceDto get(Device device) {
        synchronized (presence) {
            return presence.getOrDefault(device, DevicePresenceDto.unknown());
        }
    }

    public DevicesDto snapshot() {
        synchronized (presence) {
            return new DevicesDto(get(Device.NFC), get(Device.SENSOR));
        }
    }
}
