package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.OrderResponseDto;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.MilestoneSplitProposal;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponse;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderResponseAssemblerTest {

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private ReviewRepository reviewRepository;

    @InjectMocks
    private OrderResponseAssembler assembler;

    private final UUID brigadeId = UUID.randomUUID();
    private User brigade;
    private Order order;

    @BeforeEach
    void setUp() {
        User customer = User.builder().role(UserRole.CUSTOMER).build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder().role(UserRole.BRIGADE).fullName("Мастер Строй").build();
        brigade.setId(brigadeId);
        order = Order.builder()
                .customer(customer)
                .title("Ремонт")
                .city("Алматы")
                .totalAmount(1000L)
                .status(OrderStatus.PUBLISHED)
                .milestonesRevision(3)
                .build();
        order.setId(UUID.randomUUID());
        BrigadeProfile profile = BrigadeProfile.builder()
                .user(brigade)
                .isVerified(true)
                .rating(new BigDecimal("4.50"))
                .totalOrders(7)
                .experienceYears(5)
                .specializations(List.of(Specialization.TILING))
                .build();
        profile.setId(UUID.randomUUID());
        when(brigadeRepository.findByUserIdIn(List.of(brigadeId))).thenReturn(List.of(profile));
        when(reviewRepository.countByRevieweeId(brigadeId)).thenReturn(12L);
    }

    private OrderResponse response(int baseRevision, List<Map<String, String>> items) {
        OrderResponse r = OrderResponse.builder()
                .order(order)
                .brigade(brigade)
                .baseRevision(baseRevision)
                .items(items)
                .comment("Готовы")
                .build();
        r.setId(UUID.randomUUID());
        r.setCreatedAt(OffsetDateTime.parse("2026-11-25T10:00:00+05:00"));
        return r;
    }

    @Test
    void agreement_HasNoItemsAndBrigadeCard() {
        OrderResponseDto dto = assembler.toDto(response(3, null));

        assertTrue(dto.agreesWithCustomerSplit());
        assertTrue(dto.items().isEmpty());
        assertFalse(dto.stale());
        assertEquals("Мастер Строй", dto.brigade().fullName());
        assertEquals(new BigDecimal("4.50"), dto.brigade().rating());
        assertEquals(12, dto.brigade().reviewsCount());
        assertEquals(7, dto.brigade().totalOrders());
        assertEquals(5, dto.brigade().experienceYears());
        assertEquals(List.of(Specialization.TILING), dto.brigade().specializations());
        assertTrue(dto.brigade().isVerified());
        assertEquals("Ремонт", dto.orderTitle());
        assertEquals(OrderStatus.PUBLISHED, dto.orderStatus());
    }

    @Test
    void ownSplit_MapsItemsWithOldAndNewValues() {
        UUID milestoneId = UUID.randomUUID();
        Map<String, String> item = new LinkedHashMap<>();
        item.put(MilestoneSplitProposal.KEY_MILESTONE_ID, milestoneId.toString());
        item.put(MilestoneSplitProposal.KEY_TITLE, "Демонтаж");
        item.put(MilestoneSplitProposal.KEY_OLD_AMOUNT, "200");
        item.put(MilestoneSplitProposal.KEY_AMOUNT, "150");
        item.put(MilestoneSplitProposal.KEY_OLD_DUE_DATE, "2026-12-10");
        item.put(MilestoneSplitProposal.KEY_DUE_DATE, null);

        OrderResponseDto dto = assembler.toDto(response(3, List.of(item)));

        assertFalse(dto.agreesWithCustomerSplit());
        OrderResponseDto.Item mapped = dto.items().get(0);
        assertEquals(milestoneId, mapped.milestoneId());
        assertEquals(200L, mapped.oldAmount());
        assertEquals(150L, mapped.amount());
        assertEquals(LocalDate.of(2026, 12, 10), mapped.oldDueDate());
        assertNull(mapped.dueDate());
    }

    @Test
    void pendingResponseForOlderRevision_IsStale() {
        assertTrue(assembler.toDto(response(2, null)).stale());
    }

    @Test
    void decidedResponseForOlderRevision_IsNotStale() {
        OrderResponse r = response(2, null);
        r.setStatus(OrderResponseStatus.REJECTED);

        assertFalse(assembler.toDto(r).stale());
    }

    @Test
    void updatedAt_IsShownOnlyForEditedResponses() {
        OrderResponse fresh = response(3, null);
        fresh.setUpdatedAt(fresh.getCreatedAt());
        OrderResponse edited = response(3, null);
        edited.setUpdatedAt(edited.getCreatedAt().plusHours(2));

        assertNull(assembler.toDto(fresh).updatedAt());
        assertEquals(edited.getUpdatedAt(), assembler.toDto(edited).updatedAt());
    }

    @Test
    void brigadeWithoutProfile_StillGetsACard() {
        when(brigadeRepository.findByUserIdIn(List.of(brigadeId))).thenReturn(List.of());

        OrderResponseDto dto = assembler.toDto(response(3, null));

        assertNull(dto.brigade().profileId());
        assertFalse(dto.brigade().isVerified());
        assertEquals(0, dto.brigade().totalOrders());
    }
}
