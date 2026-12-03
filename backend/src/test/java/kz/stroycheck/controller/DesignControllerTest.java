package kz.stroycheck.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.design.controller.DesignController;
import kz.stroycheck.design.dto.DesignGenerationDto;
import kz.stroycheck.design.dto.DesignQuotaDto;
import kz.stroycheck.design.dto.DesignStyleDto;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.service.DesignGenerationService;
import kz.stroycheck.design.service.DesignPlanService;
import kz.stroycheck.design.service.DesignStyleService;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.security.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = DesignController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class DesignControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private DesignStyleService styleService;

    @MockBean
    private DesignPlanService planService;

    @MockBean
    private DesignGenerationService generationService;

    @MockBean
    private SecurityUtils securityUtils;

    @MockBean
    private kz.stroycheck.security.JwtService jwtService;

    @MockBean
    private kz.stroycheck.security.JwtAuthFilter jwtAuthFilter;

    private final UUID userId = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(securityUtils.getCurrentUserId()).thenReturn(userId);
    }

    private DesignGenerationDto queued() {
        return new DesignGenerationDto(
                id,
                DesignGenerationStatus.QUEUED,
                DesignPlan.FREE,
                new DesignGenerationDto.StyleRef("SCANDI", "Скандинавский"),
                DesignRoomType.LIVING,
                null,
                new DesignGenerationDto.Room(new BigDecimal("5.20"), new BigDecimal("3.80"), new BigDecimal("2.70")),
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                OffsetDateTime.parse("2026-11-28T10:00:00+05:00"),
                null);
    }

    @Test
    void styles_areCachedByTheClientForAnHour() throws Exception {
        when(styleService.listActiveStyles())
                .thenReturn(List.of(
                        new DesignStyleDto("SCANDI", "Скандинавский", "d", "/design-styles/SCANDI.jpg", List.of())));

        mockMvc.perform(get("/api/v1/design/styles"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")))
                .andExpect(jsonPath("$.data[0].code").value("SCANDI"))
                .andExpect(jsonPath("$.data[0].previewImage").value("/design-styles/SCANDI.jpg"));
    }

    @Test
    void quota_returnsThePlanState() throws Exception {
        when(planService.quota(userId))
                .thenReturn(new DesignQuotaDto(
                        DesignPlan.FREE, 3, 1, 2, OffsetDateTime.parse("2026-12-01T00:00:00+05:00"), null, 0, 1));

        mockMvc.perform(get("/api/v1/design/quota"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan").value("FREE"))
                .andExpect(jsonPath("$.data.limit").value(3))
                .andExpect(jsonPath("$.data.remaining").value(2))
                .andExpect(jsonPath("$.data.maxActiveGenerations").value(1));
    }

    @Test
    void create_isAccepted_andPassesTheFormToTheService() throws Exception {
        when(generationService.create(eq(userId), any())).thenReturn(queued());

        mockMvc.perform(multipart("/api/v1/design/generations")
                        .file(new MockMultipartFile("photo", "room.jpg", "image/jpeg", new byte[] {1}))
                        .param("roomType", "LIVING")
                        .param("styleCode", "SCANDI")
                        .param("lengthM", "5.2")
                        .param("widthM", "3.8")
                        .param("heightM", "2.7")
                        .param("prompt", "больше растений"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(id.toString()))
                .andExpect(jsonPath("$.data.status").value("QUEUED"))
                .andExpect(jsonPath("$.data.room.lengthM").value(5.2));

        ArgumentCaptor<DesignGenerationService.CreateCommand> command =
                ArgumentCaptor.forClass(DesignGenerationService.CreateCommand.class);
        verify(generationService).create(eq(userId), command.capture());
        DesignGenerationService.CreateCommand c = command.getValue();
        org.junit.jupiter.api.Assertions.assertEquals("LIVING", c.roomType());
        org.junit.jupiter.api.Assertions.assertEquals("SCANDI", c.styleCode());
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("5.2"), c.lengthM());
        org.junit.jupiter.api.Assertions.assertEquals("больше растений", c.prompt());
        org.junit.jupiter.api.Assertions.assertNotNull(c.photo());
        org.junit.jupiter.api.Assertions.assertNull(c.sourceGenerationId());
    }

    @Test
    void create_atTheLimit_is402WithDetails() throws Exception {
        when(generationService.create(eq(userId), any()))
                .thenThrow(new BusinessException(
                        ErrorCode.DESIGN_QUOTA_EXCEEDED,
                        "limit",
                        Map.of("plan", "FREE", "limit", "3", "periodEndsAt", "2026-12-01T00:00+05:00")));

        mockMvc.perform(multipart("/api/v1/design/generations")
                        .param("roomType", "LIVING")
                        .param("styleCode", "SCANDI")
                        .param("lengthM", "5")
                        .param("widthM", "4")
                        .param("heightM", "2.7"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("DESIGN_002"))
                .andExpect(jsonPath("$.details.plan").value("FREE"))
                .andExpect(jsonPath("$.details.limit").value("3"))
                .andExpect(jsonPath("$.details.periodEndsAt").value("2026-12-01T00:00+05:00"));
    }

    @Test
    void errorCodes_mapToTheDocumentedStatuses() throws Exception {
        record Case(ErrorCode code, int status) {}
        for (Case c : List.of(
                new Case(ErrorCode.DESIGN_INVALID_INPUT, 400),
                new Case(ErrorCode.DESIGN_STYLE_NOT_FOUND, 400),
                new Case(ErrorCode.DESIGN_TOO_MANY_ACTIVE, 409),
                new Case(ErrorCode.DESIGN_NOT_DELETABLE, 409),
                new Case(ErrorCode.DESIGN_INVALID_USER, 400),
                new Case(ErrorCode.GENERAL_RATE_LIMIT, 429))) {
            when(generationService.create(eq(userId), any())).thenThrow(new BusinessException(c.code()));

            mockMvc.perform(multipart("/api/v1/design/generations")
                            .param("roomType", "LIVING")
                            .param("styleCode", "SCANDI")
                            .param("lengthM", "5")
                            .param("widthM", "4")
                            .param("heightM", "2.7"))
                    .andExpect(status().is(c.status()))
                    .andExpect(jsonPath("$.code").value(c.code().getCode()));
        }
    }

    @Test
    void get_someoneElsesGeneration_is404() throws Exception {
        when(generationService.get(userId, id)).thenThrow(new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND));

        mockMvc.perform(get("/api/v1/design/generations/" + id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DESIGN_404"));
    }

    @Test
    void delete_isNoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/design/generations/" + id)).andExpect(status().isNoContent());

        verify(generationService).delete(userId, id);
    }

    @Test
    void delete_inProgress_is409() throws Exception {
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.DESIGN_NOT_DELETABLE))
                .when(generationService)
                .delete(userId, id);

        mockMvc.perform(delete("/api/v1/design/generations/" + id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DESIGN_006"));
    }
}
