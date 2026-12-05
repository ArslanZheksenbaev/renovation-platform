package kz.stroycheck.service.google;

import jakarta.annotation.PostConstruct;
import java.util.Arrays;
import java.util.Locale;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.security.TokenHashUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * Stub Google for local development and tests: the code is {@code stub:<email>[:<name>]}.
 * The application refuses to start with it in the {@code prod} profile.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "stroycheck.auth.google.provider", havingValue = "stub")
public class StubGoogleOAuthClient implements GoogleOAuthClient {

    private static final String PREFIX = "stub:";

    private final Environment environment;

    public StubGoogleOAuthClient(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void failIfProduction() {
        boolean isProduction = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> p.equalsIgnoreCase("prod") || p.equalsIgnoreCase("production"));
        if (isProduction) {
            throw new IllegalStateException("Google auth provider is set to 'stub' in PRODUCTION profile! "
                    + "Set GOOGLE_AUTH_PROVIDER=google and configure the Google OAuth client.");
        }
        log.warn(" StubGoogleOAuthClient is active - any 'stub:<email>' code signs in. "
                + "This is acceptable only for development/testing.");
    }

    @Override
    public GoogleIdentity exchange(String code, String codeVerifier, String redirectUri, String expectedNonce) {
        if (code == null || !code.startsWith(PREFIX)) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
        }
        String rest = code.substring(PREFIX.length());
        int sep = rest.indexOf(':');
        String email = (sep < 0 ? rest : rest.substring(0, sep)).trim();
        String name = sep < 0 ? null : rest.substring(sep + 1).trim();
        if (email.isEmpty() || email.indexOf('@') < 1) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
        }
        if (name != null && name.isEmpty()) {
            name = null;
        }
        String subject = TokenHashUtil.sha256Hex(email.toLowerCase(Locale.ROOT));
        return new GoogleIdentity(subject, email, true, name);
    }
}
