package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ContractPdfServiceTest {

    @Mock
    private StorageService storageService;

    @Mock
    private MinioConfig minioConfig;

    @Mock
    private MinioClient minioClient;

    @Mock
    private ContractGenerator contractGenerator;

    @InjectMocks
    private ContractPdfService contractPdfService;

    private Contract testContract;

    @BeforeEach
    void setUp() {
        testContract = Contract.builder().build();
        testContract.setId(UUID.randomUUID());
    }

    @Test
    void renderAndStore_storesUnderGivenKeyAndReturnsSha256() throws Exception {
        byte[] pdfBytes = "fake pdf content".getBytes();
        when(contractGenerator.generateContractPdf(testContract)).thenReturn(pdfBytes);
        MinioConfig.Buckets bucketConfig = new MinioConfig.Buckets();
        bucketConfig.setDocuments("docs-bucket");
        when(minioConfig.getBuckets()).thenReturn(bucketConfig);

        String key = ContractPdfService.revisionKey(testContract, 2);
        ContractPdfService.StoredPdf stored = contractPdfService.renderAndStore(testContract, key);

        ArgumentCaptor<PutObjectArgs> captor = ArgumentCaptor.forClass(PutObjectArgs.class);
        verify(minioClient).putObject(captor.capture());
        assertEquals("docs-bucket", captor.getValue().bucket());
        assertEquals(
                "contracts/" + testContract.getId() + "/r2.pdf",
                captor.getValue().object());
        assertEquals(key, stored.key());
        // sha256("fake pdf content")
        assertEquals(64, stored.sha256().length());
        assertEquals(ContractPdfService.sha256(pdfBytes), stored.sha256());
    }

    @Test
    void signedKey_differsFromRevisionKey() {
        assertNotEquals(ContractPdfService.revisionKey(testContract, 1), ContractPdfService.signedKey(testContract, 1));
    }

    @Test
    void renderAndStore_failsOnException() {
        when(contractGenerator.generateContractPdf(testContract)).thenThrow(new RuntimeException("Generation error"));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> contractPdfService.renderAndStore(testContract, "contracts/x.pdf"));
        assertEquals(ErrorCode.CONTRACT_GENERATION_FAILED, ex.getErrorCode());
    }

    @Test
    void presignedUrl() {
        MinioConfig.Buckets bucketConfig = new MinioConfig.Buckets();
        bucketConfig.setDocuments("docs-bucket");
        when(minioConfig.getBuckets()).thenReturn(bucketConfig);
        when(storageService.getPresignedUrl("docs-bucket", "contracts/test.pdf"))
                .thenReturn("http://new-presigned.url");

        assertEquals("http://new-presigned.url", contractPdfService.presignedUrl("contracts/test.pdf"));
    }
}
