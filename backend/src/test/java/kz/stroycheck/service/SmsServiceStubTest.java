package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

class SmsServiceStubTest {

    @Test
    void warnIfProduction_ThrowsInProd() {
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(new String[] {"prod"});

        SmsServiceStub stub = new SmsServiceStub(env);

        assertThrows(IllegalStateException.class, stub::warnIfProduction);
    }

    @Test
    void warnIfProduction_LogsInDev() {
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(new String[] {"dev"});

        SmsServiceStub stub = new SmsServiceStub(env);

        assertDoesNotThrow(stub::warnIfProduction);
    }

    @Test
    void sendVerificationCode_Logs() {
        Environment env = mock(Environment.class);
        SmsServiceStub stub = new SmsServiceStub(env);

        assertDoesNotThrow(() -> stub.sendVerificationCode("+77001234567", "123456"));
    }
}
