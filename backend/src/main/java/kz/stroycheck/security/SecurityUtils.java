package kz.stroycheck.security;

import java.util.UUID;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Utility class for accessing the current authenticated user.
 */
@Component
@RequiredArgsConstructor
public class SecurityUtils {

    private final UserRepository userRepository;

    /**
     * Get the current authenticated user's ID from SecurityContext.
     *
     * @return UUID of the current user
     * @throws IllegalStateException if no user is authenticated
     */
    public UUID getCurrentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getPrincipal() == null) {
            throw new IllegalStateException("No authenticated user in SecurityContext");
        }
        return (UUID) authentication.getPrincipal();
    }

    /**
     * Load the full User entity for the current authenticated user.
     *
     * @return User entity
     * @throws ResourceNotFoundException if user not found in database
     */
    public User getCurrentUser() {
        UUID userId = getCurrentUserId();
        return userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));
    }

    /**
     * Get the current user's role from SecurityContext.
     */
    public String getCurrentUserRole() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            throw new IllegalStateException("No authenticated user in SecurityContext");
        }
        return authentication.getAuthorities().stream()
                .findFirst()
                .map(a -> a.getAuthority().replace("ROLE_", ""))
                .orElseThrow(() -> new IllegalStateException("No role found"));
    }
}
