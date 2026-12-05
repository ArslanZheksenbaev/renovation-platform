package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.UpdateProfileRequest;
import kz.stroycheck.dto.UserDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for user profile management.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "User profile management")
public class UserController {

    private final UserService userService;
    private final SecurityUtils securityUtils;

    @GetMapping("/me")
    @Operation(summary = "Get own profile")
    public ResponseEntity<ApiResponse<UserDto>> getMyProfile() {
        UserDto profile = userService.getProfile(securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(profile));
    }

    @PutMapping("/me")
    @Operation(summary = "Update own profile")
    public ResponseEntity<ApiResponse<UserDto>> updateMyProfile(@Valid @RequestBody UpdateProfileRequest request) {
        UserDto profile = userService.updateProfile(securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(profile, "Profile updated"));
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Avatar upload")
    public ResponseEntity<ApiResponse<UserDto>> uploadAvatar(@RequestParam("file") MultipartFile file) {
        UserDto profile = userService.uploadAvatar(securityUtils.getCurrentUserId(), file);
        return ResponseEntity.ok(ApiResponse.success(profile, "Avatar uploaded"));
    }
}
