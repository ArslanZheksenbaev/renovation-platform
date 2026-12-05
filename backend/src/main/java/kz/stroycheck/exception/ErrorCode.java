package kz.stroycheck.exception;

/**
 * Application-specific error codes for structured error handling.
 * Each code maps to a specific business rule violation or system error.
 */
public enum ErrorCode {

    // Auth errors
    AUTH_INVALID_CREDENTIALS("AUTH_001", "Invalid email or password"),
    AUTH_TOKEN_EXPIRED("AUTH_002", "Token has expired"),
    AUTH_TOKEN_INVALID("AUTH_003", "Invalid token"),
    AUTH_REFRESH_TOKEN_REVOKED("AUTH_004", "Refresh token revoked"),
    AUTH_EMAIL_ALREADY_EXISTS("AUTH_005", "Email is already registered"),
    AUTH_PHONE_ALREADY_EXISTS("AUTH_006", "Phone number is already registered"),
    AUTH_ACCOUNT_DISABLED("AUTH_007", "Account is blocked"),
    AUTH_GOOGLE_FAILED("AUTH_008", "Google sign-in failed"),
    AUTH_GOOGLE_INVALID_REDIRECT("AUTH_009", "Redirect address is not allowed"),
    AUTH_GOOGLE_EMAIL_NOT_VERIFIED("AUTH_010", "Verify your email in the Google account"),
    AUTH_GOOGLE_NOT_ALLOWED("AUTH_011", "Google sign-in is not available for this account"),
    AUTH_GOOGLE_ALREADY_LINKED("AUTH_012", "Another Google account is already linked"),
    AUTH_GOOGLE_ALREADY_USED("AUTH_013", "This Google account is linked to another user"),
    AUTH_GOOGLE_TICKET_EXPIRED("AUTH_014", "Start signing in with Google again"),
    AUTH_GOOGLE_UNLINK_NO_PASSWORD("AUTH_015", "Cannot unlink the only way to sign in"),
    AUTH_GOOGLE_DISABLED("AUTH_016", "Google sign-in is disabled"),

    // User errors
    USER_NOT_FOUND("USER_001", "User not found"),
    USER_INVALID_IIN("USER_002", "Invalid IIN"),
    USER_INVALID_PHONE("USER_003", "Invalid phone number"),

    // Brigade errors
    BRIGADE_NOT_FOUND("BRIGADE_001", "Brigade not found"),
    BRIGADE_NOT_VERIFIED("BRIGADE_002", "Brigade is not verified"),
    BRIGADE_ALREADY_EXISTS("BRIGADE_003", "Brigade profile already exists"),

    // Order errors
    ORDER_NOT_FOUND("ORDER_001", "Order not found"),
    ORDER_INVALID_STATUS_TRANSITION("ORDER_002", "Invalid order status transition"),
    ORDER_CANNOT_MODIFY("ORDER_003", "Order cannot be modified in its current status"),
    ORDER_CANNOT_CANCEL("ORDER_004", "Order cannot be cancelled - there are confirmed milestones"),
    ORDER_AMOUNT_MISMATCH("ORDER_005", "Sum of milestones does not equal total order amount"),
    ORDER_MILESTONES_CHANGED("ORDER_006", "The milestones were changed after you opened the order, reload it"),
    SPLIT_PROPOSAL_NOT_FOUND("ORDER_007", "Milestone split proposal not found"),
    SPLIT_PROPOSAL_NOT_PENDING("ORDER_008", "The milestone split proposal has already been decided"),
    SPLIT_PROPOSAL_INVALID("ORDER_009", "The proposal must list every milestone of the order exactly once"),
    SPLIT_PROPOSAL_UNCHANGED("ORDER_010", "The proposal does not change the current milestone split"),
    ORDER_NOT_PUBLISHABLE("ORDER_011", "The order cannot be published"),
    ORDER_RESPONSES_LIMIT("ORDER_012", "The order already has the maximum number of responses"),
    RESPONSE_LIMIT_REACHED("ORDER_013", "You have too many active responses"),
    RESPONSE_NOT_FOUND("ORDER_014", "Response not found"),
    RESPONSE_NOT_PENDING("ORDER_015", "The response has already been decided or withdrawn"),
    RESPONSE_REJECTED_BEFORE("ORDER_016", "The customer rejected your response to this order"),

    // Milestone errors
    MILESTONE_NOT_FOUND("MILESTONE_001", "Milestone not found"),
    MILESTONE_INVALID_STATUS("MILESTONE_002", "Invalid milestone status"),
    MILESTONE_NO_MEDIA("MILESTONE_003", "At least one photo must be attached"),
    MILESTONE_ALREADY_CONFIRMED("MILESTONE_004", "Milestone is already confirmed"),
    MILESTONE_REVIEW_INVALID("MILESTONE_005", "Every pending criterion must be checked; NOT_MET needs a comment"),
    MILESTONE_HAS_EVENTS("MILESTONE_006", "Milestones with journal records cannot be recreated"),
    MILESTONE_SPLIT_UNBALANCED("MILESTONE_007", "The order amount is split between milestones too unevenly"),

    // Acceptance criteria errors
    CRITERIA_FROZEN("CRITERIA_001", "Acceptance criteria are frozen: the contract is fully signed"),
    CRITERIA_MISSING("CRITERIA_002", "Every milestone needs at least one acceptance criterion"),
    CRITERIA_PHOTO_REQUIRED("CRITERIA_003", "A photo is required for this acceptance criterion"),
    CRITERION_NOT_FOUND("CRITERIA_004", "Acceptance criterion not found"),

    // Escrow errors
    ESCROW_INSUFFICIENT_FUNDS("ESCROW_001", "Insufficient funds in escrow"),
    ESCROW_ALREADY_DEPOSITED("ESCROW_002", "Deposit has already been made"),
    ESCROW_RELEASE_NOT_ALLOWED("ESCROW_003", "Unlocking impossible - milestone is not confirmed"),
    ESCROW_AMOUNT_MODIFICATION_FORBIDDEN("ESCROW_004", "Cannot modify amount after deposit is made"),

    // Stage payment errors (direct payments)
    PAYMENT_INVALID_STATE("PAYMENT_001", "Action is not allowed in the current payment status"),
    PAYMENT_NOT_FOUND("PAYMENT_002", "Stage payment not found"),
    PAYMENT_RECEIPT_INVALID("PAYMENT_003", "Receipt must be a JPEG, PNG or PDF file up to 10 MB"),
    PAYMENT_RECEIPT_NOT_FOUND("PAYMENT_004", "Receipt is not attached"),

    // Order chat (TZ-8)
    CHAT_NO_BRIGADE("CHAT_001", "Переписка станет доступна, когда по заказу будет назначена бригада"),
    CHAT_READ_ONLY("CHAT_002", "Заказ отменён — переписка доступна только для чтения"),
    CHAT_INVALID_MESSAGE("CHAT_003", "Некорректное сообщение"),

    // Dispute errors
    DISPUTE_NOT_FOUND("DISPUTE_001", "Dispute not found"),
    DISPUTE_ALREADY_EXISTS("DISPUTE_002", "A dispute for this milestone is already open"),
    DISPUTE_ALREADY_RESOLVED("DISPUTE_003", "Dispute has already been resolved"),
    DISPUTE_OUTCOME_INVALID("DISPUTE_004", "Invalid dispute decision"),

    // Review errors
    REVIEW_ALREADY_EXISTS("REVIEW_001", "Review has already been left"),
    REVIEW_ORDER_NOT_COMPLETED("REVIEW_002", "A review can only be left after the order is completed"),

    // Storage errors
    STORAGE_UPLOAD_FAILED("STORAGE_001", "File upload error"),
    STORAGE_FILE_TOO_LARGE("STORAGE_002", "File is too large"),
    STORAGE_INVALID_FILE_TYPE("STORAGE_003", "Invalid file type"),

    // AI errors
    AI_PARSE_FAILED("AI_001", "Contract parsing error"),
    AI_SERVICE_UNAVAILABLE("AI_002", "AI service is unavailable"),

    // Contract errors
    CONTRACT_NOT_FOUND("CONTRACT_001", "Contract not found"),
    CONTRACT_ALREADY_SIGNED("CONTRACT_002", "Contract is already signed"),
    CONTRACT_GENERATION_FAILED("CONTRACT_003", "Failed to generate contract"),
    CONTRACT_PDF_GENERATING("CONTRACT_007", "PDF is being generated"),
    CONTRACT_REVISION_CONFLICT("CONTRACT_008", "The contract was changed by the other party, reload it"),
    CONTRACT_CHANGED("CONTRACT_009", "The contract was changed after the code was sent, request a new code"),
    CONTRACT_NOT_EDITABLE("CONTRACT_010", "The contract can be changed only while it is being negotiated"),
    CONTRACT_INCOMPLETE("CONTRACT_011", "The contract is not filled in completely"),
    CONTRACT_NOT_SIGNED("CONTRACT_012", "Work can start only after the contract is signed by both parties"),
    CONTRACT_NOT_SIGNABLE("CONTRACT_013", "The contract is not ready for signing"),

    // Documents (TZ-3, sections 6-7)
    ACT_NOT_FOUND("DOCUMENT_001", "The act is issued after the milestone is accepted"),
    ACT_GENERATING("DOCUMENT_002", "The act is being generated"),
    DOCUMENTS_RATE_LIMITED("DOCUMENT_003", "Too many document package downloads, try again later"),

    // SMS verification errors
    SMS_CODE_EXPIRED("SMS_001", "SMS code has expired"),
    SMS_CODE_INVALID("SMS_002", "Invalid SMS code"),
    SMS_TOO_MANY_ATTEMPTS("SMS_003", "Too many verification attempts"),
    SMS_SEND_FAILED("SMS_004", "Failed to send SMS"),
    SMS_RATE_LIMITED("SMS_005", "Too many SMS requests, please try again later"),

    // Phone verification and change (TZ-6)
    PHONE_SAME("PHONE_001", "The new phone number is the same as the current one"),
    PHONE_ALREADY_VERIFIED("PHONE_002", "Phone number is already verified"),
    PHONE_CHANGE_COOLDOWN("PHONE_003", "The phone number was changed recently"),
    PHONE_VERIFICATION_NOT_FOUND("PHONE_004", "Phone verification not found"),
    PHONE_REAUTH_FAILED("PHONE_005", "Identity check failed"),

    // Email verification errors
    EMAIL_ALREADY_VERIFIED("EMAIL_001", "Email is already verified"),
    EMAIL_VERIFICATION_INVALID_TOKEN("EMAIL_002", "Invalid verification token"),
    EMAIL_VERIFICATION_EXPIRED_TOKEN("EMAIL_003", "Verification token has expired"),
    EMAIL_VERIFICATION_RATE_LIMITED("EMAIL_004", "Too many verification requests"),

    // Design generation (TZ-9)
    DESIGN_QUOTA_EXCEEDED("DESIGN_002", "The design generation limit of your plan is exhausted"),
    DESIGN_INVALID_INPUT("DESIGN_003", "Invalid photo, room size or wishes"),
    DESIGN_STYLE_NOT_FOUND("DESIGN_004", "Unknown design style or room type"),
    DESIGN_TOO_MANY_ACTIVE("DESIGN_005", "Too many designs are being generated, wait for them to finish"),
    DESIGN_NOT_DELETABLE("DESIGN_006", "A design that is being generated cannot be deleted"),
    DESIGN_INVALID_USER("DESIGN_007", "The user was not found or is not a customer"),
    DESIGN_NOT_FOUND("DESIGN_404", "Design not found"),

    // Estimate by the generated design (TZ-10)
    ESTIMATE_GENERATION_NOT_DONE("ESTIMATE_001", "The estimate is available only for a finished design"),
    ESTIMATE_INVALID_PARAMS("ESTIMATE_002", "Invalid estimate parameters"),
    ESTIMATE_VERSION_CONFLICT("ESTIMATE_003", "The estimate was changed by another request, reload it"),
    ESTIMATE_INVALID_IMPORT("ESTIMATE_010", "Invalid price file or value"),
    ESTIMATE_RUN_ALREADY_IMPORTED("ESTIMATE_012", "This parser run has already been imported"),
    ESTIMATE_NOT_FOUND("ESTIMATE_404", "The estimate has not been calculated yet"),

    // General errors
    GENERAL_FORBIDDEN("GENERAL_001", "Access denied"),
    GENERAL_NOT_FOUND("GENERAL_002", "Resource not found"),
    GENERAL_INTERNAL_ERROR("GENERAL_003", "Internal server error"),
    GENERAL_VALIDATION_ERROR("GENERAL_004", "Validation error"),
    GENERAL_RATE_LIMIT("GENERAL_005", "Rate limit exceeded"),
    IDEMPOTENCY_CONFLICT("GENERAL_006", "Duplicate request is being processed or has already been processed"),
    CONCURRENT_MODIFICATION("GENERAL_007", "The resource was modified by another request, please retry"),
    GENERAL_UNAUTHORIZED("GENERAL_008", "Authentication required");

    private final String code;
    private final String defaultMessage;

    ErrorCode(String code, String defaultMessage) {
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public String getCode() {
        return code;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
