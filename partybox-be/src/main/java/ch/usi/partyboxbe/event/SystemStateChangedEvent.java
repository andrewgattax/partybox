package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;

/**
 * Transizione della macchina a stati. Pubblicato da
 * {@link ch.usi.partyboxbe.service.SystemStateService} fuori dal blocco critico: chi deve
 * riflettere lo stato corrente (LED, WebSocket) legga {@code SystemStateService.current()}
 * invece di fidarsi dell'ordine di arrivo degli eventi.
 */
public record SystemStateChangedEvent(SystemState previous, SystemState current, Reason reason) {

    public enum Reason {
        /** Entrata in SIGNUP o MEASURING. */
        STARTED,
        /** Operazione conclusa (scan ricevuto, misura arrivata, anche con esito negativo). */
        COMPLETED,
        /** Annullata dal client (es. stream SSE chiuso). */
        CANCELLED,
        /** Scaduto il timeout. */
        EXPIRED,
        /**
         * Cambio di presenza di un Arduino (online/offline, riscaldamento del sensore): solo tra le fasi a
         * riposo {@code IDLE}, {@code WARMUP} e {@code OFFLINE}.
         */
        PRESENCE
    }

    /** {@code true} se è la scadenza di un'operazione nella fase indicata. */
    public boolean isExpiryOf(Phase phase) {
        return reason == Reason.EXPIRED && previous.phase() == phase;
    }
}
