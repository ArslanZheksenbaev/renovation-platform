package kz.stroycheck.dto;

/**
 * Sign-in providers the PWA may show ({@code GET /auth/providers}).
 */
public record AuthProvidersDto(Google google) {

    /** @param mode {@code google} or {@code stub} */
    public record Google(boolean enabled, String clientId, String mode) {}
}
