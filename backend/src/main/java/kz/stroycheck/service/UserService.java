package kz.stroycheck.service;

import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.UpdateProfileRequest;
import kz.stroycheck.dto.UserDto;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Service for user profile operations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final StorageService storageService;
    private final MinioConfig minioConfig;

    /**
     * Get user profile by ID.
     */
    @Transactional(readOnly = true)
    public UserDto getProfile(UUID userId) {
        User user = findUserById(userId);
        return toDto(user);
    }

    /**
     * Update user profile fields (only non-null fields are updated).
     */
    @Transactional
    public UserDto updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = findUserById(userId);

        if (request.fullName() != null) {
            user.setFullName(request.fullName());
        }
        if (request.city() != null) {
            user.setCity(request.city());
        }
        if (request.iin() != null) {
            user.setIin(request.iin());
        }

        user = userRepository.save(user);
        log.info("Profile updated for user: {}", userId);
        return toDto(user);
    }

    /**
     * Upload and set user avatar.
     */
    @Transactional
    public UserDto uploadAvatar(UUID userId, MultipartFile file) {
        User user = findUserById(userId);

        String key = storageService.upload(minioConfig.getBuckets().getAvatars(), file, "users");
        String url = storageService.getPublicUrl(minioConfig.getBuckets().getAvatars(), key);

        user.setAvatarUrl(url);
        user = userRepository.save(user);
        log.info("Avatar uploaded for user: {}", userId);
        return toDto(user);
    }

    private User findUserById(UUID userId) {
        return userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));
    }

    private UserDto toDto(User user) {
        return new UserDto(
                user.getId(),
                user.getEmail(),
                user.getPhone(),
                user.getFullName(),
                user.getRole(),
                user.getCity(),
                user.getAvatarUrl(),
                user.getIsEmailVerified(),
                user.getCreatedAt(),
                user.getPhoneVerifiedAt() != null);
    }
}
