package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.AuthProvidersDto;
import kz.stroycheck.dto.AuthResponse;
import kz.stroycheck.dto.GoogleAuthResult;
import kz.stroycheck.dto.GoogleCodeRequest;
import kz.stroycheck.dto.GoogleCompleteRequest;
import kz.stroycheck.dto.GoogleLinkStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.GoogleAuthService;
import kz.stroycheck.util.ClientIp;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Sign-in with Google (TZ-5). Providers, sign-in and the profile step are public; status and
 * link/unlink need an authenticated user.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Authentication and registration")
public class GoogleAuthController {

    private final GoogleAuthService googleAuthService;
    private final SecurityUtils securityUtils;

    @GetMapping("/providers")
    @Operation(summary = "Available sign-in providers")
    public ResponseEntity<ApiResponse<AuthProvidersDto>> providers() {
        return ResponseEntity.ok(ApiResponse.success(googleAuthService.providers()));
    }

    @PostMapping("/google")
    @Operation(summary = "Sign in or start sign-up with Google (authorization code + PKCE)")
    public ResponseEntity<ApiResponse<GoogleAuthResult>> google(
            @Valid @RequestBody GoogleCodeRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(
                ApiResponse.success(googleAuthService.authenticate(request, ClientIp.of(httpRequest))));
    }

    @PostMapping("/google/complete")
    @Operation(summary = "Complete the profile after the first Google sign-in")
    public ResponseEntity<ApiResponse<AuthResponse>> complete(
            @Valid @RequestBody GoogleCompleteRequest request, HttpServletRequest httpRequest) {
        AuthResponse response = googleAuthService.complete(request, ClientIp.of(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response, "Registration successful"));
    }

    @GetMapping("/google/status")
    @Operation(summary = "Google link status of the current account")
    public ResponseEntity<ApiResponse<GoogleLinkStatus>> status() {
        return ResponseEntity.ok(ApiResponse.success(googleAuthService.status(securityUtils.getCurrentUserId())));
    }

    @PostMapping("/google/link")
    @Operation(summary = "Link Google to the current account")
    public ResponseEntity<ApiResponse<GoogleLinkStatus>> link(
            @Valid @RequestBody GoogleCodeRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(ApiResponse.success(
                googleAuthService.link(securityUtils.getCurrentUserId(), request, ClientIp.of(httpRequest))));
    }

    @DeleteMapping("/google/link")
    @Operation(summary = "Unlink Google from the current account")
    public ResponseEntity<ApiResponse<GoogleLinkStatus>> unlink() {
        return ResponseEntity.ok(ApiResponse.success(googleAuthService.unlink(securityUtils.getCurrentUserId())));
    }
}
