package kz.stroycheck.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class SecurityUtilsTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private SecurityUtils securityUtils;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void setAuth(UUID userId, String role) {
        var auth = new UsernamePasswordAuthenticationToken(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void getCurrentUserId_ShouldReturnUserId() {
        UUID userId = UUID.randomUUID();
        setAuth(userId, "CUSTOMER");

        assertEquals(userId, securityUtils.getCurrentUserId());
    }

    @Test
    void getCurrentUserId_ShouldThrow_WhenNoAuth() {
        assertThrows(IllegalStateException.class, () -> securityUtils.getCurrentUserId());
    }

    @Test
    void getCurrentUser_ShouldReturnUser() {
        UUID userId = UUID.randomUUID();
        setAuth(userId, "CUSTOMER");

        User user = new User();
        user.setId(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        User result = securityUtils.getCurrentUser();
        assertEquals(userId, result.getId());
    }

    @Test
    void getCurrentUser_ShouldThrow_WhenUserNotFound() {
        UUID userId = UUID.randomUUID();
        setAuth(userId, "CUSTOMER");
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> securityUtils.getCurrentUser());
    }

    @Test
    void getCurrentUserRole_ShouldReturnRole() {
        UUID userId = UUID.randomUUID();
        setAuth(userId, "BRIGADE");

        assertEquals("BRIGADE", securityUtils.getCurrentUserRole());
    }

    @Test
    void getCurrentUserRole_ShouldThrow_WhenNoAuth() {
        assertThrows(IllegalStateException.class, () -> securityUtils.getCurrentUserRole());
    }
}
