package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.AuthResponse;
import kz.stroycheck.dto.LoginRequest;
import kz.stroycheck.dto.RefreshTokenRequest;
import kz.stroycheck.dto.RegisterRequest;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.AuthService;
import kz.stroycheck.service.EmailVerificationService;
import kz.stroycheck.util.ClientIp;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for authentication endpoints.
 * <p>
 * Register, login, and refresh endpoints are public.
 * Logout and /me require authentication.
 * </p>
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Authentication and registration")
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerificationService;
    private final SecurityUtils securityUtils;

    @PostMapping("/register")
    @Operation(summary = "Register new user")
    public ResponseEntity<ApiResponse<AuthResponse>> register(
            @Valid @RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        AuthResponse response = authService.register(request, ClientIp.of(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response, "Registration successful"));
    }

    @PostMapping("/login")
    @Operation(summary = "Login by email and password")
    public ResponseEntity<ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        AuthResponse response = authService.login(request, ClientIp.of(httpRequest));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Update access token via refresh token")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        AuthResponse response = authService.refresh(request);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout - revoke all refresh tokens")
    public ResponseEntity<ApiResponse<Void>> logout() {
        authService.logout(securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(null, "Logged out successfully"));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current user profile")
    public ResponseEntity<ApiResponse<AuthResponse.UserProfile>> me() {
        AuthResponse.UserProfile profile = authService.getMe(securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(profile));
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Verify email address using token or code")
    public ResponseEntity<ApiResponse<Void>> verifyEmail(@RequestBody kz.stroycheck.dto.VerifyEmailRequest request) {
        emailVerificationService.verifyEmail(request.token());
        return ResponseEntity.ok(ApiResponse.success(null, "Email verified successfully"));
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "Resend verification email")
    public ResponseEntity<ApiResponse<Void>> resendVerification() {
        emailVerificationService.resendVerificationEmail(securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(null, "Verification email sent"));
    }
}
