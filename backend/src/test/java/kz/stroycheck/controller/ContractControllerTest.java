package kz.stroycheck.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.ApproveContractRequest;
import kz.stroycheck.dto.ContractChangeDto;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.dto.ReopenContractRequest;
import kz.stroycheck.dto.SignContractRequest;
import kz.stroycheck.dto.UpdateContractRequest;
import kz.stroycheck.entity.ContractChangeAction;
import kz.stroycheck.entity.ContractParty;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.ContractHistoryService;
import kz.stroycheck.service.ContractService;
import kz.stroycheck.service.ContractSigningService;
import kz.stroycheck.service.ContractWorkflowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ContractController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class ContractControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ContractService contractService;

    @MockBean
    private ContractSigningService contractSigningService;

    @MockBean
    private ContractWorkflowService contractWorkflowService;

    @MockBean
    private ContractHistoryService contractHistoryService;

    @MockBean
    private SecurityUtils securityUtils;

    @MockBean
    private kz.stroycheck.security.JwtService jwtService;

    @MockBean
    private kz.stroycheck.security.JwtAuthFilter jwtAuthFilter;

    private UUID userId;
    private UUID orderId;
    private UUID contractId;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        orderId = UUID.randomUUID();
        contractId = UUID.randomUUID();
        when(securityUtils.getCurrentUserId()).thenReturn(userId);
    }

    private ContractDto dummyContractDto(ContractStatus status) {
        return new ContractDto(
                contractId,
                orderId,
                "SC-2026-000001",
                1,
                "CName",
                "CIin",
                "CPhone",
                "CAddr",
                "BName",
                "BIin",
                "BPhone",
                "BCompany",
                "Work desc",
                "Work addr",
                "Work city",
                100_000L,
                LocalDate.now(),
                LocalDate.now().plusDays(30),
                12,
                BigDecimal.valueOf(0.5),
                null,
                status,
                false,
                false,
                null,
                null,
                false,
                null,
                null,
                OffsetDateTime.now());
    }

    @Test
    void createDraftContract_ShouldReturnCreated() throws Exception {
        ContractDto mockDto = dummyContractDto(ContractStatus.PENDING_FILLING);
        when(contractService.createDraftContract(orderId, userId)).thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders/{orderId}/contracts", orderId).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(contractId.toString()));

        verify(contractService).createDraftContract(orderId, userId);
    }

    @Test
    void updateContract_ShouldReturnOk() throws Exception {
        UpdateContractRequest request = new UpdateContractRequest(
                1,
                "сдвигаем сроки",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                LocalDate.now().plusDays(40),
                null,
                null,
                null);
        when(contractWorkflowService.update(eq(orderId), eq(contractId), eq(userId), any(UpdateContractRequest.class)))
                .thenReturn(dummyContractDto(ContractStatus.PENDING_FILLING));

        mockMvc.perform(patch("/api/v1/orders/{orderId}/contracts/{contractId}", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.number").value("SC-2026-000001"))
                .andExpect(jsonPath("$.data.customerApproved").value(false));
    }

    @Test
    void updateContract_WithoutBaseRevision_ShouldReturnBadRequest() throws Exception {
        mockMvc.perform(patch("/api/v1/orders/{orderId}/contracts/{contractId}", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workCity\":\"Астана\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateContract_InvalidIin_ShouldReturnBadRequest() throws Exception {
        mockMvc.perform(patch("/api/v1/orders/{orderId}/contracts/{contractId}", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRevision\":1,\"customerIin\":\"123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approveContract_ShouldReturnOk() throws Exception {
        when(contractWorkflowService.approve(orderId, contractId, userId, 3))
                .thenReturn(dummyContractDto(ContractStatus.READY_FOR_GENERATION));

        mockMvc.perform(post("/api/v1/orders/{orderId}/contracts/{contractId}/approve", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApproveContractRequest(3))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READY_FOR_GENERATION"));
    }

    @Test
    void reopenContract_ShouldReturnOk() throws Exception {
        when(contractWorkflowService.reopen(orderId, contractId, userId, "неверный адрес"))
                .thenReturn(dummyContractDto(ContractStatus.PENDING_FILLING));

        mockMvc.perform(post("/api/v1/orders/{orderId}/contracts/{contractId}/reopen", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReopenContractRequest("неверный адрес"))))
                .andExpect(status().isOk());
    }

    @Test
    void reopenContract_WithoutReason_ShouldReturnBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/orders/{orderId}/contracts/{contractId}/reopen", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getChanges_ShouldReturnHistory() throws Exception {
        when(contractHistoryService.list(orderId, contractId, userId))
                .thenReturn(List.of(new ContractChangeDto(
                        UUID.randomUUID(),
                        2,
                        userId,
                        ContractParty.BRIGADE,
                        ContractChangeAction.EDITED,
                        List.of(Map.of("field", "endDate", "oldValue", "2026-12-01", "newValue", "2026-12-20")),
                        "нужно больше времени",
                        OffsetDateTime.now())));

        mockMvc.perform(get("/api/v1/orders/{orderId}/contracts/{contractId}/changes", orderId, contractId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("EDITED"))
                .andExpect(jsonPath("$.data[0].changes[0].field").value("endDate"));
    }

    @Test
    void getContract_ShouldReturnOk() throws Exception {
        ContractDto mockDto = dummyContractDto(ContractStatus.PENDING_FILLING);
        when(contractService.getContract(orderId, userId, contractId)).thenReturn(mockDto);

        mockMvc.perform(get("/api/v1/orders/{orderId}/contracts/{contractId}", orderId, contractId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(contractId.toString()));
    }

    @Test
    void listContracts_ShouldReturnList() throws Exception {
        ContractDto mockDto = dummyContractDto(ContractStatus.PENDING_FILLING);
        when(contractService.listContracts(orderId, userId)).thenReturn(List.of(mockDto));

        mockMvc.perform(get("/api/v1/orders/{orderId}/contracts", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(contractId.toString()));
    }

    @Test
    void requestSignature_ShouldReturnOk() throws Exception {
        when(contractSigningService.requestSignature(contractId, userId)).thenReturn("SMS sent");

        mockMvc.perform(post("/api/v1/orders/{orderId}/contracts/{contractId}/sign/request", orderId, contractId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("SMS sent"));
    }

    @Test
    void verifySignature_ShouldReturnOk() throws Exception {
        SignContractRequest request = new SignContractRequest("123456");
        ContractDto mockDto = dummyContractDto(ContractStatus.FULLY_SIGNED);
        when(contractSigningService.verifySignature(
                        eq(contractId), eq(userId), eq("123456"), any(ContractSigningService.SignatureContext.class)))
                .thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders/{orderId}/contracts/{contractId}/sign/verify", orderId, contractId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FULLY_SIGNED"));
    }

    @Test
    void getPdfUrl_ShouldReturnOk() throws Exception {
        when(contractService.getContractPdfUrl(orderId, userId, contractId)).thenReturn("http://pdf.url");

        mockMvc.perform(get("/api/v1/orders/{orderId}/contracts/{contractId}/pdf", orderId, contractId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pdfUrl").value("http://pdf.url"));
    }
}
