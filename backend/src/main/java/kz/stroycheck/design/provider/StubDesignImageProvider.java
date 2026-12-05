package kz.stroycheck.design.provider;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.service.DesignImageNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Local / test provider: returns the source photo with the style written on it. No network, no cost; a small
 * artificial delay lets the UI show the PROCESSING state.
 */
@Component
@RequiredArgsConstructor
public class StubDesignImageProvider implements DesignImageProvider {

    public static final String ID = "stub";
    private static final Pattern STYLE = Pattern.compile("in this photo in (.+?) style\\.");

    private final DesignProperties properties;

    @Override
    public GeneratedImage generate(SourceImage source, String prompt) {
        sleep(properties.getStub().getDelay().toMillis());
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(source.bytes()));
            if (image == null) {
                throw DesignGenerationException.of(DesignFailureCode.INTERNAL, "Stub: the source is not an image");
            }
            BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            try {
                g.drawImage(image, 0, 0, null);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int size = Math.max(18, out.getWidth() / 28);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, size));
                String label = "STUB: " + styleOf(prompt);
                FontMetrics fm = g.getFontMetrics();
                int barHeight = fm.getHeight() + size / 2;
                g.setColor(new Color(0, 0, 0, 150));
                g.fillRect(0, out.getHeight() - barHeight, out.getWidth(), barHeight);
                g.setColor(Color.WHITE);
                g.drawString(label, size / 2, out.getHeight() - barHeight / 2 + fm.getAscent() / 2 - size / 8);
            } finally {
                g.dispose();
            }
            return new GeneratedImage(DesignImageNormalizer.encodeJpeg(out, 0.85f), "image/jpeg");
        } catch (IOException e) {
            throw new DesignGenerationException(DesignFailureCode.INTERNAL, "Stub: cannot draw", false, e);
        }
    }

    static String styleOf(String prompt) {
        Matcher m = STYLE.matcher(prompt == null ? "" : prompt);
        if (m.find()) {
            String style = m.group(1);
            return style.length() > 60 ? style.substring(0, 60) : style;
        }
        return "design";
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public java.time.Duration timeout() {
        return properties.getStub().getDelay();
    }

    @Override
    public String model() {
        return "stub";
    }
}
