package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kz.stroycheck.config.JwtConfig;
import kz.stroycheck.dto.AuthResponse;
import kz.stroycheck.dto.LoginRequest;
import kz.stroycheck.dto.RefreshTokenRequest;
import kz.stroycheck.dto.RegisterRequest;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.UserIdentityRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.security.AuthTokenIssuer;
import kz.stroycheck.security.JwtService;
import kz.stroycheck.security.TokenHashUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private SetOperations<String, String> setOperations;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtService jwtService;

    @Mock
    private JwtConfig jwtConfig;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private UserIdentityRepository userIdentityRepository;

    private AuthService authService;

    private User testUser;
    private final UUID testUserId = UUID.randomUUID();
    private final String clientIp = "127.0.0.1";

    @BeforeEach
    void setUp() {
        AuthTokenIssuer tokenIssuer =
                new AuthTokenIssuer(redisTemplate, jwtService, jwtConfig, brigadeRepository, userIdentityRepository);
        authService = new AuthService(
                userRepository,
                redisTemplate,
                brigadeRepository,
                authenticationManager,
                passwordEncoder,
                emailVerificationService,
                tokenIssuer,
                new AuthRateLimiter(redisTemplate));
        testUser = User.builder()
                .email("test@example.com")
                .phone("+77001234567")
                .passwordHash("hashedPass")
                .role(UserRole.CUSTOMER)
                .fullName("Test User")
                .city("Almaty")
                .isActive(true)
                .build();
        testUser.setId(testUserId);
    }

    @Test
    void register_SuccessCustomer() {
        // Arrange
        RegisterRequest request = new RegisterRequest(
                "test@example.com", "+77001234567", "Password123!", UserRole.CUSTOMER, "Test User", "Almaty");

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(userRepository.existsByEmail(request.email())).thenReturn(false);
        when(userRepository.existsByPhone(request.phone())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("hashedPass");
        when(userRepository.save(any(User.class))).thenReturn(testUser);

        when(jwtService.generateAccessToken(any(), any(), any())).thenReturn("access_token");
        when(jwtService.generateRefreshTokenValue()).thenReturn("raw_refresh_token");
        when(jwtConfig.getRefreshTokenExpiry()).thenReturn(86400L);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);

        // Act
        AuthResponse response = authService.register(request, clientIp);

        // Assert
        assertNotNull(response);
        assertEquals("access_token", response.accessToken());
        assertEquals("raw_refresh_token", response.refreshToken());
        assertEquals("test@example.com", response.user().email());
        verify(userRepository).save(any(User.class));
        verify(emailVerificationService).sendVerificationEmail(any(User.class));
        verify(brigadeRepository, never()).save(any(BrigadeProfile.class));
    }

    @Test
    void register_InTransaction_SendsEmailOnlyAfterCommitAndSurvivesMailFailure() {
        RegisterRequest request = new RegisterRequest(
                "test@example.com", "+77001234567", "Password123!", UserRole.CUSTOMER, "Test User", "Almaty");
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(userRepository.existsByEmail(request.email())).thenReturn(false);
        when(userRepository.existsByPhone(request.phone())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("hashedPass");
        when(userRepository.save(any(User.class))).thenReturn(testUser);
        when(jwtService.generateAccessToken(any(), any(), any())).thenReturn("access_token");
        when(jwtService.generateRefreshTokenValue()).thenReturn("raw_refresh_token");
        when(jwtConfig.getRefreshTokenExpiry()).thenReturn(86400L);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        doThrow(new RuntimeException("SMTP down"))
                .when(emailVerificationService)
                .sendVerificationEmail(any(User.class));

        TransactionSynchronizationManager.initSynchronization();
        try {
            AuthResponse response = authService.register(request, clientIp);

            assertNotNull(response);
            verify(emailVerificationService, never()).sendVerificationEmail(any(User.class));

            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                assertDoesNotThrow(sync::afterCommit);
            }
            verify(emailVerificationService).sendVerificationEmail(testUser);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void register_SuccessBrigade() {
        // Arrange
        RegisterRequest request = new RegisterRequest(
                "test@example.com", "+77001234567", "Password123!", UserRole.BRIGADE, "Test User", "Almaty");
        testUser.setRole(UserRole.BRIGADE);

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(userRepository.existsByEmail(request.email())).thenReturn(false);
        when(userRepository.existsByPhone(request.phone())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("hashedPass");
        when(userRepository.save(any(User.class))).thenReturn(testUser);

        when(jwtService.generateAccessToken(any(), any(), any())).thenReturn("access_token");
        when(jwtService.generateRefreshTokenValue()).thenReturn("raw_refresh_token");
        when(jwtConfig.getRefreshTokenExpiry()).thenReturn(86400L);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        BrigadeProfile profile = BrigadeProfile.builder().isVerified(false).build();
        when(brigadeRepository.findByUserId(testUserId)).thenReturn(Optional.of(profile));

        // Act
        AuthResponse response = authService.register(request, clientIp);

        // Assert
        assertNotNull(response);
        assertEquals("access_token", response.accessToken());
        verify(brigadeRepository).save(any(BrigadeProfile.class));
    }

    @Test
    void register_EmailAlreadyExists() {
        // Arrange
        RegisterRequest request = new RegisterRequest(
                "test@example.com", "+77001234567", "pass", UserRole.CUSTOMER, "Test User", "Almaty");
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(userRepository.existsByEmail(request.email())).thenReturn(true);

        // Act & Assert
        BusinessException exception =
                assertThrows(BusinessException.class, () -> authService.register(request, clientIp));
        assertEquals(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS, exception.getErrorCode());
    }

    @Test
    void login_Success() {
        // Arrange
        LoginRequest request = new LoginRequest("test@example.com", "Password123!");

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null); // Rate limit check

        when(userRepository.findByEmailAndIsActiveTrue(request.email())).thenReturn(Optional.of(testUser));
        when(jwtService.generateAccessToken(any(), any(), any())).thenReturn("access_token");
        when(jwtService.generateRefreshTokenValue()).thenReturn("raw_refresh_token");
        when(jwtConfig.getRefreshTokenExpiry()).thenReturn(86400L);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);

        // Act
        AuthResponse response = authService.login(request, clientIp);

        // Assert
        assertNotNull(response);
        assertEquals("access_token", response.accessToken());
        verify(authenticationManager).authenticate(any(UsernamePasswordAuthenticationToken.class));
        verify(redisTemplate).delete(anyString()); // Rate limit key deleted
    }

    @Test
    void login_BadCredentials() {
        // Arrange
        LoginRequest request = new LoginRequest("test@example.com", "WrongPass!");

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null); // Rate limit check
        when(valueOperations.increment(anyString())).thenReturn(1L); // On fail

        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("Bad credentials"));

        // Act & Assert
        BusinessException exception = assertThrows(BusinessException.class, () -> authService.login(request, clientIp));
        assertEquals(ErrorCode.AUTH_INVALID_CREDENTIALS, exception.getErrorCode());
    }

    @Test
    void refresh_Success() {
        // Arrange
        String rawToken = "raw_token";
        RefreshTokenRequest request = new RefreshTokenRequest(rawToken);
        String hashedToken = TokenHashUtil.sha256Hex(rawToken);

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("refresh_token:" + hashedToken)).thenReturn(testUserId.toString());
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(userRepository.findById(testUserId)).thenReturn(Optional.of(testUser));

        when(jwtService.generateAccessToken(any(), any(), any())).thenReturn("new_access_token");
        when(jwtService.generateRefreshTokenValue()).thenReturn("new_raw_refresh_token");
        when(jwtConfig.getRefreshTokenExpiry()).thenReturn(86400L);

        // Act
        AuthResponse response = authService.refresh(request);

        // Assert
        assertNotNull(response);
        assertEquals("new_access_token", response.accessToken());
        assertEquals("new_raw_refresh_token", response.refreshToken());
        verify(redisTemplate).delete("refresh_token:" + hashedToken);
        verify(setOperations).remove(eq("user_refresh_tokens:" + testUserId), eq(hashedToken));
    }

    @Test
    void refresh_RevokedToken() {
        // Arrange
        String rawToken = "raw_token";
        RefreshTokenRequest request = new RefreshTokenRequest(rawToken);
        String hashedToken = TokenHashUtil.sha256Hex(rawToken);

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("refresh_token:" + hashedToken)).thenReturn(null);

        // Act & Assert
        BusinessException exception = assertThrows(BusinessException.class, () -> authService.refresh(request));
        assertEquals(ErrorCode.AUTH_REFRESH_TOKEN_REVOKED, exception.getErrorCode());
    }

    @Test
    void logout_Success() {
        // Arrange
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("user_refresh_tokens:" + testUserId)).thenReturn(Set.of("hash1", "hash2"));

        // Act
        authService.logout(testUserId);

        // Assert
        verify(redisTemplate).delete("refresh_token:hash1");
        verify(redisTemplate).delete("refresh_token:hash2");
        verify(redisTemplate).delete("user_refresh_tokens:" + testUserId);
    }

    @Test
    void getMe_Success() {
        // Arrange
        when(userRepository.findById(testUserId)).thenReturn(Optional.of(testUser));

        // Act
        AuthResponse.UserProfile profile = authService.getMe(testUserId);

        // Assert
        assertNotNull(profile);
        assertEquals(testUserId, profile.id());
        assertEquals("test@example.com", profile.email());
    }
}
