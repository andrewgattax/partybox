package ch.usi.partyboxbe.dto.api;

/** Risposta di {@code GET /api/devices}, stesso contenuto del messaggio WS {@code devices}. */
public record DevicesDto(DevicePresenceDto nfc, DevicePresenceDto sensor) {
}
