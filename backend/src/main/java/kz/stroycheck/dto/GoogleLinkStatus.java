package kz.stroycheck.dto;

import java.time.OffsetDateTime;

/**
 * State of the Google link of the current account.
 */
public record GoogleLinkStatus(boolean linked, String email, OffsetDateTime linkedAt, boolean hasPassword) {}
