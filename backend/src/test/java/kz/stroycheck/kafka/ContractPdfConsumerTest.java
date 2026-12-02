package kz.stroycheck.kafka;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.service.ContractPdfService;
import kz.stroycheck.service.ContractPdfService.StoredPdf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ContractPdfConsumerTest {

    @Mock
    private ContractPdfService contractPdfService;

    @Mock
    private ContractRepository contractRepository;

    @InjectMocks
    private ContractPdfConsumer consumer;

    private final UUID id = UUID.randomUUID();

    private Contract contract(ContractStatus status, int revision) {
        Contract c = Contract.builder().status(status).revision(revision).build();
        c.setId(id);
        return c;
    }

    @Test
    void skips_whenContractNotFound() {
        when(contractRepository.findById(id)).thenReturn(Optional.empty());

        consumer.consume(id.toString());

        verify(contractPdfService, never()).renderAndStore(any(), anyString());
    }

    @Test
    void skips_duringNegotiation() {
        when(contractRepository.findById(id)).thenReturn(Optional.of(contract(ContractStatus.PENDING_FILLING, 1)));

        consumer.consume(id.toString());

        verify(contractPdfService, never()).renderAndStore(any(), anyString());
    }

    @Test
    void buildsPdfForSigning_ownKeyPerRevision() {
        Contract c = contract(ContractStatus.READY_FOR_GENERATION, 3);
        Contract fresh = contract(ContractStatus.READY_FOR_GENERATION, 3);
        when(contractRepository.findById(id)).thenReturn(Optional.of(c)).thenReturn(Optional.of(fresh));
        String key = "contracts/" + id + "/r3.pdf";
        when(contractPdfService.renderAndStore(c, key)).thenReturn(new StoredPdf(key, "sha"));

        consumer.consume(id.toString());

        verify(contractRepository)
                .save(argThat(saved -> saved.getStatus() == ContractStatus.PENDING_SIGN
                        && key.equals(saved.getPdfKey())
                        && saved.getPdfRevision() == 3
                        && "sha".equals(saved.getPdfSha256())));
    }

    @Test
    void discardsPdf_whenReopenedWhileRendering() {
        Contract c = contract(ContractStatus.READY_FOR_GENERATION, 3);
        Contract fresh = contract(ContractStatus.PENDING_FILLING, 4);
        when(contractRepository.findById(id)).thenReturn(Optional.of(c)).thenReturn(Optional.of(fresh));
        when(contractPdfService.renderAndStore(any(), anyString())).thenReturn(new StoredPdf("k", "sha"));

        consumer.consume(id.toString());

        verify(contractRepository, never()).save(any());
    }

    @Test
    void fullySigned_buildsSignedCopy_withoutTouchingPdfForSigning() {
        Contract c = contract(ContractStatus.FULLY_SIGNED, 2);
        c.setPdfKey("contracts/" + id + "/r2.pdf");
        Contract fresh = contract(ContractStatus.FULLY_SIGNED, 2);
        fresh.setPdfKey(c.getPdfKey());
        when(contractRepository.findById(id)).thenReturn(Optional.of(c)).thenReturn(Optional.of(fresh));
        String key = "contracts/" + id + "/signed-r2.pdf";
        when(contractPdfService.renderAndStore(c, key)).thenReturn(new StoredPdf(key, "signed-sha"));

        consumer.consume(id.toString());

        verify(contractRepository)
                .save(argThat(saved -> key.equals(saved.getSignedPdfKey())
                        && "signed-sha".equals(saved.getSignedPdfSha256())
                        && ("contracts/" + id + "/r2.pdf").equals(saved.getPdfKey())));
    }

    @Test
    void fullySigned_signedCopyOnlyOnce() {
        Contract c = contract(ContractStatus.FULLY_SIGNED, 2);
        c.setSignedPdfKey("contracts/x/signed-r2.pdf");
        when(contractRepository.findById(id)).thenReturn(Optional.of(c));

        consumer.consume(id.toString());

        verify(contractPdfService, never()).renderAndStore(any(), anyString());
    }

    @Test
    void rethrows_whenGenerationFails() {
        when(contractRepository.findById(id)).thenReturn(Optional.of(contract(ContractStatus.READY_FOR_GENERATION, 1)));
        when(contractPdfService.renderAndStore(any(), anyString())).thenThrow(new RuntimeException("PDF error"));

        assertThrows(RuntimeException.class, () -> consumer.consume(id.toString()));
    }
}
