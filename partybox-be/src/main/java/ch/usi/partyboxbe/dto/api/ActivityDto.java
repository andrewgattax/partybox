package ch.usi.partyboxbe.dto.api;

import java.util.List;

/** Risposta di {@code GET /api/activity}: ultime registrazioni e ultime misure, più recenti prima. */
public record ActivityDto(List<RegistrationDto> registrations, List<MeasurementLogDto> measurements) {
}
