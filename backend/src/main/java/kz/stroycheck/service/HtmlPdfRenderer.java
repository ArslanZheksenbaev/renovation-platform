package kz.stroycheck.service;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

/** Thymeleaf template → PDF (OpenHTMLtoPDF) with the Cyrillic Roboto font; used for acts and the journal. */
@Slf4j
@Component
@RequiredArgsConstructor
public class HtmlPdfRenderer {

    private final TemplateEngine templateEngine;

    private File fontFile;

    @PostConstruct
    public void init() {
        try (InputStream is = getClass().getResourceAsStream("/fonts/Roboto-Regular.ttf")) {
            if (is == null) {
                log.warn("Font /fonts/Roboto-Regular.ttf not found, Cyrillic may not render");
                return;
            }
            fontFile = File.createTempFile("Roboto-Regular", ".ttf");
            fontFile.deleteOnExit();
            Files.copy(is, fontFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            log.error("Failed to cache font", e);
        }
    }

    public byte[] render(String template, Context context) {
        String html = templateEngine.process(template, context);
        try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            if (fontFile != null && fontFile.exists()) {
                builder.useFont(fontFile, "Roboto");
            }
            builder.useFastMode();
            builder.withHtmlContent(html, "file:///");
            builder.toStream(os);
            builder.run();
            return os.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("PDF rendering failed for template " + template, e);
        }
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
