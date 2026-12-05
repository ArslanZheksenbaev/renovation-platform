package kz.stroycheck.design.service;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Set;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Prepares the uploaded photo before it is stored or sent to a provider (TZ-9, p. 4.3): EXIF orientation is
 * applied, all metadata (GPS of the apartment!) is dropped by re-encoding, the long side is reduced to 2048 px,
 * the result is a JPEG. WebP is read by the TwelveMonkeys plugin.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DesignImageNormalizer {

    static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private final DesignProperties properties;

    /** The normalized image: JPEG bytes and its size. */
    public record Normalized(byte[] bytes, int width, int height) {}

    /**
     * @throws BusinessException DESIGN_003 when the file is too large, is not an image or is too small
     */
    public Normalized normalize(byte[] data, String contentType) {
        DesignProperties.Photo limits = properties.getPhoto();
        if (data == null || data.length == 0) {
            throw DesignInvalidInput.photo("unreadable", "The photo is empty");
        }
        if (data.length > limits.getMaxBytes()) {
            throw DesignInvalidInput.photo(
                    "size", "The photo is larger than " + limits.getMaxBytes() / (1024 * 1024) + " MB");
        }
        if (contentType == null || !ALLOWED_TYPES.contains(contentType.toLowerCase())) {
            throw DesignInvalidInput.photo("type", "The photo must be JPEG, PNG or WebP");
        }

        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw DesignInvalidInput.photo("unreadable", "The file is not a supported image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > limits.getMaxPixels()) {
                    throw DesignInvalidInput.photo("resolution", "The photo has too many pixels");
                }
                if (Math.min(width, height) < limits.getMinShortSide()) {
                    throw DesignInvalidInput.photo(
                            "resolution",
                            "The short side of the photo must be at least " + limits.getMinShortSide() + " px");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                // huge photos: decode with a step, the rest is done by the resize below (the result stays >= max side)
                int step = Math.max(1, Math.max(width, height) / limits.getMaxLongSide());
                if (step > 1) {
                    param.setSourceSubsampling(step, step, 0, 0);
                }
                BufferedImage image = reader.read(0, param);
                image = applyOrientation(image, readOrientation(data));
                image = scaleDown(image, limits.getMaxLongSide());
                return new Normalized(encodeJpeg(image, limits.getJpegQuality()), image.getWidth(), image.getHeight());
            } finally {
                reader.dispose();
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            log.warn("The photo cannot be processed: {}", e.getClass().getSimpleName());
            throw DesignInvalidInput.photo("unreadable", "The file is not a supported image");
        }
    }

    /** Width and height of an already normalized image (for providers that need the aspect ratio). */
    public int[] readSize(byte[] data) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IllegalStateException("Not an image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                return new int[] {reader.getWidth(0), reader.getHeight(0)};
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the image size", e);
        }
    }

    /** EXIF Orientation (1-8); 1 when the tag is missing or the metadata cannot be read. */
    static int readOrientation(byte[] data) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(data));
            ExifIFD0Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (directory != null && directory.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                int value = directory.getInt(ExifIFD0Directory.TAG_ORIENTATION);
                return value >= 1 && value <= 8 ? value : 1;
            }
        } catch (Exception e) {
            // PNG/WebP without EXIF or a broken block: no rotation
        }
        return 1;
    }

    static BufferedImage applyOrientation(BufferedImage src, int orientation) {
        if (orientation <= 1 || orientation > 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        // AffineTransform(m00, m10, m01, m11, m02, m12): x' = m00*x + m01*y + m02, y' = m10*x + m11*y + m12
        AffineTransform t =
                switch (orientation) {
                    case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
                    case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
                    case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
                    case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
                    case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
                    case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
                    default -> new AffineTransform(0, -1, 1, 0, 0, w);
                };
        BufferedImage dst = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, dst.getWidth(), dst.getHeight());
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    static BufferedImage scaleDown(BufferedImage src, int maxLongSide) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longSide = Math.max(w, h);
        if (longSide <= maxLongSide && src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        double scale = longSide > maxLongSide ? (double) maxLongSide / longSide : 1.0;
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        BufferedImage dst = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(Color.WHITE); // transparent PNG: flatten on white
            g.fillRect(0, 0, nw, nh);
            g.drawImage(src, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    public static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
                writer.setOutput(ios);
                // the metadata argument is null: nothing from the original (EXIF, GPS, thumbnails) is carried over
                writer.write(null, new IIOImage(image, null, null), param);
            }
            return out.toByteArray();
        } finally {
            writer.dispose();
        }
    }
}
