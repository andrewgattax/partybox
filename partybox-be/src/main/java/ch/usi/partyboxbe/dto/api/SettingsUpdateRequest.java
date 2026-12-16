package ch.usi.partyboxbe.dto.api;

import jakarta.validation.constraints.NotNull;

/** Body di {@code PATCH /api/settings}. */
public record SettingsUpdateRequest(@NotNull Boolean takeoverEnabled) {
}
