package ch.usi.partyboxbe.exception;

public class CardNotRegisteredException extends PartyboxException {

    public CardNotRegisteredException() {
        super(ErrorCode.CARD_NOT_REGISTERED, "La card scansionata non è associata a nessun utente");
    }
}
