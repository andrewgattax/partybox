package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.dto.api.DevicesDto;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.model.Device;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DevicePresenceServiceTests {

    static final Instant NOW = Instant.parse("2026-12-04T20:00:00Z");

    List<Object> events;
    DevicePresenceService service;

    @BeforeEach
    void setUp() {
        events = new ArrayList<>();
        service = new DevicePresenceService(Clock.fixed(NOW, ZoneOffset.UTC), events::add);
    }

    @Test
    void unknownUntilFirstMessage() {
        assertThat(service.snapshot()).isEqualTo(new DevicesDto(DevicePresenceDto.unknown(), DevicePresenceDto.unknown()));
    }

    @Test
    void onlineAndOfflineAreTrackedPerDevice() {
        service.update(Device.NFC, true);
        service.update(Device.SENSOR, false);

        assertThat(service.snapshot()).isEqualTo(new DevicesDto(
                new DevicePresenceDto(true, NOW), new DevicePresenceDto(false, NOW)));
        assertThat(events).containsExactly(
                new DevicePresenceChangedEvent(Device.NFC, new DevicePresenceDto(true, NOW)),
                new DevicePresenceChangedEvent(Device.SENSOR, new DevicePresenceDto(false, NOW)));
    }

    @Test
    void repeatedStateIsIgnored() {
        service.update(Device.NFC, true);
        service.update(Device.NFC, true);

        assertThat(events).hasSize(1);
    }

    @Test
    void goingOfflinePublishesAgain() {
        service.update(Device.NFC, true);
        service.update(Device.NFC, false);

        assertThat(service.get(Device.NFC).online()).isFalse();
        assertThat(events).hasSize(2);
    }
}
