package ch.usi.partyboxbe.dto.mqtt;

import jakarta.validation.constraints.NotBlank;

/** {@code alcolbox/nfc/scan} (A1 → BE): card scansionata in modalità normale (login). */
public record NfcScanMessage(@NotBlank String uid) {
}
