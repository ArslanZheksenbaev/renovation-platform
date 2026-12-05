package kz.stroycheck.kafka;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

import java.net.SocketTimeoutException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.InvoiceStatus;
import kz.stroycheck.repository.InvoiceRepository;
import kz.stroycheck.service.KaspiInvoiceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class KaspiInvoiceConsumerTest {

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private KaspiInvoiceService kaspiInvoiceService;

    @Mock
    private TransactionTemplate transactionTemplate;

    @InjectMocks
    private KaspiInvoiceConsumer kaspiInvoiceConsumer;

    @BeforeEach
    void setUp() {
        // Mock execute() to run the lambda synchronously and return its result
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });

        // Mock executeWithoutResult() to run the lambda synchronously
        lenient()
                .doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(mock(TransactionStatus.class));
                    return null;
                })
                .when(transactionTemplate)
                .executeWithoutResult(any());
    }

    @Test
    void consume_ShouldSkip_WhenInvoiceNotFound() {
        UUID id = UUID.randomUUID();
        when(invoiceRepository.findById(id)).thenReturn(Optional.empty());

        kaspiInvoiceConsumer.consume(id.toString());

        verify(kaspiInvoiceService, never()).createKaspiInvoice(any());
    }

    @Test
    void consume_ShouldSkip_WhenInvoiceNotInCreatingState() {
        UUID id = UUID.randomUUID();
        InvoiceRequest inv = new InvoiceRequest();
        inv.setId(id);
        inv.setStatus(InvoiceStatus.PENDING);
        when(invoiceRepository.findById(id)).thenReturn(Optional.of(inv));

        kaspiInvoiceConsumer.consume(id.toString());

        verify(kaspiInvoiceService, never()).createKaspiInvoice(any());
    }

    @Test
    void consume_ShouldProcessSuccessfully() {
        UUID id = UUID.randomUUID();
        InvoiceRequest inv = new InvoiceRequest();
        inv.setId(id);
        inv.setStatus(InvoiceStatus.CREATING);
        when(invoiceRepository.findById(id)).thenReturn(Optional.of(inv));
        when(kaspiInvoiceService.createKaspiInvoice(inv)).thenReturn("KASPI_ID_123");

        kaspiInvoiceConsumer.consume(id.toString());

        verify(kaspiInvoiceService).createKaspiInvoice(inv);
        verify(invoiceRepository, times(2)).findById(id); // Once to check, once to update
        verify(invoiceRepository)
                .save(argThat(
                        i -> i.getKaspiInvoiceId().equals("KASPI_ID_123") && i.getStatus() == InvoiceStatus.PENDING));
    }

    @Test
    void consume_ShouldRethrow_OnTransientError() {
        UUID id = UUID.randomUUID();
        InvoiceRequest inv = new InvoiceRequest();
        inv.setId(id);
        inv.setStatus(InvoiceStatus.CREATING);
        when(invoiceRepository.findById(id)).thenReturn(Optional.of(inv));
        when(kaspiInvoiceService.createKaspiInvoice(inv)).thenAnswer(invocation -> {
            throw new SocketTimeoutException("timeout");
        });

        try {
            kaspiInvoiceConsumer.consume(id.toString());
        } catch (RuntimeException ignored) {
        }

        verify(invoiceRepository, times(1)).findById(id); // Only the check, update never happens
        verify(invoiceRepository, never()).save(any());
    }

    @Test
    void consume_ShouldMarkFailed_OnFatalError() {
        UUID id = UUID.randomUUID();
        InvoiceRequest inv = new InvoiceRequest();
        inv.setId(id);
        inv.setStatus(InvoiceStatus.CREATING);
        when(invoiceRepository.findById(id)).thenReturn(Optional.of(inv));
        when(kaspiInvoiceService.createKaspiInvoice(inv)).thenThrow(new RuntimeException("Fatal error"));

        kaspiInvoiceConsumer.consume(id.toString());

        verify(kaspiInvoiceService).createKaspiInvoice(inv);
        verify(invoiceRepository, times(2)).findById(id);
        verify(invoiceRepository).save(argThat(i -> i.getStatus() == InvoiceStatus.CREATION_FAILED));
    }
}
