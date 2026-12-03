package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import kz.stroycheck.entity.AcceptanceMethod;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/** Renders the real act and journal templates (TZ-3, sections 6-7) and checks the PDF text. */
class DocumentTemplatesRenderTest {

    private HtmlPdfRenderer renderer;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        renderer = new HtmlPdfRenderer(engine);
        renderer.init();
    }

    private MilestoneActService.ActView act(boolean partial) {
        return new MilestoneActService.ActView(
                "SC-2026-000042-2",
                "24.11.2026",
                "SC-2026-000042",
                "15.11.2026 11:00",
                "Ремонт ванной",
                "Алматы, ул. Абая 1",
                "Иванов Иван",
                "900101300123",
                "ИП Сейтов (Сейтов Сейткали)",
                "850202400456",
                2,
                "Плитка",
                null,
                "01.12.2026",
                "21.11.2026 18:00",
                "23.11.2026 10:00",
                "150 000 ₸",
                partial ? "120 000 ₸" : "150 000 ₸",
                partial,
                partial ? "Решение по спору № ABCDEF12 от 23.11.2026 10:00: этап принят с уменьшенной суммой" : null,
                List.of(new MilestoneActService.CriterionView("Швы ровные", true, "выполнен", null)),
                1,
                List.of(new MilestoneActService.PhotoView(
                        null, "Швы ровные", null, "21.11.2026 17:50", "f".repeat(64), "нет даты съёмки (EXIF)")),
                partial ? AcceptanceMethod.DISPUTE : AcceptanceMethod.MANUAL,
                partial ? "Решением администратора платформы по спору" : "Заказчиком в приложении StroyCheck KZ",
                List.of(new MilestoneActService.SignatureView(
                        "Заказчик", "15.11.2026 10:15", "***2233", "a".repeat(64))),
                "a".repeat(64));
    }

    private String render(String template, Context ctx, String previewName) throws Exception {
        byte[] pdf = renderer.render(template, ctx);
        String out = System.getProperty("documents.pdf.out");
        try (PDDocument doc = PDDocument.load(pdf)) {
            if (out != null) {
                Files.write(Path.of(out, previewName + ".pdf"), pdf);
                org.apache.pdfbox.rendering.PDFRenderer r = new org.apache.pdfbox.rendering.PDFRenderer(doc);
                for (int i = 0; i < doc.getNumberOfPages(); i++) {
                    javax.imageio.ImageIO.write(
                            r.renderImageWithDPI(i, 70),
                            "png",
                            Path.of(out, previewName + "-" + i + ".png").toFile());
                }
            }
            return new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
        }
    }

    @Test
    void act_manual() throws Exception {
        Context ctx = new Context(new Locale("ru"));
        ctx.setVariable("act", act(false));

        String text = render("milestone_act", ctx, "act-manual");

        assertTrue(text.contains("SC-2026-000042-2"));
        assertTrue(text.contains("Швы ровные"));
        assertTrue(text.contains("превью недоступно"));
        assertTrue(text.contains("нет даты съёмки"));
        assertTrue(text.contains("***2233"));
        assertTrue(text.replace(" ", "").contains("a".repeat(64)), "SHA-256 of the signed contract is printed");
        assertTrue(text.replace(" ", "").contains("f".repeat(64)), "SHA-256 of the photo is printed");
        assertFalse(text.contains("изменена решением по спору"));
    }

    @Test
    void act_partial_showsBothAmounts() throws Exception {
        Context ctx = new Context(new Locale("ru"));
        ctx.setVariable("act", act(true));

        String text = render("milestone_act", ctx, "act-partial");

        assertTrue(text.contains("120 000"));
        assertTrue(text.contains("изменена решением по спору"));
        assertTrue(text.contains("ABCDEF12"));
    }

    @Test
    void journal() throws Exception {
        Context ctx = new Context(new Locale("ru"));
        ctx.setVariable("orderTitle", "Ремонт ванной");
        ctx.setVariable("contractNumber", "SC-2026-000042");
        ctx.setVariable("generatedAt", "24.11.2026 10:00");
        ctx.setVariable(
                "events",
                List.of(new DocumentPackageService.JournalRow(
                        "23.11.2026 10:00", "2. Плитка", "Заказчик", "Этап принят", "")));
        ctx.setVariable(
                "contractRows",
                List.of(new DocumentPackageService.JournalRow(
                        "14.11.2026 10:00",
                        "ред. 2",
                        "Бригада",
                        "Договор изменён",
                        "дата окончания: «2026-12-01» -> «2026-12-20»")));

        String text = render("order_journal", ctx, "journal");

        assertTrue(text.contains("Этап принят"));
        assertTrue(text.contains("Договор изменён"));
        assertTrue(text.contains("2026-12-20"));
    }
}
