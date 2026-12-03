package ch.usi.partyboxbe.exception;

public class SystemBusyException extends PartyboxException {

    public SystemBusyException(String detail) {
        super(ErrorCode.SYSTEM_BUSY, detail);
    }
}
