package kz.stroycheck.repository;

import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.IdentityProvider;
import kz.stroycheck.entity.UserIdentity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for external sign-in identities (TZ-5).
 */
@Repository
public interface UserIdentityRepository extends JpaRepository<UserIdentity, UUID> {

    @EntityGraph(attributePaths = "user")
    Optional<UserIdentity> findByProviderAndSubject(IdentityProvider provider, String subject);

    Optional<UserIdentity> findByUserIdAndProvider(UUID userId, IdentityProvider provider);

    boolean existsByUserIdAndProvider(UUID userId, IdentityProvider provider);
}
