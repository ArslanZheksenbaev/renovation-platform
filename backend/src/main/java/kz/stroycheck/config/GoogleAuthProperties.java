package kz.stroycheck.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Sign-in with Google ({@code stroycheck.auth.google.*}, TZ-5).
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "stroycheck.auth.google")
public class GoogleAuthProperties {

    /** Switches the whole feature off: all {@code /auth/google*} endpoints answer 404. */
    private boolean enabled = false;

    /** {@code google} - real Google, {@code stub} - local development and tests (forbidden in prod). */
    private String provider = "google";

    private String clientId = "";

    private String clientSecret = "";

    /** Allowed redirect URIs of the PWA callback page; the request must match one of them exactly. */
    private List<String> redirectUris = new ArrayList<>();

    /** How long the PWA has to finish the profile after the first Google sign-in. */
    private Duration signupTicketTtl = Duration.ofMinutes(15);

    public boolean isStub() {
        return "stub".equalsIgnoreCase(provider);
    }
}
