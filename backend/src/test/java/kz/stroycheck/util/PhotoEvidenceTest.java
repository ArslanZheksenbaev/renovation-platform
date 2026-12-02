package kz.stroycheck.util;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class PhotoEvidenceTest {

    /** Builds a minimal JPEG: SOI + APP1(Exif) with IFD0 (DateTime, ExifIFD pointer) + ExifIFD (DateTimeOriginal). */
    static byte[] jpegWithExif(ByteOrder order, String dateTime, String dateTimeOriginal) {
        ByteBuffer tiff = ByteBuffer.allocate(200).order(order);
        tiff.put(order == ByteOrder.LITTLE_ENDIAN ? new byte[] {'I', 'I'} : new byte[] {'M', 'M'});
        tiff.putShort((short) 42);
        tiff.putInt(8); // IFD0 offset
        // IFD0: 2 entries
        int ifd0 = 8;
        int exifIfd = ifd0 + 2 + 2 * 12 + 4; // 38
        int exifIfdEnd = exifIfd + 2 + (dateTimeOriginal != null ? 12 : 0) + 4;
        int dtOffset = exifIfdEnd;
        int dtoOffset = dtOffset + 20;
        tiff.position(ifd0);
        tiff.putShort((short) 2);
        tiff.putShort((short) 0x0132).putShort((short) 2).putInt(20).putInt(dtOffset); // DateTime ASCII
        tiff.putShort((short) 0x8769).putShort((short) 4).putInt(1).putInt(exifIfd); // ExifIFD pointer
        tiff.putInt(0);
        tiff.position(exifIfd);
        tiff.putShort((short) (dateTimeOriginal != null ? 1 : 0));
        if (dateTimeOriginal != null) {
            tiff.putShort((short) 0x9003).putShort((short) 2).putInt(20).putInt(dtoOffset);
        }
        tiff.putInt(0);
        tiff.position(dtOffset);
        tiff.put((dateTime + "\0").getBytes(StandardCharsets.US_ASCII));
        if (dateTimeOriginal != null) {
            tiff.position(dtoOffset);
            tiff.put((dateTimeOriginal + "\0").getBytes(StandardCharsets.US_ASCII));
        }
        byte[] tiffBytes = new byte[dtoOffset + 20];
        tiff.rewind();
        tiff.get(tiffBytes);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        // unrelated APP0 segment first
        out.write(0xFF);
        out.write(0xE0);
        out.write(0);
        out.write(4);
        out.write(0);
        out.write(0);
        // APP1 Exif
        int len = 2 + 6 + tiffBytes.length;
        out.write(0xFF);
        out.write(0xE1);
        out.write((len >> 8) & 0xFF);
        out.write(len & 0xFF);
        out.writeBytes("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1));
        out.writeBytes(tiffBytes);
        out.write(0xFF);
        out.write(0xD9);
        return out.toByteArray();
    }

    @Test
    void readsDateTimeOriginal_LittleEndian_AsAlmatyTime() {
        byte[] jpeg = jpegWithExif(ByteOrder.LITTLE_ENDIAN, "2026:01:01 00:00:00", "2026:11:20 14:30:05");

        OffsetDateTime taken = PhotoEvidence.exifTakenAt(jpeg).orElseThrow();

        assertEquals(
                OffsetDateTime.of(2026, 11, 20, 14, 30, 5, 0, ZoneOffset.ofHours(5))
                        .toInstant(),
                taken.toInstant());
    }

    @Test
    void fallsBackToDateTime_BigEndian() {
        byte[] jpeg = jpegWithExif(ByteOrder.BIG_ENDIAN, "2026:05:01 08:00:00", null);

        OffsetDateTime taken = PhotoEvidence.exifTakenAt(jpeg).orElseThrow();

        assertEquals(2026, taken.getYear());
        assertEquals(5, taken.getMonthValue());
        assertEquals(8, taken.getHour());
    }

    @Test
    void noExifOrGarbage_IsEmpty() {
        assertTrue(PhotoEvidence.exifTakenAt(new byte[] {1, 2, 3}).isEmpty());
        assertTrue(PhotoEvidence.exifTakenAt(null).isEmpty());
        assertTrue(PhotoEvidence.exifTakenAt(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9})
                .isEmpty());
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0};
        assertTrue(PhotoEvidence.exifTakenAt(png).isEmpty());
        // truncated EXIF segment must not throw
        byte[] jpeg = jpegWithExif(ByteOrder.LITTLE_ENDIAN, "2026:01:01 00:00:00", "2026:11:20 14:30:05");
        byte[] truncated = java.util.Arrays.copyOf(jpeg, 40);
        assertTrue(PhotoEvidence.exifTakenAt(truncated).isEmpty());
    }

    @Test
    void invalidDate_IsEmpty() {
        byte[] jpeg = jpegWithExif(ByteOrder.LITTLE_ENDIAN, "0000:00:00 00:00:00", "not a date at all!!");
        assertTrue(PhotoEvidence.exifTakenAt(jpeg).isEmpty());
    }

    @Test
    void sha256_IsHex() {
        assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", PhotoEvidence.sha256(new byte[0]));
    }

    @Test
    void suspicious_WhenMissingOrOlderThan24h() {
        OffsetDateTime upload = OffsetDateTime.parse("2026-11-24T10:00:00+05:00");
        assertTrue(PhotoEvidence.isSuspicious(null, upload));
        assertTrue(PhotoEvidence.isSuspicious(upload.minusHours(25), upload));
        assertFalse(PhotoEvidence.isSuspicious(upload.minusHours(23), upload));
        assertFalse(PhotoEvidence.isSuspicious(upload.minusHours(1), null));
    }
}
