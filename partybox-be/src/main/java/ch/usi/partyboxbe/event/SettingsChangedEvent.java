package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.dto.api.SettingsDto;

/** Impostazioni della serata cambiate dalla dashboard. */
public record SettingsChangedEvent(SettingsDto settings) {
}
