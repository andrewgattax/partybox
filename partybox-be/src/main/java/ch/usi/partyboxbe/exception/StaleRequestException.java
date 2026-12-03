package ch.usi.partyboxbe.exception;

import java.util.UUID;

public class StaleRequestException extends PartyboxException {

    public StaleRequestException(UUID requestId) {
        super(ErrorCode.STALE_REQUEST, "La richiesta " + requestId + " non è più attiva");
    }
}
