package kz.stroycheck.design.dto;

import jakarta.validation.constraints.Size;

public record RevokeSubscriptionRequest(@Size(max = 500) String comment) {}
