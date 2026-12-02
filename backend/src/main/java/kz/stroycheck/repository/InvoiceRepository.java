package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.InvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface InvoiceRepository extends JpaRepository<InvoiceRequest, UUID> {

    Optional<InvoiceRequest> findByKaspiInvoiceId(String kaspiInvoiceId);

    Optional<InvoiceRequest> findByMilestoneId(UUID milestoneId);

    List<InvoiceRequest> findByStatusAndExpiresAtBefore(InvoiceStatus status, OffsetDateTime expiresAt);

    List<InvoiceRequest> findByStatusAndExpiresAtBefore(
            InvoiceStatus status, OffsetDateTime expiresAt, org.springframework.data.domain.Pageable pageable);
}
