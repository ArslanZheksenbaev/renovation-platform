package kz.stroycheck.util;

import java.security.SecureRandom;

/**
 * One-time numeric codes (SMS and email) and phone masks for messages.
 */
public final class SmsCodes {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private SmsCodes() {}

    /** A random numeric code of the given length. */
    public static String generate(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(SECURE_RANDOM.nextInt(10));
        }
        return sb.toString();
    }

    /** Phone for the user-facing text: {@code +77001231234} becomes {@code +7 *** *** 12 34}. */
    public static String maskForDisplay(String phone) {
        if (phone == null || phone.length() < 4) {
            return "+7 *** *** ** **";
        }
        String tail = phone.substring(phone.length() - 4);
        return "+7 *** *** " + tail.substring(0, 2) + " " + tail.substring(2);
    }
}
