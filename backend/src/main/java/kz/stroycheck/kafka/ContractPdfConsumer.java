package kz.stroycheck.kafka;

import java.util.UUID;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.service.ContractPdfService;
import kz.stroycheck.service.ContractPdfService.StoredPdf;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Builds contract PDFs (TZ-3, p. 4.6).
 * <ul>
 *   <li>READY_FOR_GENERATION: the PDF for signing of the current revision; then PENDING_SIGN. If the contract was
 *       returned to negotiation or changed while rendering, the result is discarded.</li>
 *   <li>FULLY_SIGNED: the signed copy with signature stamps, once.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ContractPdfConsumer {

    private final ContractPdfService contractPdfService;
    private final ContractRepository contractRepository;

    @KafkaListener(topics = KafkaConfig.CONTRACT_PDF_TOPIC, groupId = "stroycheck-group")
    public void consume(String message) {
        UUID contractId = UUID.fromString(message);
        Contract contract = contractRepository.findById(contractId).orElse(null);
        if (contract == null) {
            log.error("Contract {} not found for PDF generation", contractId);
            return;
        }

        try {
            if (contract.getStatus() == ContractStatus.READY_FOR_GENERATION) {
                buildForSigning(contract);
            } else if (contract.getStatus() == ContractStatus.FULLY_SIGNED && contract.getSignedPdfKey() == null) {
                buildSignedCopy(contract);
            } else {
                log.info("Contract {} needs no PDF (status={}), skipping", contractId, contract.getStatus());
            }
        } catch (Exception e) {
            log.error("Failed to generate PDF for contract {}. Will retry via Kafka.", contractId, e);
            throw new RuntimeException("PDF generation failed: " + e.getMessage(), e);
        }
    }

    private void buildForSigning(Contract contract) {
        int revision = contract.getRevision();
        StoredPdf pdf = contractPdfService.renderAndStore(contract, ContractPdfService.revisionKey(contract, revision));

        Contract fresh = contractRepository.findById(contract.getId()).orElse(null);
        if (fresh == null
                || fresh.getStatus() != ContractStatus.READY_FOR_GENERATION
                || fresh.getRevision() != revision) {
            log.info(
                    "Contract {} changed while rendering revision {}, the PDF is discarded",
                    contract.getId(),
                    revision);
            return;
        }
        fresh.setPdfKey(pdf.key());
        fresh.setPdfRevision(revision);
        fresh.setPdfSha256(pdf.sha256());
        fresh.setStatus(ContractStatus.PENDING_SIGN);
        contractRepository.save(fresh);
        log.info("Contract {} revision {} is ready for signing", contract.getId(), revision);
    }

    private void buildSignedCopy(Contract contract) {
        StoredPdf pdf = contractPdfService.renderAndStore(
                contract, ContractPdfService.signedKey(contract, contract.getRevision()));
        Contract fresh = contractRepository.findById(contract.getId()).orElse(null);
        if (fresh == null || fresh.getSignedPdfKey() != null) {
            return;
        }
        fresh.setSignedPdfKey(pdf.key());
        fresh.setSignedPdfSha256(pdf.sha256());
        contractRepository.save(fresh);
        log.info("Signed copy of contract {} stored", contract.getId());
    }
}
