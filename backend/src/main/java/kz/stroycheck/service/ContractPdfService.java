package kz.stroycheck.service;

import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Renders contract PDFs and stores them in MinIO (TZ-3, p. 4.6).
 * Every revision has its own object; the signed copy is a separate object. Nothing is overwritten, so the document
 * the parties saw while signing stays available together with its SHA-256.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractPdfService {

    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final MinioClient minioClient;
    private final ContractGenerator contractGenerator;

    /** Stored object: MinIO key and SHA-256 of its bytes. */
    public record StoredPdf(String key, String sha256) {}

    /** Key of the PDF for signing of a revision. */
    public static String revisionKey(Contract contract, int revision) {
        return "contracts/" + contract.getId() + "/r" + revision + ".pdf";
    }

    /** Key of the copy with signature stamps. */
    public static String signedKey(Contract contract, int revision) {
        return "contracts/" + contract.getId() + "/signed-r" + revision + ".pdf";
    }

    public StoredPdf renderAndStore(Contract contract, String objectKey) {
        try {
            byte[] pdf = contractGenerator.generateContractPdf(contract);
            minioClient.putObject(
                    PutObjectArgs.builder().bucket(minioConfig.getBuckets().getDocuments()).object(objectKey).stream(
                                    new ByteArrayInputStream(pdf), pdf.length, -1)
                            .contentType("application/pdf")
                            .build());
            String sha256 = sha256(pdf);
            log.info("Contract PDF stored: contractId={}, key={}, sha256={}", contract.getId(), objectKey, sha256);
            return new StoredPdf(objectKey, sha256);
        } catch (Exception e) {
            log.error("Failed to generate contract PDF: contractId={}", contract.getId(), e);
            throw new BusinessException(
                    ErrorCode.CONTRACT_GENERATION_FAILED, "PDF generation failed: " + e.getMessage(), e);
        }
    }

    public String presignedUrl(String objectKey) {
        return storageService.getPresignedUrl(minioConfig.getBuckets().getDocuments(), objectKey);
    }

    static String sha256(byte[] bytes) throws java.security.NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
