package kz.stroycheck.repository;

import java.util.UUID;
import kz.stroycheck.entity.Notification;
import kz.stroycheck.entity.NotificationState;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, UUID> {
    Page<Notification> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    long countByUserIdAndIsReadFalse(UUID userId);

    @Modifying
    @Transactional
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.user.id = :userId AND n.isRead = false")
    int markAllReadByUserId(@Param("userId") UUID userId);

    boolean existsByUserIdAndTypeAndLinkAndIsReadFalse(UUID userId, NotificationState type, String link);

    @Modifying
    @Transactional
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.user.id = :userId AND n.type = :type "
            + "AND n.link = :link AND n.isRead = false")
    int markReadByUserIdAndTypeAndLink(
            @Param("userId") UUID userId, @Param("type") NotificationState type, @Param("link") String link);
}
