package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

class EmailServiceStubTest {

    private final EmailServiceStub emailServiceStub = new EmailServiceStub();

    @Test
    void sendEmail_LogsAndDoesNotThrow() {
        assertDoesNotThrow(() -> emailServiceStub.sendEmail("to@test.com", "Subject", "Body"));
    }
}
