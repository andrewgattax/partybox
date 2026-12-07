package ch.usi.partyboxbe.dto.mqtt;

import java.util.UUID;

/**
 * {@code alcolbox/measure/request} (BE → A2): avvia una misura per l'utente. {@code name} è per il
 * display di A2, {@code expiresInS} sono i secondi a disposizione (il timeout misura del BE, che resta
 * l'unica fonte di verità).
 */
public record MeasureRequestMessage(long userId, UUID requestId, String name, long expiresInS) {
}
