package kz.stroycheck.design.provider;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.function.IntPredicate;
import kz.stroycheck.design.entity.DesignFailureCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Shared HTTP helpers of the image providers. Request bodies, keys and prompts are never logged. */
@Slf4j
final class ProviderHttp {

    private ProviderHttp() {}

    static RestClient.Builder builder(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(factory);
    }

    /**
     * Maps an HTTP failure to a generation failure.
     *
     * @param retryableStatus statuses (and connect errors) after which the provider surely did not accept the paid
     *                        work, so the whole call may be repeated; {@code null}: never repeat. A read timeout is
     *                        never retryable: the work may have been accepted and paid.
     */
    static DesignGenerationException toFailure(String provider, RuntimeException e, IntPredicate retryableStatus) {
        if (e instanceof DesignGenerationException d) {
            return d;
        }
        if (e instanceof RestClientResponseException r) {
            int status = r.getStatusCode().value();
            if (status == 402) {
                log.error("{}: payment required (the account has no credits)", provider);
                return new DesignGenerationException(
                        DesignFailureCode.PROVIDER_UNAVAILABLE, provider + ": no credits", false, e);
            }
            boolean retryable = retryableStatus != null && retryableStatus.test(status);
            log.warn("{}: HTTP {} (retryable={})", provider, status, retryable);
            return new DesignGenerationException(
                    DesignFailureCode.PROVIDER_UNAVAILABLE, provider + ": HTTP " + status, retryable, e);
        }
        if (e instanceof RestClientException) {
            boolean retryable = retryableStatus != null && isConnectError(e);
            log.warn(
                    "{}: network error {} (retryable={})",
                    provider,
                    e.getClass().getSimpleName(),
                    retryable);
            return new DesignGenerationException(
                    DesignFailureCode.PROVIDER_UNAVAILABLE, provider + ": network error", retryable, e);
        }
        log.warn("{}: unexpected error {}", provider, e.getClass().getSimpleName());
        return new DesignGenerationException(
                DesignFailureCode.PROVIDER_UNAVAILABLE, provider + ": unexpected error", false, e);
    }

    /** 429, 5xx and network errors: worth trying the same request again (after the work was accepted: same URL). */
    static boolean isTransient(RuntimeException e) {
        if (e instanceof RestClientResponseException r) {
            int status = r.getStatusCode().value();
            return status == 429 || status >= 500;
        }
        return e instanceof RestClientException;
    }

    /** The connection was not established: the request never reached the provider. */
    static boolean isConnectError(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException
                    || t instanceof UnknownHostException
                    || t instanceof NoRouteToHostException) {
                return true;
            }
            if (t instanceof SocketTimeoutException
                    && t.getMessage() != null
                    && t.getMessage().toLowerCase(java.util.Locale.ROOT).contains("connect")) {
                return true;
            }
        }
        return false;
    }

    static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DesignGenerationException(DesignFailureCode.INTERNAL, "Interrupted", false, e);
        }
    }
}
