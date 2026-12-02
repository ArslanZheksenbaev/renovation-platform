package kz.stroycheck.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for User entity operations.
 */
@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    /** Case-insensitive lookup, used to match a Google account by email. */
    List<User> findAllByEmailIgnoreCase(String email);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    Optional<User> findByEmailAndIsActiveTrue(String email);

    java.util.List<User> findByRole(kz.stroycheck.entity.UserRole role);
}
