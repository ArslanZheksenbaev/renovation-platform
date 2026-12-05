package kz.stroycheck.exception;

/**
 * Exception thrown when a requested resource is not found.
 */
public class ResourceNotFoundException extends BusinessException {

    public ResourceNotFoundException(ErrorCode errorCode) {
        super(errorCode);
    }

    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public ResourceNotFoundException(String resourceName, Object identifier) {
        super(ErrorCode.GENERAL_NOT_FOUND, String.format("%s with ID '%s' not found", resourceName, identifier));
    }
}
