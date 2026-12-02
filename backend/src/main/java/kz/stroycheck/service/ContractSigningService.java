package kz.stroycheck.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.kafka.event.ContractPdfEvent;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.SmsVerificationRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.util.SmsCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contract signing with a one-time SMS code (TZ-3, p. 4.6).
 * <ol>
 *   <li>Request: the party, the status and "not signed yet" are checked first; only then the rate limit is counted
 *       and the code is sent to the <b>account</b> phone. The code is bound to the contract revision and to the
 *       SHA-256 of the PDF being signed.</li>
 *   <li>Verify: the contract is locked; a code issued for an older revision is rejected. Time, IP and User-Agent
 *       are stored as signature evidence.</li>
 *   <li>When both parties have signed, a signed copy is built; the PDF for signing is never overwritten.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractSigningService {

    private final ContractRepository contractRepository;
    private final SmsVerificationRepository smsVerificationRepository;
    private final UserRepository userRepository;
    private final SmsService smsService;
    private final SmsConfig smsConfig;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final SmsRateLimiter smsRateLimiter;
    private final ContractHistoryService historyService;
    private final Clock clock;

    /** Signature evidence taken from the HTTP request. */
    public record SignatureContext(String ipAddress, String userAgent) {
        public static final SignatureContext NONE = new SignatureContext(null, null);
    }

    @Transactional
    public String requestSignature(UUID contractId, UUID userId) {
        Contract contract = contractRepository
                .findById(contractId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CONTRACT_NOT_FOUND));
        User user = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        ContractParty party = requireParty(contract, user);
        requireSignable(contract);
        checkNotAlreadySigned(contract, party);
        if (user.getPhone() == null || user.getPhone().isBlank()) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "Add a phone number to your account to sign");
        }

        smsRateLimiter.checkUser(userId); // counted only for a request that really sends an SMS

        String code = generateCode();
        String phone = user.getPhone();
        smsVerificationRepository.save(SmsVerification.builder()
                .contract(contract)
                .user(user)
                .phone(phone)
                .codeHash(passwordEncoder.encode(code))
                .expiresAt(OffsetDateTime.now(clock).plusSeconds(smsConfig.getCodeTtlSeconds()))
                .maxAttempts(smsConfig.getMaxAttempts())
                .contractRevision(contract.getRevision())
                .documentSha256(contract.getPdfSha256())
                .build());

        smsService.sendVerificationCode(phone, code);

        log.info(
                "SMS signature code requested: contractId={}, revision={}, userId={}, phone={}",
                contractId,
                contract.getRevision(),
                userId,
                maskPhone(phone));
        return "Verification code sent to " + maskPhone(phone);
    }

    @Transactional
    public ContractDto verifySignature(UUID contractId, UUID userId, String smsCode) {
        return verifySignature(contractId, userId, smsCode, SignatureContext.NONE);
    }

    @Transactional
    public ContractDto verifySignature(UUID contractId, UUID userId, String smsCode, SignatureContext ctx) {
        // locked: both parties may sign at the same moment, and the contract may be reopened meanwhile
        Contract contract = contractRepository
                .findByIdWithLock(contractId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CONTRACT_NOT_FOUND));
        User user = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        ContractParty party = requireParty(contract, user);
        requireSignable(contract);
        checkNotAlreadySigned(contract, party);

        SmsVerification verification = smsVerificationRepository
                .findFirstByContractIdAndUserIdAndVerifiedAtIsNullOrderByCreatedAtDesc(contractId, userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.SMS_CODE_INVALID, "No pending verification found. Request a new code."));

        if (verification.getContractRevision() == null
                || !verification.getContractRevision().equals(contract.getRevision())) {
            throw new BusinessException(ErrorCode.CONTRACT_CHANGED);
        }
        if (verification.isExpired()) {
            throw new BusinessException(ErrorCode.SMS_CODE_EXPIRED);
        }
        // the code went to a number the account no longer has (the phone was changed meanwhile)
        if (!java.util.Objects.equals(verification.getPhone(), user.getPhone())) {
            throw new BusinessException(ErrorCode.SMS_CODE_EXPIRED);
        }
        if (verification.isMaxAttemptsExceeded()) {
            throw new BusinessException(ErrorCode.SMS_TOO_MANY_ATTEMPTS);
        }

        verification.incrementAttempts();
        if (!passwordEncoder.matches(smsCode, verification.getCodeHash())) {
            smsVerificationRepository.save(verification);
            int remaining = verification.getMaxAttempts() - verification.getAttempts();
            throw new BusinessException(
                    ErrorCode.SMS_CODE_INVALID, String.format("Invalid code. %d attempt(s) remaining.", remaining));
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        verification.setVerifiedAt(now);
        verification.setIpAddress(truncate(ctx.ipAddress(), 45));
        verification.setUserAgent(truncate(ctx.userAgent(), 500));
        smsVerificationRepository.save(verification);

        // a code delivered to the account phone proves the owner has the number (TZ-6, p. 4.1)
        if (user.getPhoneVerifiedAt() == null
                && user.getPhone() != null
                && user.getPhone().equals(verification.getPhone())) {
            user.setPhoneVerifiedAt(now);
            userRepository.save(user);
        }

        if (party == ContractParty.CUSTOMER) {
            contract.setCustomerSignedAt(now);
        } else {
            contract.setBrigadeSignedAt(now);
        }
        updateContractStatus(contract);
        contract = contractRepository.save(contract);
        historyService.signed(contract, userId);
        log.info("{} signed contract {} at revision {}", party, contractId, contract.getRevision());

        if (contract.getStatus() == ContractStatus.FULLY_SIGNED) {
            log.info("Contract fully signed, building the signed copy: contractId={}", contractId);
            eventPublisher.publishEvent(new ContractPdfEvent(contract.getId()));
        }
        return ContractService.toDto(contract);
    }

    // ── Validation helpers ──────────────────────────────────────

    /** The party is determined only by the order, never by a phone typed into the contract (TZ-3, K-2). */
    private ContractParty requireParty(Contract contract, User user) {
        ContractParty party = ContractHistoryService.partyOf(contract, user.getId());
        if (party == null || party == ContractParty.SYSTEM) {
            throw new ForbiddenException("You are not a party to this contract");
        }
        return party;
    }

    private void requireSignable(Contract contract) {
        if (contract.getStatus() == ContractStatus.FULLY_SIGNED) {
            throw new BusinessException(ErrorCode.CONTRACT_ALREADY_SIGNED);
        }
        boolean signable = contract.getStatus() == ContractStatus.PENDING_SIGN
                || contract.getStatus() == ContractStatus.CUSTOMER_SIGNED
                || contract.getStatus() == ContractStatus.BRIGADE_SIGNED;
        if (!signable || contract.getPdfKey() == null || !contract.getRevision().equals(contract.getPdfRevision())) {
            throw new BusinessException(ErrorCode.CONTRACT_NOT_SIGNABLE, "Contract PDF is not ready yet. Please wait.");
        }
    }

    private void checkNotAlreadySigned(Contract contract, ContractParty party) {
        boolean signed = party == ContractParty.CUSTOMER
                ? contract.getCustomerSignedAt() != null
                : contract.getBrigadeSignedAt() != null;
        if (signed) {
            throw new BusinessException(ErrorCode.CONTRACT_ALREADY_SIGNED, "You have already signed this contract");
        }
    }

    private void updateContractStatus(Contract contract) {
        if (contract.getCustomerSignedAt() != null && contract.getBrigadeSignedAt() != null) {
            contract.setStatus(ContractStatus.FULLY_SIGNED);
        } else if (contract.getCustomerSignedAt() != null) {
            contract.setStatus(ContractStatus.CUSTOMER_SIGNED);
        } else if (contract.getBrigadeSignedAt() != null) {
            contract.setStatus(ContractStatus.BRIGADE_SIGNED);
        }
    }

    private String generateCode() {
        return SmsCodes.generate(smsConfig.getCodeLength());
    }

    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 4) return "****";
        return "***" + phone.substring(phone.length() - 4);
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
