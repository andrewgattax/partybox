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
        service.update(Device.NFC, true, null);
        service.update(Device.SENSOR, false, null);

        assertThat(service.snapshot()).isEqualTo(new DevicesDto(
                new DevicePresenceDto(true, null, NOW), new DevicePresenceDto(false, null, NOW)));
        assertThat(events).containsExactly(
                new DevicePresenceChangedEvent(Device.NFC, new DevicePresenceDto(true, null, NOW)),
                new DevicePresenceChangedEvent(Device.SENSOR, new DevicePresenceDto(false, null, NOW)));
    }

    @Test
    void repeatedStateIsIgnored() {
        service.update(Device.NFC, true, null);
        service.update(Device.NFC, true, null);

        assertThat(events).hasSize(1);
    }

    @Test
    void sensorReadinessIsTrackedAndChangesPublish() {
        service.update(Device.SENSOR, true, false);
        service.update(Device.SENSOR, true, false);
        service.update(Device.SENSOR, true, true);

        assertThat(service.get(Device.SENSOR)).isEqualTo(new DevicePresenceDto(true, true, NOW));
        assertThat(events).hasSize(2);
    }

    @Test
    void offlineIsNeverReady() {
        service.update(Device.SENSOR, false, true);

        assertThat(service.get(Device.SENSOR).ready()).isNull();
    }

    @Test
    void sensorNotReadyOnlyWhenDeclaredOfflineOrWarmingUp() {
        assertThat(service.sensorNotReady()).as("mai sentito: firmware senza presenza").isFalse();

        service.update(Device.SENSOR, true, null);
        assertThat(service.sensorNotReady()).as("online, ready non dichiarato").isFalse();

        service.update(Device.SENSOR, true, false);
        assertThat(service.sensorNotReady()).as("in riscaldamento").isTrue();

        service.update(Device.SENSOR, true, true);
        assertThat(service.sensorNotReady()).as("pronto").isFalse();

        service.update(Device.SENSOR, false, null);
        assertThat(service.sensorNotReady()).as("offline").isTrue();
    }

    @Test
    void goingOfflinePublishesAgain() {
        service.update(Device.NFC, true, null);
        service.update(Device.NFC, false, null);

        assertThat(service.get(Device.NFC).online()).isFalse();
        assertThat(events).hasSize(2);
    }
}
