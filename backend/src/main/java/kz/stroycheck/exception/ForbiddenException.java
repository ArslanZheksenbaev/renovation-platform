package kz.stroycheck.exception;

/**
 * Exception thrown when a user does not have permission for the requested operation.
 */
public class ForbiddenException extends BusinessException {

    public ForbiddenException() {
        super(ErrorCode.GENERAL_FORBIDDEN);
    }

    public ForbiddenException(String message) {
        super(ErrorCode.GENERAL_FORBIDDEN, message);
    }

    public ForbiddenException(ErrorCode errorCode) {
        super(errorCode);
    }
}
