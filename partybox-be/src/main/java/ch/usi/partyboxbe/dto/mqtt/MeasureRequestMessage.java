package ch.usi.partyboxbe.dto.mqtt;

import java.util.UUID;

/** {@code alcolbox/measure/request} (BE → A2): avvia una misura per l'utente. */
public record MeasureRequestMessage(long userId, UUID requestId) {
}
