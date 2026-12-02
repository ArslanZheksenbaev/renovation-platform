package kz.stroycheck.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.CreateSplitProposalRequest;
import kz.stroycheck.dto.SplitPolicyDto;
import kz.stroycheck.dto.SplitProposalDto;
import kz.stroycheck.entity.SplitProposalStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.MilestoneSplitPolicy;
import kz.stroycheck.service.MilestoneSplitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = MilestoneSplitController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class MilestoneSplitControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private MilestoneSplitService splitService;

    @MockBean
    private MilestoneSplitPolicy splitPolicy;

    @MockBean
    private kz.stroycheck.config.ResponsesProperties responsesProperties;

    @MockBean
    private SecurityUtils securityUtils;

    @MockBean
    private kz.stroycheck.security.JwtService jwtService;

    @MockBean
    private kz.stroycheck.security.JwtAuthFilter jwtAuthFilter;

    private final UUID userId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID proposalId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(securityUtils.getCurrentUserId()).thenReturn(userId);
    }

    private SplitProposalDto dto(SplitProposalStatus status) {
        return new SplitProposalDto(
                proposalId, orderId, userId, "Бригада", 2, status, null, null, List.of(), null, null, false);
    }

    @Test
    void policy_ReturnsLimits() throws Exception {
        when(splitPolicy.describe()).thenReturn(new SplitPolicyDto(true, 60, 40, 3, 3, false, 0));
        when(responsesProperties.isEnabled()).thenReturn(true);
        when(responsesProperties.getMaxPerOrder()).thenReturn(15);

        mockMvc.perform(get("/api/v1/orders/split-policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxSharePercent").value(60))
                .andExpect(jsonPath("$.data.maxLastSharePercent").value(40))
                .andExpect(jsonPath("$.data.responsesEnabled").value(true))
                .andExpect(jsonPath("$.data.responsesMaxPerOrder").value(15));
    }

    @Test
    void list_ReturnsProposals() throws Exception {
        when(splitService.list(orderId, userId)).thenReturn(List.of(dto(SplitProposalStatus.PENDING)));

        mockMvc.perform(get("/api/v1/orders/{orderId}/split-proposals", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("PENDING"));
    }

    @Test
    void propose_ReturnsCreated() throws Exception {
        when(splitService.propose(eq(orderId), eq(userId), any(CreateSplitProposalRequest.class)))
                .thenReturn(dto(SplitProposalStatus.PENDING));
        UUID milestoneId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/orders/{orderId}/split-proposals", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRevision\":2,\"comment\":\"x\",\"items\":[{\"milestoneId\":\"" + milestoneId
                                + "\",\"amount\":1000}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(proposalId.toString()));
    }

    @Test
    void propose_WithoutItems_ReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/orders/{orderId}/split-proposals", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRevision\":2,\"items\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void accept_ReturnsOk() throws Exception {
        when(splitService.accept(orderId, proposalId, userId)).thenReturn(dto(SplitProposalStatus.ACCEPTED));

        mockMvc.perform(post("/api/v1/orders/{orderId}/split-proposals/{id}/accept", orderId, proposalId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));
    }

    @Test
    void reject_WithoutBody_ReturnsOk() throws Exception {
        when(splitService.reject(eq(orderId), eq(proposalId), eq(userId), isNull()))
                .thenReturn(dto(SplitProposalStatus.REJECTED));

        mockMvc.perform(post("/api/v1/orders/{orderId}/split-proposals/{id}/reject", orderId, proposalId))
                .andExpect(status().isOk());
        verify(splitService).reject(eq(orderId), eq(proposalId), eq(userId), isNull());
    }
}
