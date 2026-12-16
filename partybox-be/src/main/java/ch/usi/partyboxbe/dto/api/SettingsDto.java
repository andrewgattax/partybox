package ch.usi.partyboxbe.dto.api;

/** Impostazioni della serata, cambiate dalla dashboard ({@code GET|PATCH /api/settings}). */
public record SettingsDto(boolean takeoverEnabled) {
}
