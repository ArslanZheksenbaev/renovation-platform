package kz.stroycheck.controller;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.when;

import java.util.UUID;
import kz.stroycheck.dto.BrigadeDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.BrigadeService;
import kz.stroycheck.service.ReviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BrigadeControllerTest {

    @Mock
    private BrigadeService brigadeService;

    @Mock
    private ReviewService reviewService;

    @Mock
    private SecurityUtils securityUtils;

    @InjectMocks
    private BrigadeController controller;

    @Test
    void getMyProfile_LooksUpByCurrentUser() {
        UUID userId = UUID.randomUUID();
        BrigadeDto dto = Mockito.mock(BrigadeDto.class);
        when(securityUtils.getCurrentUserId()).thenReturn(userId);
        when(brigadeService.getBrigadeByUserId(userId)).thenReturn(dto);

        assertSame(dto, controller.getMyProfile().getBody().data());
    }

    @Test
    void getBrigadeByUser_LooksUpByUserId() {
        UUID userId = UUID.randomUUID();
        BrigadeDto dto = Mockito.mock(BrigadeDto.class);
        when(brigadeService.getBrigadeByUserId(userId)).thenReturn(dto);

        assertSame(dto, controller.getBrigadeByUser(userId).getBody().data());
    }
}
