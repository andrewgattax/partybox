package ch.usi.partyboxbe.dto.mqtt;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * {@code alcolbox/measure/result} (A2 → BE): misura completata. L'intervallo di
 * {@code valueMv} si controlla nel service (capitolo 6), qui solo la presenza dei campi.
 */
public record MeasureResultMessage(@NotNull Long userId, @NotNull UUID requestId, @NotNull Integer valueMv) {
}
