package kz.stroycheck.design.provider;

import kz.stroycheck.design.entity.DesignFailureCode;
import lombok.Getter;

/**
 * A failure of one generation step. Never leaves the worker: it becomes FAILED with {@link #getFailureCode()}.
 */
@Getter
public class DesignGenerationException extends RuntimeException {

    private final DesignFailureCode failureCode;

    /**
     * true only when the provider surely did not accept (and bill) the work: 429, 503 or a connect error before
     * the task exists. The worker may then repeat the whole call. Read timeouts and every error after the task was
     * accepted are not retryable: the work may already be paid.
     */
    private final boolean retryable;

    public DesignGenerationException(DesignFailureCode failureCode, String message, boolean retryable) {
        super(message);
        this.failureCode = failureCode;
        this.retryable = retryable;
    }

    public DesignGenerationException(
            DesignFailureCode failureCode, String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.failureCode = failureCode;
        this.retryable = retryable;
    }

    public static DesignGenerationException of(DesignFailureCode code, String message) {
        return new DesignGenerationException(code, message, false);
    }
}
