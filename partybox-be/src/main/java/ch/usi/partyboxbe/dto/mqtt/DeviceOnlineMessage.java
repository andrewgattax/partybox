package ch.usi.partyboxbe.dto.mqtt;

import jakarta.validation.constraints.NotNull;

/**
 * {@code alcolbox/nfc/online} e {@code alcolbox/sensor/online} (Arduino → BE, retained):
 * presenza del dispositivo. {@code false} arriva anche come Last Will dal broker (PROJECT_SPECS §4.3).
 * {@code ready} solo da A2: {@code false} durante il riscaldamento del sensore, assente dagli altri.
 */
public record DeviceOnlineMessage(@NotNull Boolean online, Boolean ready) {
}
