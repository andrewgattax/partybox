package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.dto.api.SettingsDto;
import ch.usi.partyboxbe.event.SettingsChangedEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SettingsServiceTests {

    final List<Object> events = new ArrayList<>();

    @Test
    void startsFromConfiguredDefault() {
        assertThat(new SettingsService(events::add, false).current()).isEqualTo(new SettingsDto(false));
        assertThat(new SettingsService(events::add, true).current()).isEqualTo(new SettingsDto(true));
    }

    @Test
    void eventOnlyWhenValueChanges() {
        SettingsService service = new SettingsService(events::add, false);

        assertThat(service.setTakeoverEnabled(false)).isEqualTo(new SettingsDto(false));
        assertThat(events).isEmpty();

        assertThat(service.setTakeoverEnabled(true)).isEqualTo(new SettingsDto(true));
        assertThat(service.current()).isEqualTo(new SettingsDto(true));
        assertThat(events).containsExactly(new SettingsChangedEvent(new SettingsDto(true)));
    }
}
