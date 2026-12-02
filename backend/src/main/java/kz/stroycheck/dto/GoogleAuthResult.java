package kz.stroycheck.dto;

/**
 * Result of {@code POST /auth/google}: either the user is signed in, or the profile must be completed first.
 * Fields that do not belong to the status are null. {@code profileReviewRequired} is true when Google was
 * auto-linked to an account whose email had never been confirmed: its phone, name and city could be entered by
 * someone else, so the user should check the profile.
 */
public record GoogleAuthResult(
        Status status,
        String accessToken,
        String refreshToken,
        AuthResponse.UserProfile user,
        String signupTicket,
        Prefill prefill,
        boolean profileReviewRequired) {

    public enum Status {
        AUTHENTICATED,
        PROFILE_REQUIRED
    }

    public record Prefill(String email, String fullName) {}

    public static GoogleAuthResult authenticated(AuthResponse auth) {
        return authenticated(auth, false);
    }

    public static GoogleAuthResult authenticated(AuthResponse auth, boolean profileReviewRequired) {
        return new GoogleAuthResult(
                Status.AUTHENTICATED,
                auth.accessToken(),
                auth.refreshToken(),
                auth.user(),
                null,
                null,
                profileReviewRequired);
    }

    public static GoogleAuthResult profileRequired(String signupTicket, Prefill prefill) {
        return new GoogleAuthResult(Status.PROFILE_REQUIRED, null, null, null, signupTicket, prefill, false);
    }
}
