package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/** Renders the real contract template (TZ-3, p. 4.7) and checks the text of the PDF. */
class ContractTemplateRenderTest {

    private TemplateContractGenerator generator;
    private Contract contract;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        generator = new TemplateContractGenerator(engine, null, null);
        generator.init();

        contract = Contract.builder()
                .number("SC-2026-000042")
                .revision(3)
                .customerFullName("Иванов Иван")
                .customerIin("900101300123")
                .customerPhone("+77011112233")
                .customerAddress("ул. Абая 1")
                .brigadeFullName("Сейтов Сейткали")
                .brigadeIin("850202400456")
                .brigadePhone("+77019998877")
                .workDescription("Ремонт ванной")
                .workAddress("ул. Абая 1")
                .workCity("Алматы")
                .totalAmount(500_000L)
                .startDate(LocalDate.of(2026, 12, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .penaltyPercent(new BigDecimal("0.50"))
                .status(ContractStatus.PENDING_SIGN)
                .build();
    }

    private String render() throws Exception {
        byte[] pdf = generator.generateContractPdf(contract);
        // -Dcontract.pdf.out=/path/contract writes the PDF and PNG previews of its pages for a visual check
        String out = System.getProperty("contract.pdf.out");
        try (PDDocument doc = PDDocument.load(pdf)) {
            if (out != null) {
                Files.write(Path.of(out + ".pdf"), pdf);
                org.apache.pdfbox.rendering.PDFRenderer renderer = new org.apache.pdfbox.rendering.PDFRenderer(doc);
                for (int i = 0; i < doc.getNumberOfPages(); i++) {
                    javax.imageio.ImageIO.write(
                            renderer.renderImageWithDPI(i, 70), "png", new java.io.File(out + "-" + i + ".png"));
                }
            }
            return new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
        }
    }

    @Test
    void pdfForSigning_hasNumberPenaltyAndNoSignatureMarks() throws Exception {
        String text = render();

        assertTrue(text.contains("SC-2026-000042"), text);
        assertTrue(text.contains("неустойку"), "penalty clause is printed");
        assertTrue(text.contains("0,5"));
        assertTrue(text.contains("Ожидает подписи"));
        assertFalse(text.contains("Подписано SMS-кодом"), "nobody has signed yet (K-10)");
        assertFalse(text.contains("SHA-256"));
    }

    @Test
    void signedCopy_hasSignatureStampsAndDocumentHash() throws Exception {
        contract.setStatus(ContractStatus.FULLY_SIGNED);
        contract.setCustomerSignedAt(OffsetDateTime.parse("2026-11-24T10:15:00+05:00"));
        contract.setBrigadeSignedAt(OffsetDateTime.parse("2026-11-24T11:00:00+05:00"));
        contract.setPdfSha256("a".repeat(64));

        String text = render();

        assertTrue(text.contains("Подписано SMS-кодом"));
        assertTrue(text.contains("***2233"), "masked customer phone");
        assertTrue(text.contains("***8877"), "masked brigade phone");
        assertTrue(text.contains("a".repeat(64)), "SHA-256 of the PDF for signing");
        assertFalse(text.contains("Ожидает подписи"));
    }

    @Test
    void zeroPenalty_clauseOmitted() throws Exception {
        contract.setPenaltyPercent(BigDecimal.ZERO);

        assertFalse(render().contains("неустойку"));
    }
}
