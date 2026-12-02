package kz.stroycheck.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.WebhookLog;
import kz.stroycheck.entity.WebhookStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface WebhookLogRepository extends JpaRepository<WebhookLog, UUID> {
    List<WebhookLog> findByStatus(WebhookStatus status);
}
