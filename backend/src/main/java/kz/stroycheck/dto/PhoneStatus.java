package kz.stroycheck.dto;

import java.time.OffsetDateTime;

/** Phone state of the current user (TZ-6). */
public record PhoneStatus(
        String phone,
        boolean verified,
        OffsetDateTime verifiedAt,
        /** Null means the phone can be changed now. */
        OffsetDateTime canChangeAt,
        /** True: a change needs the password; false: a code is sent to the account email. */
        boolean passwordRequired) {}
