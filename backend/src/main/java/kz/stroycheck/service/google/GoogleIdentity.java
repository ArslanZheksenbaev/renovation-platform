package kz.stroycheck.service.google;

/**
 * Verified Google account data from the ID token.
 *
 * @param subject       stable Google account id ({@code sub})
 * @param email         email as Google returned it (not normalised)
 * @param emailVerified {@code email_verified} claim
 * @param name          display name, may be null
 */
public record GoogleIdentity(String subject, String email, boolean emailVerified, String name) {}
