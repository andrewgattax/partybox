package ch.usi.partyboxbe.dto.mqtt;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** {@code alcolbox/nfc/signup} (A1 → BE): card scansionata durante un signup. */
public record NfcSignupMessage(@NotBlank String uid, @NotNull UUID requestId) {
}
