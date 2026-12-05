package kz.stroycheck.service;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.dto.InvoiceDto;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.InvoiceStatus;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneStatus;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.InvoiceRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing Kaspi Invoices internally.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnEscrowMode
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final MilestoneRepository milestoneRepository;
    private final OrderService orderService;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    private final OrderAccessChecker orderAccessChecker;

    /**
     * Brigade initiates the invoice request for a confirmed milestone.
     */
    @Transactional
    public InvoiceDto createInvoice(UUID milestoneId, UUID userId) {
        Milestone m = milestoneRepository
                .findById(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.GENERAL_NOT_FOUND, "Milestone not found"));

        orderAccessChecker.checkAccess(m.getOrder(), userId);

        if (m.getStatus() != MilestoneStatus.CONFIRMED) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "An invoice can only be issued for a confirmed milestone");
        }

        if (invoiceRepository.findByMilestoneId(milestoneId).isPresent()) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "Invoice for this milestone already exists");
        }

        InvoiceRequest invoice = InvoiceRequest.builder()
                .milestone(m)
                .order(m.getOrder())
                .amount(m.getAmount())
                .status(InvoiceStatus.CREATING)
                .expiresAt(OffsetDateTime.now().plusHours(48))
                .build();

        invoice = invoiceRepository.save(invoice);

        // Event → AFTER_COMMIT → Kafka
        eventPublisher.publishEvent(new kz.stroycheck.kafka.event.KaspiInvoiceEvent(invoice.getId()));
        log.info("Invoice draft created: id={}", invoice.getId());

        return toDto(invoice);
    }

    /**
     * Get invoice by milestone ID.
     */
    @Transactional(readOnly = true)
    public InvoiceDto getInvoiceByMilestone(UUID milestoneId, UUID userId) {
        InvoiceRequest invoice = invoiceRepository
                .findByMilestoneId(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.GENERAL_NOT_FOUND, "Invoice not found"));

        orderAccessChecker.checkAccess(invoice.getOrder(), userId);

        return toDto(invoice);
    }

    /**
     * Handle incoming Kaspi Webhook for payment confirmation.
     */
    @Transactional
    public void markInvoiceAsPaid(String kaspiInvoiceId) {
        InvoiceRequest invoice = invoiceRepository
                .findByKaspiInvoiceId(kaspiInvoiceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.GENERAL_NOT_FOUND, "Invoice not found in the database"));

        if (invoice.getStatus() == InvoiceStatus.PAID) {
            log.info("Invoice {} is already paid, ignoring webhook", kaspiInvoiceId);
            return;
        }

        if (invoice.getStatus() != InvoiceStatus.PENDING) {
            log.warn(
                    "Invoice {} is in status {}, cannot mark as PAID. Only PENDING invoices are eligible.",
                    kaspiInvoiceId,
                    invoice.getStatus());
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR,
                    "Invoice is not in PENDING status, current: " + invoice.getStatus());
        }

        invoice.setStatus(InvoiceStatus.PAID);
        invoice.setPaidAt(OffsetDateTime.now());
        invoiceRepository.save(invoice);

        orderService.checkAndCompleteOrder(invoice.getOrder().getId());

        log.info("Invoice marked as PAID: {}", kaspiInvoiceId);
    }

    private InvoiceDto toDto(InvoiceRequest inv) {
        return new InvoiceDto(
                inv.getId(),
                inv.getMilestone().getId(),
                inv.getOrder().getId(),
                inv.getKaspiInvoiceId(),
                inv.getAmount(),
                inv.getStatus(),
                inv.getExpiresAt(),
                inv.getPaidAt(),
                inv.getCreatedAt());
    }
}
