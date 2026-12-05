package kz.stroycheck.dto;

import jakarta.validation.constraints.NotNull;

/** The party approves exactly the revision it has seen. */
public record ApproveContractRequest(@NotNull(message = "revision is required") Integer revision) {}
