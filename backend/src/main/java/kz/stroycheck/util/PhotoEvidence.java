package kz.stroycheck.util;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Evidence data of an uploaded photo: SHA-256 and the EXIF capture date.
 * <p>
 * A minimal JPEG/EXIF reader (no extra dependency): reads DateTimeOriginal (0x9003) from the EXIF sub-IFD,
 * falling back to DateTime (0x0132) from IFD0. EXIF dates have no time zone and are interpreted as Asia/Almaty.
 * Any malformed input yields {@link Optional#empty()}.
 * </p>
 */
public final class PhotoEvidence {

    public static final ZoneId EXIF_ZONE = ZoneId.of("Asia/Almaty");
    private static final DateTimeFormatter EXIF_FORMAT = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");

    private static final int TAG_DATE_TIME = 0x0132;
    private static final int TAG_EXIF_IFD = 0x8769;
    private static final int TAG_DATE_TIME_ORIGINAL = 0x9003;

    private PhotoEvidence() {}

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** EXIF capture date of a JPEG, if present. */
    public static Optional<OffsetDateTime> exifTakenAt(byte[] data) {
        try {
            return findExifSegment(data).flatMap(PhotoEvidence::readDate);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * Warning for the UI: EXIF date is missing or earlier than the upload by more than 24 hours
     * (the photo may come from the gallery rather than the camera).
     */
    public static boolean isSuspicious(OffsetDateTime exifTakenAt, OffsetDateTime uploadedAt) {
        if (exifTakenAt == null) {
            return true;
        }
        return uploadedAt != null && exifTakenAt.isBefore(uploadedAt.minusHours(24));
    }

    /** Returns a buffer positioned at the TIFF header inside the APP1 "Exif" segment. */
    private static Optional<ByteBuffer> findExifSegment(byte[] data) {
        if (data == null || data.length < 4 || (data[0] & 0xFF) != 0xFF || (data[1] & 0xFF) != 0xD8) {
            return Optional.empty(); // not a JPEG
        }
        int pos = 2;
        while (pos + 4 <= data.length) {
            if ((data[pos] & 0xFF) != 0xFF) {
                return Optional.empty();
            }
            int marker = data[pos + 1] & 0xFF;
            if (marker == 0xD9 || marker == 0xDA) {
                return Optional.empty(); // end of image / start of scan: no more metadata
            }
            int length = ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            int segmentStart = pos + 4;
            if (marker == 0xE1
                    && length >= 8
                    && segmentStart + 6 <= data.length
                    && new String(data, segmentStart, 6, StandardCharsets.ISO_8859_1).equals("Exif\0\0")) {
                int tiffStart = segmentStart + 6;
                int tiffLength = Math.min(length - 8, data.length - tiffStart);
                return Optional.of(ByteBuffer.wrap(data, tiffStart, tiffLength).slice());
            }
            pos += 2 + length;
        }
        return Optional.empty();
    }

    private static Optional<OffsetDateTime> readDate(ByteBuffer tiff) {
        byte b0 = tiff.get(0);
        byte b1 = tiff.get(1);
        if (b0 == 'I' && b1 == 'I') {
            tiff.order(ByteOrder.LITTLE_ENDIAN);
        } else if (b0 == 'M' && b1 == 'M') {
            tiff.order(ByteOrder.BIG_ENDIAN);
        } else {
            return Optional.empty();
        }
        int ifd0 = tiff.getInt(4);
        Integer exifIfd = null;
        String fallback = null;

        int count = tiff.getShort(ifd0) & 0xFFFF;
        for (int i = 0; i < count; i++) {
            int entry = ifd0 + 2 + i * 12;
            int tag = tiff.getShort(entry) & 0xFFFF;
            if (tag == TAG_EXIF_IFD) {
                exifIfd = tiff.getInt(entry + 8);
            } else if (tag == TAG_DATE_TIME) {
                fallback = readAscii(tiff, entry);
            }
        }
        if (exifIfd != null) {
            int exifCount = tiff.getShort(exifIfd) & 0xFFFF;
            for (int i = 0; i < exifCount; i++) {
                int entry = exifIfd + 2 + i * 12;
                if ((tiff.getShort(entry) & 0xFFFF) == TAG_DATE_TIME_ORIGINAL) {
                    Optional<OffsetDateTime> original = parse(readAscii(tiff, entry));
                    if (original.isPresent()) {
                        return original;
                    }
                }
            }
        }
        return parse(fallback);
    }

    private static String readAscii(ByteBuffer tiff, int entry) {
        int count = tiff.getInt(entry + 4);
        int offset = count <= 4 ? entry + 8 : tiff.getInt(entry + 8);
        byte[] bytes = new byte[Math.max(0, count - 1)]; // without the trailing NUL
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = tiff.get(offset + i);
        }
        return new String(bytes, StandardCharsets.US_ASCII);
    }

    private static Optional<OffsetDateTime> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            LocalDateTime local = LocalDateTime.parse(value.trim(), EXIF_FORMAT);
            return Optional.of(local.atZone(EXIF_ZONE).toOffsetDateTime());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
