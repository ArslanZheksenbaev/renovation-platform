package kz.stroycheck.service;

/**
 * Interface for sending emails.
 */
public interface EmailService {

    /**
     * Send an email.
     *
     * @param to      recipient email address
     * @param subject email subject
     * @param body    email body content (can be HTML)
     */
    void sendEmail(String to, String subject, String body);
}
