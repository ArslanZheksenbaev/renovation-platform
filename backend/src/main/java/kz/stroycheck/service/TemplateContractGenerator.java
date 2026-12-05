package kz.stroycheck.service;

import com.ibm.icu.text.RuleBasedNumberFormat;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import kz.stroycheck.entity.Contract;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateContractGenerator implements ContractGenerator {

    private final TemplateEngine templateEngine;
    private final kz.stroycheck.config.PaymentProperties paymentProperties;
    private final CriteriaService criteriaService;

    /** Milestone with its acceptance criteria, as printed into the contract. */
    public record ContractStage(String title, Long amount, String amountFmt, java.util.List<String> criteria) {}

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private File cachedFontFile;

    @PostConstruct
    public void init() {
        try (InputStream is = getClass().getResourceAsStream("/fonts/Roboto-Regular.ttf")) {
            if (is != null) {
                cachedFontFile = File.createTempFile("Roboto-Regular", ".ttf");
                cachedFontFile.deleteOnExit();
                java.nio.file.Files.copy(
                        is, cachedFontFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                log.info("Шрифт успешно кэширован во временный файл: {}", cachedFontFile.getAbsolutePath());
            } else {
                log.warn("Font /fonts/Roboto-Regular.ttf not found in classpath.");
            }
        } catch (Exception e) {
            log.error("Failed to cache font", e);
        }
    }

    @Override
    public byte[] generateContractPdf(Contract contract) {
        Context context = new Context();
        context.setVariable("contract", contract);
        context.setVariable(
                "paymentAutoConfirmDays",
                paymentProperties != null
                        ? paymentProperties.getAutoConfirm().getAfter().toDays()
                        : 7L);

        // Format dates
        context.setVariable(
                "startDateFmt",
                contract.getStartDate() != null ? contract.getStartDate().format(DATE_FORMAT) : "");
        context.setVariable(
                "endDateFmt",
                contract.getEndDate() != null ? contract.getEndDate().format(DATE_FORMAT) : "");

        // Format amount
        if (contract.getTotalAmount() != null) {
            NumberFormat nf = NumberFormat.getNumberInstance(new Locale("ru", "KZ"));
            context.setVariable("totalAmountFmt", nf.format(contract.getTotalAmount()));

            RuleBasedNumberFormat rbnfRu = new RuleBasedNumberFormat(new Locale("ru"), RuleBasedNumberFormat.SPELLOUT);
            context.setVariable("amountInWordsRu", rbnfRu.format(contract.getTotalAmount()));

            try {
                RuleBasedNumberFormat rbnfKk =
                        new RuleBasedNumberFormat(new Locale("kk"), RuleBasedNumberFormat.SPELLOUT);
                context.setVariable("amountInWordsKz", rbnfKk.format(contract.getTotalAmount()));
            } catch (Exception e) {
                // Fallback if 'kk' ruleset is missing
                context.setVariable("amountInWordsKz", context.getVariable("amountInWordsRu"));
            }
        }

        context.setVariable("stages", buildStages(contract));
        context.setVariable(
                "penaltyPercentFmt",
                contract.getPenaltyPercent() != null
                                && contract.getPenaltyPercent().signum() > 0
                        ? contract.getPenaltyPercent()
                                .stripTrailingZeros()
                                .toPlainString()
                                .replace('.', ',')
                        : null);
        context.setVariable("signedCopy", contract.getStatus() == kz.stroycheck.entity.ContractStatus.FULLY_SIGNED);
        context.setVariable("customerPhoneMasked", maskPhone(contract.getCustomerPhone()));
        context.setVariable("brigadePhoneMasked", maskPhone(contract.getBrigadePhone()));

        String html = templateEngine.process("contract_template", context);

        try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();

            // Add custom font for Cyrillic support
            if (cachedFontFile != null && cachedFontFile.exists()) {
                builder.useFont(cachedFontFile, "Roboto");
            } else {
                log.warn("Cached Roboto font not found, falling back to default. Cyrillic might not render correctly.");
            }

            builder.useFastMode();
            builder.withHtmlContent(html, "file:///");
            builder.toStream(os);
            builder.run();

            return os.toByteArray();
        } catch (Exception e) {
            log.error("Failed to generate PDF", e);
            throw new RuntimeException("PDF Generation failed", e);
        }
    }

    /** Milestones with their ACTIVE acceptance criteria (TZ-2: criteria are part of the contract). */
    java.util.List<ContractStage> buildStages(Contract contract) {
        if (criteriaService == null || contract.getOrder() == null) {
            return java.util.List.of();
        }
        java.util.Map<java.util.UUID, ContractStage> stages = new java.util.LinkedHashMap<>();
        for (kz.stroycheck.entity.MilestoneCriterion c :
                criteriaService.getActiveCriteriaForOrder(contract.getOrder().getId())) {
            kz.stroycheck.entity.Milestone m = c.getMilestone();
            stages.computeIfAbsent(
                            m.getId(),
                            id -> new ContractStage(
                                    m.getTitle(),
                                    m.getAmount(),
                                    formatAmount(m.getAmount()),
                                    new java.util.ArrayList<>()))
                    .criteria()
                    .add(c.getText() + (c.isPhotoRequired() ? " (с фото)" : ""));
        }
        return new java.util.ArrayList<>(stages.values());
    }

    private static String formatAmount(Long amount) {
        return amount == null
                ? ""
                : NumberFormat.getNumberInstance(new Locale("ru", "KZ")).format(amount);
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 4) return "****";
        return "***" + phone.substring(phone.length() - 4);
    }
}
