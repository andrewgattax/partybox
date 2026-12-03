package ch.usi.partyboxbe.exception;

public class UserNotFoundException extends PartyboxException {

    public UserNotFoundException(long userId) {
        super(ErrorCode.USER_NOT_FOUND, "Nessun utente con id " + userId);
    }
}
