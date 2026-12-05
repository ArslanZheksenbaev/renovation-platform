package kz.stroycheck.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.BrigadeProfile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

/**
 * Repository for BrigadeProfile entity operations.
 */
@Repository
public interface BrigadeRepository extends JpaRepository<BrigadeProfile, UUID> {

    @Query("SELECT bp FROM BrigadeProfile bp JOIN FETCH bp.user u WHERE u.id = :userId")
    Optional<BrigadeProfile> findByUserId(UUID userId);

    boolean existsByUserId(UUID userId);

    @Query("SELECT bp FROM BrigadeProfile bp JOIN FETCH bp.user u WHERE u.id IN :userIds")
    List<BrigadeProfile> findByUserIdIn(java.util.Collection<UUID> userIds);

    /** A page of verified brigades of the city (case-insensitive), for the "new order" broadcast (TZ-4). */
    @Query(
            """
                SELECT bp FROM BrigadeProfile bp
                JOIN FETCH bp.user u
                WHERE bp.isVerified = true
                AND u.isActive = true
                AND lower(u.city) = lower(:city)
                ORDER BY bp.id
            """)
    List<BrigadeProfile> findVerifiedByCityIgnoreCase(String city, Pageable pageable);

    @Query("SELECT bp FROM BrigadeProfile bp JOIN FETCH bp.user u WHERE bp.isVerified = true")
    Page<BrigadeProfile> findAllVerified(Pageable pageable);

    @Query("SELECT bp FROM BrigadeProfile bp JOIN FETCH bp.user u WHERE bp.isVerified = false")
    Page<BrigadeProfile> findAllPendingVerification(Pageable pageable);

    @Query(
            """
                SELECT bp FROM BrigadeProfile bp
                JOIN FETCH bp.user u
                WHERE bp.isVerified = true
                AND (:city IS NULL OR u.city = :city)
            """)
    Page<BrigadeProfile> findVerifiedByCity(String city, Pageable pageable);
}
