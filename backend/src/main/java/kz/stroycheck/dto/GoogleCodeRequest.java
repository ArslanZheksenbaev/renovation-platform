package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Authorization code of Google with the PKCE verifier (sign-in and linking).
 */
public record GoogleCodeRequest(
        @NotBlank(message = "Code is required") String code,
        @NotBlank(message = "Code verifier is required") String codeVerifier,
        @NotBlank(message = "Redirect URI is required") String redirectUri,
        @NotBlank(message = "Nonce is required") String nonce) {}
