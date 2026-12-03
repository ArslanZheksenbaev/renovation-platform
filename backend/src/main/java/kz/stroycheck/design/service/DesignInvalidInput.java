package kz.stroycheck.design.service;

import java.util.LinkedHashMap;
import java.util.Map;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;

/**
 * DESIGN_003 with machine-readable details for the client: {@code field} is photo, dimensions or prompt; for the
 * photo {@code reason} is type, size, resolution or unreadable. The message is for logs, the UI does not show it.
 */
public final class DesignInvalidInput {

    private DesignInvalidInput() {}

    public static BusinessException photo(String reason, String message) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("field", "photo");
        details.put("reason", reason);
        return new BusinessException(ErrorCode.DESIGN_INVALID_INPUT, message, details);
    }

    public static BusinessException dimensions(String message) {
        return new BusinessException(ErrorCode.DESIGN_INVALID_INPUT, message, Map.of("field", "dimensions"));
    }

    public static BusinessException prompt(String message) {
        return new BusinessException(ErrorCode.DESIGN_INVALID_INPUT, message, Map.of("field", "prompt"));
    }
}
