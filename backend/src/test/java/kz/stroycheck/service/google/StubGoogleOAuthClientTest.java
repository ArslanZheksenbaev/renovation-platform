package kz.stroycheck.service.google;

import static org.junit.jupiter.api.Assertions.*;

import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.security.TokenHashUtil;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class StubGoogleOAuthClientTest {

    private final StubGoogleOAuthClient client = new StubGoogleOAuthClient(new MockEnvironment());

    @Test
    void exchange_EmailAndName() {
        GoogleIdentity identity = client.exchange("stub:Ivan@Gmail.com:Ivan Petrov", "v", "r", "n");

        assertEquals(TokenHashUtil.sha256Hex("ivan@gmail.com"), identity.subject());
        assertEquals("Ivan@Gmail.com", identity.email());
        assertEquals("Ivan Petrov", identity.name());
        assertTrue(identity.emailVerified());
    }

    @Test
    void exchange_WithoutName() {
        GoogleIdentity identity = client.exchange("stub:a@b.kz", "v", "r", "n");

        assertNull(identity.name());
    }

    @Test
    void exchange_SameSubjectRegardlessOfCase() {
        assertEquals(
                client.exchange("stub:A@B.kz", "v", "r", "n").subject(),
                client.exchange("stub:a@b.kz", "v", "r", "n").subject());
    }

    @Test
    void exchange_BadFormat() {
        for (String code : new String[] {"code123", "stub:", "stub:noat", null}) {
            BusinessException e = assertThrows(BusinessException.class, () -> client.exchange(code, "v", "r", "n"));
            assertEquals(ErrorCode.AUTH_GOOGLE_FAILED, e.getErrorCode());
        }
    }

    @Test
    void startup_FailsInProdProfile() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        assertThrows(IllegalStateException.class, () -> new StubGoogleOAuthClient(env).failIfProduction());
    }
}
