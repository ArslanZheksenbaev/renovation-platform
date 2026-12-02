package kz.stroycheck.dto;

import jakarta.validation.constraints.Size;

/** Customer rejects a split proposal; the reason is shown to the brigade. */
public record RejectSplitProposalRequest(
        @Size(max = 1000, message = "Reason must be at most 1000 characters") String reason) {}
