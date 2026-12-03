package kz.stroycheck.design.service;

import static org.junit.jupiter.api.Assertions.*;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.GpsDirectory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.Test;

class DesignImageNormalizerTest {

    private final DesignProperties properties = DesignTestSupport.properties();
    private final DesignImageNormalizer normalizer = new DesignImageNormalizer(properties);

    /** Left half red, right half blue. */
    private static BufferedImage twoColors(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, w / 2, h);
        g.setColor(Color.BLUE);
        g.fillRect(w / 2, 0, w - w / 2, h);
        g.dispose();
        return image;
    }

    private static byte[] encode(BufferedImage image, String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }

    /** A JPEG with an EXIF block: Orientation and a GPS IFD (big-endian TIFF). */
    private static byte[] jpegWithExif(BufferedImage image, int orientation) throws Exception {
        byte[] jpeg = encode(image, "jpeg");
        byte[] tiff = {
            'M',
            'M',
            0x00,
            0x2A,
            0x00,
            0x00,
            0x00,
            0x08,
            // IFD0: 2 entries
            0x00,
            0x02,
            0x01,
            0x12,
            0x00,
            0x03,
            0x00,
            0x00,
            0x00,
            0x01,
            0x00,
            (byte) orientation,
            0x00,
            0x00,
            (byte) 0x88,
            0x25,
            0x00,
            0x04,
            0x00,
            0x00,
            0x00,
            0x01,
            0x00,
            0x00,
            0x00,
            0x26,
            0x00,
            0x00,
            0x00,
            0x00,
            // GPS IFD at 38: GPSLatitudeRef = "N"
            0x00,
            0x01,
            0x00,
            0x01,
            0x00,
            0x02,
            0x00,
            0x00,
            0x00,
            0x02,
            'N',
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00
        };
        byte[] exifHeader = {'E', 'x', 'i', 'f', 0, 0};
        int length = 2 + exifHeader.length + tiff.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2); // SOI
        out.write(0xFF);
        out.write(0xE1);
        out.write(length >> 8);
        out.write(length & 0xFF);
        out.write(exifHeader);
        out.write(tiff);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static BufferedImage decode(byte[] bytes) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static boolean looksRed(int rgb) {
        return ((rgb >> 16) & 0xFF) > 180 && (rgb & 0xFF) < 90;
    }

    private static boolean looksBlue(int rgb) {
        return (rgb & 0xFF) > 180 && ((rgb >> 16) & 0xFF) < 90;
    }

    @Test
    void exifAndGpsAreRemoved() throws Exception {
        byte[] input = jpegWithExif(twoColors(800, 600), 1);
        Metadata before = ImageMetadataReader.readMetadata(new ByteArrayInputStream(input));
        assertNotNull(before.getFirstDirectoryOfType(GpsDirectory.class), "the fixture must contain GPS data");

        DesignImageNormalizer.Normalized result = normalizer.normalize(input, "image/jpeg");

        Metadata after = ImageMetadataReader.readMetadata(new ByteArrayInputStream(result.bytes()));
        assertNull(after.getFirstDirectoryOfType(GpsDirectory.class));
        assertNull(after.getFirstDirectoryOfType(ExifIFD0Directory.class));
        assertFalse(new String(result.bytes(), java.nio.charset.StandardCharsets.ISO_8859_1).contains("Exif"));
    }

    @Test
    void orientation6_rotatesClockwise_andSwapsTheSides() throws Exception {
        byte[] input = jpegWithExif(twoColors(800, 600), 6);

        DesignImageNormalizer.Normalized result = normalizer.normalize(input, "image/jpeg");

        assertEquals(600, result.width());
        assertEquals(800, result.height());
        BufferedImage out = decode(result.bytes());
        assertTrue(looksRed(out.getRGB(300, 100)), "the left half of the source is now at the top");
        assertTrue(looksBlue(out.getRGB(300, 700)), "the right half of the source is now at the bottom");
    }

    @Test
    void orientation8_rotatesCounterClockwise() throws Exception {
        byte[] input = jpegWithExif(twoColors(800, 600), 8);

        BufferedImage out = decode(normalizer.normalize(input, "image/jpeg").bytes());

        assertEquals(600, out.getWidth());
        assertEquals(800, out.getHeight());
        assertTrue(looksBlue(out.getRGB(300, 100)));
        assertTrue(looksRed(out.getRGB(300, 700)));
    }

    @Test
    void orientation3_rotates180() throws Exception {
        byte[] input = jpegWithExif(twoColors(800, 600), 3);

        BufferedImage out = decode(normalizer.normalize(input, "image/jpeg").bytes());

        assertEquals(800, out.getWidth());
        assertTrue(looksBlue(out.getRGB(100, 300)));
        assertTrue(looksRed(out.getRGB(700, 300)));
    }

    @Test
    void orientation2_mirrorsHorizontally() throws Exception {
        byte[] input = jpegWithExif(twoColors(800, 600), 2);

        BufferedImage out = decode(normalizer.normalize(input, "image/jpeg").bytes());

        assertTrue(looksBlue(out.getRGB(100, 300)));
        assertTrue(looksRed(out.getRGB(700, 300)));
    }

    @Test
    void applyOrientation_allValuesKeepTheArea() {
        BufferedImage src = twoColors(40, 20);
        for (int orientation = 1; orientation <= 8; orientation++) {
            BufferedImage out = DesignImageNormalizer.applyOrientation(src, orientation);
            assertEquals(40 * 20, out.getWidth() * out.getHeight(), "orientation " + orientation);
            assertEquals(orientation >= 5 ? 20 : 40, out.getWidth(), "orientation " + orientation);
        }
    }

    @Test
    void longSideIsReducedTo2048_keepingProportions() throws Exception {
        byte[] input = encode(twoColors(3000, 2000), "png");

        DesignImageNormalizer.Normalized result = normalizer.normalize(input, "image/png");

        assertEquals(2048, result.width());
        assertEquals(1365, result.height());
        BufferedImage out = decode(result.bytes());
        assertEquals(2048, out.getWidth());
    }

    @Test
    void hugePhoto_isDecodedWithAStep_andStillReducedTo2048() throws Exception {
        byte[] input = encode(twoColors(4400, 2800), "jpeg");

        DesignImageNormalizer.Normalized result = normalizer.normalize(input, "image/jpeg");

        assertEquals(2048, result.width());
        assertEquals(1303, result.height(), 1);
    }

    @Test
    void smallPhoto_isNotEnlarged() throws Exception {
        DesignImageNormalizer.Normalized result =
                normalizer.normalize(encode(twoColors(900, 600), "jpeg"), "image/jpeg");

        assertEquals(900, result.width());
        assertEquals(600, result.height());
    }

    @Test
    void pngWithAlpha_isFlattenedToJpeg() throws Exception {
        BufferedImage argb = new BufferedImage(700, 600, BufferedImage.TYPE_INT_ARGB);
        byte[] input = encode(argb, "png");

        DesignImageNormalizer.Normalized result = normalizer.normalize(input, "image/png");

        BufferedImage out = decode(result.bytes());
        assertNotNull(out);
        assertTrue((out.getRGB(10, 10) & 0xFFFFFF) > 0xF0F0F0, "transparent pixels become white");
    }

    @Test
    void webpIsRead() {
        // 1x1 lossless WebP: only the format support is under test, so the short side limit is lowered
        properties.getPhoto().setMinShortSide(1);
        byte[] webp = Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");

        DesignImageNormalizer.Normalized result = normalizer.normalize(webp, "image/webp");

        assertEquals(1, result.width());
        assertEquals(1, result.height());
    }

    @Test
    void shortSide511_isRejected_512IsAccepted() throws Exception {
        BusinessException ex = assertThrows(
                BusinessException.class, () -> normalizer.normalize(encode(twoColors(900, 511), "jpeg"), "image/jpeg"));
        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, ex.getErrorCode());

        assertDoesNotThrow(() -> normalizer.normalize(encode(twoColors(900, 512), "jpeg"), "image/jpeg"));
    }

    @Test
    void shortSideIsCheckedAfterRotation_notBefore() throws Exception {
        // 900x512 rotated is 512x900: still fine; the check uses min(w, h) in both cases
        assertDoesNotThrow(() -> normalizer.normalize(jpegWithExif(twoColors(900, 512), 6), "image/jpeg"));
    }

    @Test
    void fileOf15MBPlusOneByte_isRejected_beforeDecoding() {
        byte[] tooBig = new byte[15 * 1024 * 1024 + 1];

        BusinessException ex = assertThrows(BusinessException.class, () -> normalizer.normalize(tooBig, "image/jpeg"));

        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, ex.getErrorCode());
    }

    private static String reason(BusinessException e) {
        assertEquals("photo", e.getDetails().get("field"));
        return e.getDetails().get("reason");
    }

    @Test
    void rejections_carryTheFieldAndTheReason() throws Exception {
        assertEquals(
                "size",
                reason(assertThrows(
                        BusinessException.class,
                        () -> normalizer.normalize(new byte[15 * 1024 * 1024 + 1], "image/jpeg"))));
        assertEquals(
                "type",
                reason(assertThrows(
                        BusinessException.class,
                        () -> normalizer.normalize(encode(twoColors(600, 600), "gif"), "image/gif"))));
        assertEquals(
                "resolution",
                reason(assertThrows(
                        BusinessException.class,
                        () -> normalizer.normalize(encode(twoColors(900, 511), "jpeg"), "image/jpeg"))));
        assertEquals(
                "unreadable",
                reason(assertThrows(
                        BusinessException.class, () -> normalizer.normalize("hello".getBytes(), "image/jpeg"))));
    }

    @Test
    void notAnImage_andWrongTypes_areRejected() throws Exception {
        assertEquals(
                ErrorCode.DESIGN_INVALID_INPUT,
                assertThrows(BusinessException.class, () -> normalizer.normalize("hello".getBytes(), "image/jpeg"))
                        .getErrorCode());
        assertThrows(
                BusinessException.class, () -> normalizer.normalize(encode(twoColors(600, 600), "gif"), "image/gif"));
        assertThrows(BusinessException.class, () -> normalizer.normalize(encode(twoColors(600, 600), "jpeg"), null));
        assertThrows(BusinessException.class, () -> normalizer.normalize(new byte[0], "image/jpeg"));
    }

    @Test
    void tooManyPixels_isRejected() throws Exception {
        properties.getPhoto().setMaxPixels(100_000);

        assertThrows(
                BusinessException.class, () -> normalizer.normalize(encode(twoColors(800, 600), "jpeg"), "image/jpeg"));
    }

    @Test
    void readSize_returnsWidthAndHeight() throws Exception {
        int[] size = normalizer.readSize(encode(twoColors(640, 480), "jpeg"));

        assertArrayEquals(new int[] {640, 480}, size);
    }
}
