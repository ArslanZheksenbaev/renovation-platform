package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Optional;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class UserRepositoryIT extends BaseIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    void saveAndFindByEmail() {
        User user = User.builder()
                .email("test.integration@example.com")
                .passwordHash("hash")
                .phone("+77001112233")
                .fullName("Integration Test")
                .role(UserRole.CUSTOMER)
                .isEmailVerified(true)
                .build();

        userRepository.save(user);

        Optional<User> found = userRepository.findByEmail("test.integration@example.com");

        assertTrue(found.isPresent());
        assertEquals("Integration Test", found.get().getFullName());
    }

    @Test
    void existsByEmail_ReturnsTrueWhenExists() {
        User user = User.builder()
                .email("exists@example.com")
                .passwordHash("hash")
                .phone("+77001112244")
                .fullName("Test")
                .role(UserRole.BRIGADE)
                .build();
        userRepository.save(user);

        assertTrue(userRepository.existsByEmail("exists@example.com"));
        assertFalse(userRepository.existsByEmail("missing@example.com"));
    }
}
