package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.UpdateProfileRequest;
import kz.stroycheck.dto.UserDto;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private MinioConfig minioConfig;

    @InjectMocks
    private UserService userService;

    private User testUser;
    private final UUID testUserId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .email("user@example.com")
                .phone("+77001234567")
                .fullName("Original Name")
                .city("Almaty")
                .role(UserRole.CUSTOMER)
                .isActive(true)
                .build();
        testUser.setId(testUserId);
    }

    @Test
    void getProfile_Success() {
        // Arrange
        when(userRepository.findById(testUserId)).thenReturn(Optional.of(testUser));

        // Act
        UserDto result = userService.getProfile(testUserId);

        // Assert
        assertNotNull(result);
        assertEquals(testUserId, result.id());
        assertEquals("Original Name", result.fullName());
        verify(userRepository).findById(testUserId);
    }

    @Test
    void getProfile_NotFound() {
        // Arrange
        when(userRepository.findById(testUserId)).thenReturn(Optional.empty());

        // Act & Assert
        ResourceNotFoundException exception =
                assertThrows(ResourceNotFoundException.class, () -> userService.getProfile(testUserId));
        assertEquals(ErrorCode.USER_NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void updateProfile_Success() {
        // Arrange
        UpdateProfileRequest request = new UpdateProfileRequest("New Name", "Astana", "123456789012");
        when(userRepository.findById(testUserId)).thenReturn(Optional.of(testUser));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        UserDto result = userService.updateProfile(testUserId, request);

        // Assert
        assertNotNull(result);
        assertEquals("New Name", result.fullName());
        assertEquals("Astana", result.city());
        verify(userRepository).save(testUser);
        assertEquals("123456789012", testUser.getIin());
    }

    @Test
    void updateProfile_PartialUpdate() {
        // Arrange
        UpdateProfileRequest request = new UpdateProfileRequest(null, "Astana", null); // only city updated
        when(userRepository.findById(testUserId)).thenReturn(Optional.of(testUser));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        UserDto result = userService.updateProfile(testUserId, request);

        // Assert
        assertNotNull(result);
        assertEquals("Original Name", result.fullName()); // Not changed
        assertEquals("Astana", result.city()); // Changed
        verify(userRepository).save(testUser);
    }

    @Test
    void uploadAvatar_Success() {
        // Arrange
        MultipartFile file = mock(MultipartFile.class);
        String uploadedKey = "avatars/123.jpg";
        String publicUrl = "http://minio/avatars/123.jpg";
        MinioConfig.Buckets bucketConfig = new MinioConfig.Buckets();
        bucketConfig.setAvatars("avatars-bucket");

        when(userRepository.findById(testUserId)).thenReturn(Optional.of(testUser));
        when(minioConfig.getBuckets()).thenReturn(bucketConfig);
        when(storageService.upload(eq("avatars-bucket"), eq(file), eq("users"))).thenReturn(uploadedKey);
        when(storageService.getPublicUrl("avatars-bucket", uploadedKey)).thenReturn(publicUrl);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        UserDto result = userService.uploadAvatar(testUserId, file);

        // Assert
        assertNotNull(result);
        assertEquals(publicUrl, result.avatarUrl());
        verify(storageService).upload("avatars-bucket", file, "users");
        verify(userRepository).save(testUser);
    }
}
