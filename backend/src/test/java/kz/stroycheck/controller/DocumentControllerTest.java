package kz.stroycheck.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.OutputStream;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.MilestoneActDto;
import kz.stroycheck.entity.AcceptanceMethod;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.DocumentPackageService;
import kz.stroycheck.service.MilestoneActService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = DocumentController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class DocumentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private MilestoneActService actService;

    @MockBean
    private DocumentPackageService packageService;

    @MockBean
    private SecurityUtils securityUtils;

    @MockBean
    private kz.stroycheck.security.JwtService jwtService;

    @MockBean
    private kz.stroycheck.security.JwtAuthFilter jwtAuthFilter;

    private final UUID userId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(securityUtils.getCurrentUserId()).thenReturn(userId);
    }

    @Test
    void listActs() throws Exception {
        when(actService.listForOrder(orderId, userId))
                .thenReturn(List.of(new MilestoneActDto(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "Плитка",
                        "SC-2026-000042-1",
                        AcceptanceMethod.AUTO,
                        "h",
                        OffsetDateTime.now())));

        mockMvc.perform(get("/api/v1/orders/{orderId}/documents/acts", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].number").value("SC-2026-000042-1"))
                .andExpect(jsonPath("$.data[0].acceptanceMethod").value("AUTO"));
    }

    @Test
    void actPdf_generating_202() throws Exception {
        UUID milestoneId = UUID.randomUUID();
        when(actService.getPdfUrl(orderId, milestoneId, userId))
                .thenThrow(new BusinessException(ErrorCode.ACT_GENERATING));

        mockMvc.perform(get("/api/v1/orders/{orderId}/documents/acts/{m}/pdf", orderId, milestoneId))
                .andExpect(status().isAccepted());
    }

    @Test
    void zip_streamsArchive() throws Exception {
        DocumentPackageService.DocumentPackage pkg =
                new DocumentPackageService.DocumentPackage("stroycheck-SC-2026-000042.zip", "T", "SC", List.of());
        when(packageService.prepare(orderId, userId)).thenReturn(pkg);
        doAnswer(i -> {
                    ((OutputStream) i.getArgument(1)).write(new byte[] {'P', 'K'});
                    return null;
                })
                .when(packageService)
                .write(eq(pkg), any(OutputStream.class));

        mockMvc.perform(get("/api/v1/orders/{orderId}/documents.zip", orderId))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"))
                .andExpect(header().string(
                                "Content-Disposition",
                                org.hamcrest.Matchers.containsString("stroycheck-SC-2026-000042.zip")))
                .andExpect(content().bytes(new byte[] {'P', 'K'}));
    }

    @Test
    void zip_notSigned_returnsJsonError() throws Exception {
        when(packageService.prepare(orderId, userId)).thenThrow(new BusinessException(ErrorCode.CONTRACT_NOT_SIGNED));

        mockMvc.perform(get("/api/v1/orders/{orderId}/documents.zip", orderId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTRACT_012"));
    }

    @Test
    void zip_rateLimited_429() throws Exception {
        when(packageService.prepare(orderId, userId))
                .thenThrow(new BusinessException(ErrorCode.DOCUMENTS_RATE_LIMITED));

        mockMvc.perform(get("/api/v1/orders/{orderId}/documents.zip", orderId)).andExpect(status().isTooManyRequests());
    }
}
