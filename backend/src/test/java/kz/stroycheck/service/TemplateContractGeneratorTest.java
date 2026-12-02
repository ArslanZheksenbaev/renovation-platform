package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import kz.stroycheck.entity.Contract;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@ExtendWith(MockitoExtension.class)
class TemplateContractGeneratorTest {

    @Mock
    private TemplateEngine templateEngine;

    @Mock
    private CriteriaService criteriaService;

    @InjectMocks
    private TemplateContractGenerator generator;

    private Contract testContract;

    @BeforeEach
    void setUp() {
        testContract = Contract.builder()
                .totalAmount(1000000L)
                .startDate(LocalDate.of(2023, 1, 1))
                .endDate(LocalDate.of(2023, 12, 31))
                .build();
    }

    @Test
    void generateContractPdf_Success() {
        // Arrange
        String mockHtml = "<html><body>Test</body></html>";

        // We capture the Context to verify that variables are correctly mapped
        ArgumentCaptor<Context> contextCaptor = ArgumentCaptor.forClass(Context.class);
        when(templateEngine.process(eq("contract_template"), contextCaptor.capture()))
                .thenReturn(mockHtml);

        // Act
        byte[] pdfBytes = generator.generateContractPdf(testContract);

        // Assert
        assertNotNull(pdfBytes);
        assertTrue(pdfBytes.length > 0);

        Context capturedContext = contextCaptor.getValue();
        assertEquals(testContract, capturedContext.getVariable("contract"));
        assertEquals("01.01.2023", capturedContext.getVariable("startDateFmt"));
        assertEquals("31.12.2023", capturedContext.getVariable("endDateFmt"));
        assertNotNull(capturedContext.getVariable("totalAmountFmt"));
        assertNotNull(capturedContext.getVariable("amountInWordsRu"));
        assertNotNull(capturedContext.getVariable("amountInWordsKz"));
    }

    @Test
    void buildStages_GroupsCriteriaByMilestone() {
        kz.stroycheck.entity.Order order = kz.stroycheck.entity.Order.builder().build();
        order.setId(java.util.UUID.randomUUID());
        testContract.setOrder(order);
        kz.stroycheck.entity.Milestone m1 = kz.stroycheck.entity.Milestone.builder()
                .title("Стяжка")
                .amount(100L)
                .build();
        m1.setId(java.util.UUID.randomUUID());
        kz.stroycheck.entity.Milestone m2 = kz.stroycheck.entity.Milestone.builder()
                .title("Плитка")
                .amount(200L)
                .build();
        m2.setId(java.util.UUID.randomUUID());
        when(criteriaService.getActiveCriteriaForOrder(order.getId()))
                .thenReturn(java.util.List.of(
                        kz.stroycheck.entity.MilestoneCriterion.builder()
                                .milestone(m1)
                                .text("Ровно")
                                .photoRequired(true)
                                .build(),
                        kz.stroycheck.entity.MilestoneCriterion.builder()
                                .milestone(m1)
                                .text("Сухо")
                                .build(),
                        kz.stroycheck.entity.MilestoneCriterion.builder()
                                .milestone(m2)
                                .text("Швы")
                                .build()));

        var stages = generator.buildStages(testContract);

        assertEquals(2, stages.size());
        assertEquals("Стяжка", stages.get(0).title());
        assertEquals(java.util.List.of("Ровно (с фото)", "Сухо"), stages.get(0).criteria());
        assertEquals(java.util.List.of("Швы"), stages.get(1).criteria());
    }

    @Test
    void buildStages_WithoutOrder_IsEmpty() {
        assertTrue(generator.buildStages(testContract).isEmpty());
    }
}
