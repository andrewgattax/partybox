package ch.usi.partyboxbe.exception;

public class CardAlreadyRegisteredException extends PartyboxException {

    private static final String DETAIL = "La card è già associata a un altro utente";

    public CardAlreadyRegisteredException() {
        super(ErrorCode.CARD_ALREADY_REGISTERED, DETAIL);
    }

    /** Per la corsa tra due signup concorrenti, rilevata dal vincolo di unicità sul DB. */
    public CardAlreadyRegisteredException(Throwable cause) {
        super(ErrorCode.CARD_ALREADY_REGISTERED, DETAIL, cause);
    }
}
