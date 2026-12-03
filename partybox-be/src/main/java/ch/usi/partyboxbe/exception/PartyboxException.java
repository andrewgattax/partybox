package ch.usi.partyboxbe.exception;

/**
 * Base delle eccezioni di dominio. Il messaggio è il {@code detail} mostrato al client:
 * non deve contenere dati sensibili (es. UID delle card).
 */
public abstract class PartyboxException extends RuntimeException {

    private final ErrorCode errorCode;

    protected PartyboxException(ErrorCode errorCode, String detail) {
        super(detail);
        this.errorCode = errorCode;
    }

    protected PartyboxException(ErrorCode errorCode, String detail, Throwable cause) {
        super(detail, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
