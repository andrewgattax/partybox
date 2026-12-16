package ch.usi.partyboxbe.dto.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * Body di {@code PUT /api/users/{id}/override}: mg/l da imporre, 2 decimali. Il massimo è il valore più
 * alto che sta nel fondo scala del sensore (3300 mV, PROJECT_SPECS §6b).
 */
public record OverrideRequest(
        @NotNull @DecimalMin("0.00") @DecimalMax("2.06") @Digits(integer = 1, fraction = 2) BigDecimal mgL) {
}
