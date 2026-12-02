package kz.stroycheck.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.util.Optional;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@ExtendWith(MockitoExtension.class)
class UserDetailsServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserDetailsServiceImpl service;

    @Test
    void loadUser_WithPassword_ReturnsDetails() {
        User user = User.builder()
                .email("a@b.kz")
                .passwordHash("hash")
                .role(UserRole.CUSTOMER)
                .build();
        when(userRepository.findByEmailAndIsActiveTrue("a@b.kz")).thenReturn(Optional.of(user));

        UserDetails details = service.loadUserByUsername("a@b.kz");

        assertEquals("hash", details.getPassword());
        assertEquals("a@b.kz", details.getUsername());
    }

    @Test
    void loadUser_WithoutPassword_IsReportedAsUnknown() {
        User user = User.builder()
                .email("g@b.kz")
                .passwordHash(null)
                .role(UserRole.CUSTOMER)
                .build();
        when(userRepository.findByEmailAndIsActiveTrue("g@b.kz")).thenReturn(Optional.of(user));

        assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername("g@b.kz"));
    }
}
