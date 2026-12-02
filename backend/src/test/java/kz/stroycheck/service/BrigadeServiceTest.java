package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.AdminPendingBrigadeDto;
import kz.stroycheck.dto.BrigadeDto;
import kz.stroycheck.dto.BrigadeListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.UpdateBrigadeRequest;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.User;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class BrigadeServiceTest {

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private ReviewRepository reviewRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private MinioConfig minioConfig;

    @InjectMocks
    private BrigadeService brigadeService;

    private BrigadeProfile testProfile;
    private User testUser;
    private final UUID testUserId = UUID.randomUUID();
    private final UUID testProfileId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .email("brigade@example.com")
                .fullName("Test Brigade")
                .city("Almaty")
                .build();
        testUser.setId(testUserId);

        testProfile = BrigadeProfile.builder()
                .user(testUser)
                .description("Expert builder")
                .experienceYears(10)
                .isVerified(true)
                .build();
        testProfile.setId(testProfileId);
    }

    @Test
    void listBrigades_NoCity_Success() {
        // Arrange
        Page<BrigadeProfile> page = new PageImpl<>(List.of(testProfile));
        when(brigadeRepository.findAllVerified(any(PageRequest.class))).thenReturn(page);

        // Act
        PageResponse<BrigadeListDto> response = brigadeService.listBrigades(null, 0, 10);

        // Assert
        assertEquals(1, response.items().size());
        assertEquals("Test Brigade", response.items().get(0).fullName());
    }

    @Test
    void listBrigades_WithCity_Success() {
        // Arrange
        Page<BrigadeProfile> page = new PageImpl<>(List.of(testProfile));
        when(brigadeRepository.findVerifiedByCity(eq("Almaty"), any(PageRequest.class)))
                .thenReturn(page);

        // Act
        PageResponse<BrigadeListDto> response = brigadeService.listBrigades("Almaty", 0, 10);

        // Assert
        assertEquals(1, response.items().size());
        assertEquals("Almaty", response.items().get(0).city());
    }

    @Test
    void getBrigadeById_Success() {
        // Arrange
        when(brigadeRepository.findById(testProfileId)).thenReturn(Optional.of(testProfile));

        // Act
        BrigadeDto result = brigadeService.getBrigadeById(testProfileId);

        // Assert
        assertNotNull(result);
        assertEquals(testProfileId, result.id());
        assertEquals("Expert builder", result.description());
    }

    @Test
    void getBrigadeByUserId_Success() {
        // Arrange
        when(brigadeRepository.findByUserId(testUserId)).thenReturn(Optional.of(testProfile));

        // Act
        BrigadeDto result = brigadeService.getBrigadeByUserId(testUserId);

        // Assert
        assertNotNull(result);
        assertEquals(testUserId, result.userId());
    }

    @Test
    void updateMyProfile_Success() {
        // Arrange
        UpdateBrigadeRequest request =
                new UpdateBrigadeRequest("New desc", 15, List.of(kz.stroycheck.entity.Specialization.PLUMBING), null);
        when(brigadeRepository.findByUserId(testUserId)).thenReturn(Optional.of(testProfile));
        when(brigadeRepository.save(any(BrigadeProfile.class))).thenAnswer(i -> i.getArgument(0));

        // Act
        BrigadeDto result = brigadeService.updateMyProfile(testUserId, request);

        // Assert
        assertNotNull(result);
        assertEquals("New desc", testProfile.getDescription());
        assertEquals(15, testProfile.getExperienceYears());
        assertTrue(testProfile.getSpecializations().contains(kz.stroycheck.entity.Specialization.PLUMBING));
    }

    @Test
    void uploadVerificationDocs_Success() {
        // Arrange
        MultipartFile file = mock(MultipartFile.class);
        List<MultipartFile> files = List.of(file);

        MinioConfig.Buckets bucketConfig = new MinioConfig.Buckets();
        bucketConfig.setDocuments("docs-bucket");

        when(brigadeRepository.findByUserId(testUserId)).thenReturn(Optional.of(testProfile));
        when(minioConfig.getBuckets()).thenReturn(bucketConfig);
        when(storageService.upload(eq("docs-bucket"), eq(file), eq("verification")))
                .thenReturn("verification/doc.pdf");
        when(brigadeRepository.save(any(BrigadeProfile.class))).thenAnswer(i -> i.getArgument(0));

        // Act
        BrigadeDto result = brigadeService.uploadVerificationDocs(testUserId, files);

        // Assert
        assertNotNull(result);
        assertEquals(1, testProfile.getVerificationDocUrls().size());
        assertEquals(
                "verification/doc.pdf", testProfile.getVerificationDocUrls().get(0));
    }

    @Test
    void verifyBrigade_Success() {
        // Arrange
        UUID adminId = UUID.randomUUID();
        testProfile.setIsVerified(false);
        when(brigadeRepository.findById(testProfileId)).thenReturn(Optional.of(testProfile));
        when(brigadeRepository.save(any(BrigadeProfile.class))).thenAnswer(i -> i.getArgument(0));

        // Act
        BrigadeDto result = brigadeService.verifyBrigade(testProfileId, adminId);

        // Assert
        assertNotNull(result);
        assertTrue(testProfile.getIsVerified());
        assertEquals(adminId, testProfile.getVerifiedBy());
    }

    @Test
    void listPendingBrigades_Success() {
        // Arrange
        Page<BrigadeProfile> page = new PageImpl<>(List.of(testProfile));
        when(brigadeRepository.findAllPendingVerification(any(PageRequest.class)))
                .thenReturn(page);

        // Act
        PageResponse<AdminPendingBrigadeDto> response = brigadeService.listPendingBrigades(0, 10);

        // Assert
        assertEquals(1, response.items().size());
    }

    @Test
    void listPendingBrigades_PresignsVerificationDocs() {
        // Arrange
        testProfile.setVerificationDocUrls(List.of("verification/a.jpg"));
        when(brigadeRepository.findAllPendingVerification(any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(testProfile)));
        MinioConfig.Buckets buckets = new MinioConfig.Buckets();
        buckets.setDocuments("docs-bucket");
        when(minioConfig.getBuckets()).thenReturn(buckets);
        when(storageService.getPresignedUrl("docs-bucket", "verification/a.jpg"))
                .thenReturn("http://minio/docs-bucket/verification/a.jpg?sig");

        // Act
        AdminPendingBrigadeDto dto =
                brigadeService.listPendingBrigades(0, 10).items().get(0);

        // Assert
        assertEquals(List.of("http://minio/docs-bucket/verification/a.jpg?sig"), dto.verificationDocUrls());
        assertEquals(testProfile.getUser().getEmail(), dto.email());
    }
}
