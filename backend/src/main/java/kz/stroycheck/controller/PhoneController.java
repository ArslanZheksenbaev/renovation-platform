package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.PhoneChangeRequest;
import kz.stroycheck.dto.PhoneCodeSent;
import kz.stroycheck.dto.PhoneConfirmRequest;
import kz.stroycheck.dto.PhoneStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.PhoneVerificationService;
import kz.stroycheck.util.ClientIp;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Confirmation and change of the current user's phone (TZ-6).
 */
@RestController
@RequestMapping("/api/v1/users/me/phone")
@RequiredArgsConstructor
@Tag(name = "Phone", description = "Phone confirmation and change")
public class PhoneController {

    private final PhoneVerificationService phoneService;
    private final SecurityUtils securityUtils;

    @GetMapping
    @Operation(summary = "Phone status")
    public ResponseEntity<ApiResponse<PhoneStatus>> status() {
        return ResponseEntity.ok(ApiResponse.success(phoneService.getStatus(securityUtils.getCurrentUserId())));
    }

    @PostMapping("/verify")
    @Operation(summary = "Send an SMS code to the current phone")
    public ResponseEntity<ApiResponse<PhoneCodeSent>> verify(HttpServletRequest http) {
        PhoneCodeSent sent = phoneService.startVerify(
                securityUtils.getCurrentUserId(), ClientIp.of(http), http.getHeader("User-Agent"));
        return ResponseEntity.ok(ApiResponse.success(sent, "Code sent"));
    }

    @PostMapping("/verify/confirm")
    @Operation(summary = "Confirm the current phone with the SMS code")
    public ResponseEntity<ApiResponse<PhoneStatus>> confirmVerify(@Valid @RequestBody PhoneConfirmRequest request) {
        PhoneStatus status = phoneService.confirmVerify(securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(status, "Phone confirmed"));
    }

    @PostMapping("/change")
    @Operation(summary = "Start a phone change: identity check and an SMS code to the new number")
    public ResponseEntity<ApiResponse<PhoneCodeSent>> change(
            @Valid @RequestBody PhoneChangeRequest request, HttpServletRequest http) {
        PhoneCodeSent sent = phoneService.startChange(
                securityUtils.getCurrentUserId(), request, ClientIp.of(http), http.getHeader("User-Agent"));
        return ResponseEntity.ok(ApiResponse.success(sent, "Code sent"));
    }

    @PostMapping("/change/confirm")
    @Operation(summary = "Confirm the phone change")
    public ResponseEntity<ApiResponse<PhoneStatus>> confirmChange(@Valid @RequestBody PhoneConfirmRequest request) {
        PhoneStatus status = phoneService.confirmChange(securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(status, "Phone changed"));
    }
}
