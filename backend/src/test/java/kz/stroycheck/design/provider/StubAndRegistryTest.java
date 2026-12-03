package kz.stroycheck.design.provider;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import javax.imageio.ImageIO;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignPlan;
import org.junit.jupiter.api.Test;

class StubAndRegistryTest {

    private final DesignProperties properties = DesignTestSupport.properties();

    private static byte[] jpeg(int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.GREEN);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    @Test
    void stub_returnsTheSourceSizeWithTheStyleWritten() throws Exception {
        StubDesignImageProvider stub = new StubDesignImageProvider(properties);
        SourceImage source = new SourceImage(jpeg(640, 480), "image/jpeg", 640, 480);

        GeneratedImage result =
                stub.generate(source, "Redesign the living room in this photo in japandi, calm style.\nKeep it.");

        assertEquals("image/jpeg", result.contentType());
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(result.bytes()));
        assertEquals(640, out.getWidth());
        assertEquals(480, out.getHeight());
        // the top-left corner is untouched green, the label bar at the bottom is darker
        int top = out.getRGB(5, 5);
        int bottom = out.getRGB(5, 475);
        assertTrue(((top >> 8) & 0xFF) > 150);
        assertTrue(((bottom >> 8) & 0xFF) < ((top >> 8) & 0xFF));
    }

    @Test
    void stub_styleIsTakenFromThePrompt() {
        assertEquals(
                "scandinavian, bright",
                StubDesignImageProvider.styleOf("Redesign the kitchen in this photo in scandinavian, bright style."));
        assertEquals("design", StubDesignImageProvider.styleOf("something else"));
        assertEquals("design", StubDesignImageProvider.styleOf(null));
    }

    @Test
    void stub_brokenSource_isAnInternalFailure() {
        StubDesignImageProvider stub = new StubDesignImageProvider(properties);

        DesignGenerationException ex = assertThrows(
                DesignGenerationException.class,
                () -> stub.generate(new SourceImage(new byte[] {1, 2}, "image/jpeg", 1, 1), "p"));

        assertEquals(DesignFailureCode.INTERNAL, ex.getFailureCode());
    }

    private DesignImageProviderRegistry registry() {
        return new DesignImageProviderRegistry(
                properties,
                List.of(
                        new StubDesignImageProvider(properties),
                        new GeminiImageProvider(properties),
                        new BflKontextProvider(properties)));
    }

    @Test
    void registry_stubMode_neverReturnsAPaidProvider() {
        properties.setProviderMode(DesignProperties.ProviderMode.STUB);

        assertEquals("stub", registry().forPlan(DesignPlan.FREE).id());
        assertEquals("stub", registry().forPlan(DesignPlan.PRO).id());
    }

    @Test
    void registry_isStubByDefault() {
        assertEquals(DesignProperties.ProviderMode.STUB, new DesignProperties().getProviderMode());
    }

    @Test
    void registry_realMode_choosesByPlan() {
        properties.setProviderMode(DesignProperties.ProviderMode.REAL);

        assertEquals("gemini", registry().forPlan(DesignPlan.FREE).id());
        assertEquals("bfl-kontext-pro", registry().forPlan(DesignPlan.PRO).id());
    }

    @Test
    void registry_realMode_unknownProviderId_fails() {
        properties.setProviderMode(DesignProperties.ProviderMode.REAL);
        properties.getProviders().setPro("does-not-exist");

        assertThrows(IllegalStateException.class, () -> registry().forPlan(DesignPlan.PRO));
    }

    @Test
    void generatedImage_extensionByContentType() {
        assertEquals("jpg", new GeneratedImage(new byte[0], "image/jpeg").extension());
        assertEquals("png", new GeneratedImage(new byte[0], "image/png").extension());
        assertEquals("webp", new GeneratedImage(new byte[0], "image/webp").extension());
        assertEquals("jpg", new GeneratedImage(new byte[0], null).extension());
    }
}
