package ch.usi.partyboxbe.exception;

public class InvalidDeviceMessageException extends PartyboxException {

    public InvalidDeviceMessageException(String detail) {
        super(ErrorCode.INVALID_DEVICE_MESSAGE, detail);
    }

    public InvalidDeviceMessageException(String detail, Throwable cause) {
        super(ErrorCode.INVALID_DEVICE_MESSAGE, detail, cause);
    }
}
