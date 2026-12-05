package kz.stroycheck.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.InvoiceStatus;
import kz.stroycheck.repository.InvoiceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class InvoiceExpirationSchedulerTest {

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private InvoiceExpirationScheduler autoConfirmScheduler;

    @Test
    void processExpiredInvoices_ShouldNotRun_WhenLockNotAcquired() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        autoConfirmScheduler.processExpiredInvoices();

        verify(invoiceRepository, never()).findByStatusAndExpiresAtBefore(any(), any(), any());
    }

    @Test
    void processExpiredInvoices_ShouldExpireInvoices() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);

        InvoiceRequest invoice = new InvoiceRequest();
        invoice.setId(UUID.randomUUID());
        invoice.setKaspiInvoiceId("KASPI123");

        when(invoiceRepository.findByStatusAndExpiresAtBefore(
                        eq(InvoiceStatus.PENDING), any(OffsetDateTime.class), any(PageRequest.class)))
                .thenReturn(List.of(invoice))
                .thenReturn(List.of()); // Second call returns empty

        autoConfirmScheduler.processExpiredInvoices();

        verify(invoiceRepository).save(argThat(inv -> inv.getStatus() == InvoiceStatus.EXPIRED));
        verify(stringRedisTemplate).delete(anyString());
    }

    @Test
    void processExpiredInvoices_ShouldHandleException() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);

        InvoiceRequest invoice = new InvoiceRequest();
        invoice.setId(UUID.randomUUID());
        invoice.setKaspiInvoiceId("KASPI123");

        when(invoiceRepository.findByStatusAndExpiresAtBefore(
                        eq(InvoiceStatus.PENDING), any(OffsetDateTime.class), any(PageRequest.class)))
                .thenReturn(List.of(invoice))
                .thenReturn(List.of());

        when(invoiceRepository.save(any())).thenThrow(new RuntimeException("Test Error"));

        autoConfirmScheduler.processExpiredInvoices();

        verify(invoiceRepository).save(any());
        verify(stringRedisTemplate).delete(anyString());
    }
}
