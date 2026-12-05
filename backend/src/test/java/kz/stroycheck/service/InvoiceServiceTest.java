package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.InvoiceDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.InvoiceRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class InvoiceServiceTest {

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private OrderService orderService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @InjectMocks
    private InvoiceService invoiceService;

    private Milestone testMilestone;
    private Order testOrder;
    private InvoiceRequest testInvoice;
    private final UUID milestoneId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        testOrder = Order.builder().build();
        testOrder.setId(orderId);

        testMilestone = Milestone.builder()
                .order(testOrder)
                .amount(1500L)
                .status(MilestoneStatus.CONFIRMED)
                .build();
        testMilestone.setId(milestoneId);

        testInvoice = InvoiceRequest.builder()
                .order(testOrder)
                .milestone(testMilestone)
                .status(InvoiceStatus.PENDING)
                .kaspiInvoiceId("KASPI-123")
                .build();
        testInvoice.setId(UUID.randomUUID());
    }

    @Test
    void createInvoice_Success() {
        when(milestoneRepository.findById(milestoneId)).thenReturn(Optional.of(testMilestone));
        doNothing().when(orderAccessChecker).checkAccess(testOrder, userId);
        when(invoiceRepository.findByMilestoneId(milestoneId)).thenReturn(Optional.empty());
        when(invoiceRepository.save(any(InvoiceRequest.class))).thenAnswer(i -> {
            InvoiceRequest inv = i.getArgument(0);
            inv.setId(UUID.randomUUID());
            return inv;
        });

        InvoiceDto dto = invoiceService.createInvoice(milestoneId, userId);

        assertNotNull(dto);
        assertEquals(InvoiceStatus.CREATING, dto.status());
        assertEquals(1500L, dto.amount());
        verify(eventPublisher).publishEvent(any(kz.stroycheck.kafka.event.KaspiInvoiceEvent.class));
    }

    @Test
    void createInvoice_FailsIfNotConfirmed() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        when(milestoneRepository.findById(milestoneId)).thenReturn(Optional.of(testMilestone));
        doNothing().when(orderAccessChecker).checkAccess(testOrder, userId);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> invoiceService.createInvoice(milestoneId, userId));
        assertEquals(ErrorCode.GENERAL_VALIDATION_ERROR, ex.getErrorCode());
    }

    @Test
    void markInvoiceAsPaid_Success() {
        when(invoiceRepository.findByKaspiInvoiceId("KASPI-123")).thenReturn(Optional.of(testInvoice));

        invoiceService.markInvoiceAsPaid("KASPI-123");

        assertEquals(InvoiceStatus.PAID, testInvoice.getStatus());
        assertNotNull(testInvoice.getPaidAt());
        verify(invoiceRepository).save(testInvoice);
        verify(orderService).checkAndCompleteOrder(orderId);
    }

    @Test
    void markInvoiceAsPaid_IgnoresIfAlreadyPaid() {
        testInvoice.setStatus(InvoiceStatus.PAID);
        when(invoiceRepository.findByKaspiInvoiceId("KASPI-123")).thenReturn(Optional.of(testInvoice));

        invoiceService.markInvoiceAsPaid("KASPI-123");

        verify(invoiceRepository, never()).save(any());
        verify(orderService, never()).checkAndCompleteOrder(any());
    }

    @Test
    void markInvoiceAsPaid_FailsIfNotPending() {
        testInvoice.setStatus(InvoiceStatus.CREATING);
        when(invoiceRepository.findByKaspiInvoiceId("KASPI-123")).thenReturn(Optional.of(testInvoice));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> invoiceService.markInvoiceAsPaid("KASPI-123"));
        assertEquals(ErrorCode.GENERAL_VALIDATION_ERROR, ex.getErrorCode());
    }
}
