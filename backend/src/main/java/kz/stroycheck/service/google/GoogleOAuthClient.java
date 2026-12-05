package kz.stroycheck.service.google;

/**
 * Exchanges an OAuth authorization code for a verified Google identity.
 */
public interface GoogleOAuthClient {

    /**
     * @param code          authorization code from the redirect
     * @param codeVerifier  PKCE verifier
     * @param redirectUri   redirect URI used in the authorization request
     * @param expectedNonce nonce the PWA put into the authorization request
     * @throws kz.stroycheck.exception.BusinessException AUTH_GOOGLE_FAILED on any failure
     */
    GoogleIdentity exchange(String code, String codeVerifier, String redirectUri, String expectedNonce);
}
