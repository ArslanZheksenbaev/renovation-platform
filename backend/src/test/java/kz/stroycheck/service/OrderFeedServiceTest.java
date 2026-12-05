package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.MilestoneDto;
import kz.stroycheck.dto.MilestoneMediaDto;
import kz.stroycheck.dto.OrderFeedDto;
import kz.stroycheck.dto.OrderFeedListDto;
import kz.stroycheck.dto.OrderResponseDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponse;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.mapper.MilestoneMapper;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.OrderResponseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderFeedServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneId.of("Asia/Almaty"));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderResponseRepository responseRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private kz.stroycheck.repository.MilestoneRepository milestoneRepository;

    @Mock
    private OrderResponseAssembler assembler;

    @Mock
    private MilestoneMapper milestoneMapper;

    private final ResponsesProperties properties = new ResponsesProperties();
    private OrderFeedService service;

    private final UUID brigadeId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private BrigadeProfile profile;
    private User customer;
    private Order order;

    @BeforeEach
    void setUp() {
        service = new OrderFeedService(
                orderRepository,
                responseRepository,
                brigadeRepository,
                milestoneRepository,
                assembler,
                milestoneMapper,
                properties,
                clock);
        User brigade = User.builder().role(UserRole.BRIGADE).city("Алматы").build();
        brigade.setId(brigadeId);
        profile = BrigadeProfile.builder()
                .user(brigade)
                .isVerified(true)
                .specializations(List.of(Specialization.TILING, Specialization.PLUMBING))
                .build();
        when(brigadeRepository.findByUserId(brigadeId)).thenReturn(Optional.of(profile));

        customer = User.builder()
                .role(UserRole.CUSTOMER)
                .fullName("Айгерим Сериккызы")
                .build();
        customer.setId(UUID.randomUUID());
        customer.setCreatedAt(OffsetDateTime.parse("2026-01-10T09:00:00+05:00"));
        order = Order.builder()
                .customer(customer)
                .title("Ванная")
                .description("Плитка и сантехника")
                .address("Абая 1, кв 5")
                .city("Алматы")
                .totalAmount(500_000L)
                .status(OrderStatus.PUBLISHED)
                .specializations(List.of(Specialization.TILING))
                .milestones(new ArrayList<>())
                .build();
        order.setId(orderId);
        Milestone m = Milestone.builder()
                .order(order)
                .title("Демонтаж")
                .amount(500_000L)
                .build();
        m.setId(UUID.randomUUID());
        order.getMilestones().add(m);
    }

    private void feedReturns(Order... orders) {
        when(orderRepository.findFeed(any(), any(), anyBoolean(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(orders), PageRequest.of(0, 20), orders.length));
    }

    private static boolean anyBoolean() {
        return org.mockito.ArgumentMatchers.anyBoolean();
    }

    @Test
    void feed_DefaultsToBrigadeCityAndProfileSpecializations() {
        feedReturns(order);

        service.feed(brigadeId, null, null, false, "new", 0, 20);

        verify(orderRepository)
                .findFeed(
                        eq(OffsetDateTime.now(clock)),
                        eq("Алматы"),
                        eq(false),
                        eq("TILING,PLUMBING"),
                        eq("new"),
                        any(Pageable.class));
    }

    @Test
    void feed_ExplicitFiltersOverrideDefaults() {
        feedReturns();

        service.feed(brigadeId, " Астана ", List.of(Specialization.ROOFING), false, "amount", 0, 20);

        verify(orderRepository)
                .findFeed(any(), eq("Астана"), eq(false), eq("ROOFING"), eq("amount"), any(Pageable.class));
    }

    @Test
    void feed_AnySpecialization_DisablesSpecializationFilter() {
        feedReturns();

        service.feed(brigadeId, null, List.of(Specialization.ROOFING), true, "new", 0, 20);

        verify(orderRepository).findFeed(any(), any(), eq(true), any(), any(), any(Pageable.class));
    }

    @Test
    void feed_BrigadeWithoutSpecializations_SeesAllOrders() {
        profile.setSpecializations(List.of());
        feedReturns();

        service.feed(brigadeId, null, null, false, "new", 0, 20);

        verify(orderRepository).findFeed(any(), any(), eq(true), eq(""), any(), any(Pageable.class));
    }

    @Test
    void feed_UnknownSortFallsBackToNewest() {
        feedReturns();

        service.feed(brigadeId, null, null, false, "price", 0, 20);

        verify(orderRepository).findFeed(any(), any(), anyBoolean(), any(), eq("new"), any(Pageable.class));
    }

    @Test
    void feed_ItemsHaveCountsMyStatusAndNoAddress() {
        feedReturns(order);
        when(responseRepository.countPendingByOrderIds(List.of(orderId)))
                .thenReturn(List.<Object[]>of(new Object[] {orderId, 15L}));
        when(responseRepository.findStatusesByBrigadeAndOrderIds(eq(brigadeId), any()))
                .thenReturn(List.<Object[]>of(
                        new Object[] {orderId, OrderResponseStatus.WITHDRAWN, NOW},
                        new Object[] {orderId, OrderResponseStatus.PENDING, null}));
        when(milestoneRepository.countByOrderIds(any())).thenReturn(List.<Object[]>of(new Object[] {orderId, 1L}));

        PageResponse<OrderFeedListDto> page = service.feed(brigadeId, null, null, false, "new", 0, 20);

        OrderFeedListDto item = page.items().get(0);
        assertEquals(15, item.responsesCount());
        assertFalse(item.responsesOpen());
        assertEquals(OrderResponseStatus.PENDING, item.myResponseStatus());
        assertEquals("Айгерим", item.customerFirstName());
        assertEquals(1, item.milestonesCount());
        assertEquals(1, page.total());
        assertTrue(java.util.Arrays.stream(OrderFeedListDto.class.getRecordComponents())
                .noneMatch(c -> c.getName().toLowerCase().contains("address")));
    }

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-25T15:00:00+05:00");

    private OrderResponseStatus myStatusFor(OrderResponseStatus status, OffsetDateTime decidedAt) {
        order.setPublishedAt(NOW.minusDays(1));
        feedReturns(order);
        when(responseRepository.findStatusesByBrigadeAndOrderIds(eq(brigadeId), any()))
                .thenReturn(List.<Object[]>of(new Object[] {orderId, status, decidedAt}));
        return service.feed(brigadeId, null, null, false, "new", 0, 20)
                .items()
                .get(0)
                .myResponseStatus();
    }

    @Test
    void feed_MyStatus_PendingAndSelectedAreShown() {
        assertEquals(OrderResponseStatus.PENDING, myStatusFor(OrderResponseStatus.PENDING, null));
        assertEquals(OrderResponseStatus.SELECTED, myStatusFor(OrderResponseStatus.SELECTED, NOW));
    }

    @Test
    void feed_MyStatus_RejectedInCurrentPublicationIsShown() {
        assertEquals(OrderResponseStatus.REJECTED, myStatusFor(OrderResponseStatus.REJECTED, NOW));
    }

    @Test
    void feed_MyStatus_OldResponsesOfEarlierPublicationsAreHidden() {
        assertNull(myStatusFor(OrderResponseStatus.REJECTED, NOW.minusDays(5)));
        assertNull(myStatusFor(OrderResponseStatus.WITHDRAWN, NOW));
        assertNull(myStatusFor(OrderResponseStatus.CLOSED, NOW));
        assertNull(myStatusFor(OrderResponseStatus.EXPIRED, NOW));
    }

    @Test
    void feed_LoadsCustomersAndMilestoneCountsInBatchQueries() {
        feedReturns(order);
        when(milestoneRepository.countByOrderIds(any())).thenReturn(List.<Object[]>of(new Object[] {orderId, 3L}));

        OrderFeedListDto item =
                service.feed(brigadeId, null, null, false, "new", 0, 20).items().get(0);

        assertEquals(3, item.milestonesCount());
        verify(orderRepository).findByIdInWithCustomer(List.of(orderId));
    }

    @Test
    void feed_OrderWithoutResponses_IsOpenAndHasNoMyStatus() {
        feedReturns(order);

        OrderFeedListDto item =
                service.feed(brigadeId, null, null, false, "new", 0, 20).items().get(0);

        assertEquals(0, item.responsesCount());
        assertTrue(item.responsesOpen());
        assertNull(item.myResponseStatus());
    }

    @Test
    void feed_UnverifiedBrigade_Fails() {
        profile.setIsVerified(false);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.feed(brigadeId, null, null, false, "new", 0, 20));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
    }

    @Test
    void feed_WhenResponsesAreDisabled_IsNotFound() {
        properties.setEnabled(false);

        assertThrows(ResourceNotFoundException.class, () -> service.feed(brigadeId, null, null, false, "new", 0, 20));
    }

    // ── card ─────────────────────────────────────────────────────────────

    @Test
    void card_PublishedOrder_HasNoAddressAndNoMedia() {
        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(order));
        when(orderRepository.countByCustomerIdAndStatus(customer.getId(), OrderStatus.COMPLETED))
                .thenReturn(4L);
        when(responseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(2L);
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.empty());
        MilestoneDto withMedia = new MilestoneDto(
                UUID.randomUUID(),
                orderId,
                "Демонтаж",
                null,
                500_000L,
                null,
                0,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(mock(MilestoneMediaDto.class)),
                0,
                null,
                List.of());
        when(milestoneMapper.toDto(any(Milestone.class))).thenReturn(withMedia);

        OrderFeedDto card = service.card(orderId, brigadeId);

        assertEquals("Ванная", card.title());
        assertEquals("Айгерим", card.customer().firstName());
        assertEquals(4, card.customer().completedOrders());
        assertEquals(2, card.responsesCount());
        assertTrue(card.responsesOpen());
        assertNull(card.myResponse());
        assertTrue(card.milestones().get(0).media().isEmpty());
        assertTrue(java.util.Arrays.stream(OrderFeedDto.class.getRecordComponents())
                .noneMatch(c -> c.getName().toLowerCase().contains("address")));
    }

    @Test
    void card_NotPublishedWithoutMyResponse_IsNotFound() {
        order.setStatus(OrderStatus.ACTIVE);
        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(order));
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.empty());

        ResourceNotFoundException ex =
                assertThrows(ResourceNotFoundException.class, () -> service.card(orderId, brigadeId));

        assertEquals(ErrorCode.ORDER_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void card_NotPublishedButBrigadeResponded_IsAvailable() {
        order.setStatus(OrderStatus.CANCELLED);
        OrderResponse mine =
                OrderResponse.builder().order(order).brigade(profile.getUser()).build();
        OrderResponseDto dto = mock(OrderResponseDto.class);
        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(order));
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.of(mine));
        when(assembler.toDto(mine)).thenReturn(dto);
        when(milestoneMapper.toDto(any(Milestone.class))).thenReturn(mock(MilestoneDto.class));

        OrderFeedDto card = service.card(orderId, brigadeId);

        assertEquals(OrderStatus.CANCELLED, card.status());
        assertEquals(dto, card.myResponse());
    }

    @Test
    void card_UnverifiedBrigade_Fails() {
        profile.setIsVerified(false);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.card(orderId, brigadeId));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
    }

    @Test
    void firstName_TakesFirstWord() {
        assertEquals("Айгерим", OrderFeedService.firstName("  Айгерим  Сериккызы"));
        assertEquals("", OrderFeedService.firstName(null));
    }

    private static <T> T mock(Class<T> type) {
        return org.mockito.Mockito.mock(type);
    }
}
