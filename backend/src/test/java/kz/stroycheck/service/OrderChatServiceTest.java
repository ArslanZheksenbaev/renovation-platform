package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.OrderChatSummaryDto;
import kz.stroycheck.dto.OrderMessageDto;
import kz.stroycheck.dto.OrderMessagesPageDto;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderChatRead;
import kz.stroycheck.entity.OrderMessage;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.NotificationRepository;
import kz.stroycheck.repository.OrderChatReadRepository;
import kz.stroycheck.repository.OrderMessageRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class OrderChatServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-28T15:00:00+05:00");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderMessageRepository messageRepository;

    @Mock
    private OrderChatReadRepository readRepository;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationService notificationService;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private StorageService storageService;

    @Spy
    private MinioConfig minioConfig = new MinioConfig();

    @Mock
    private AuthRateLimiter rateLimiter;

    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

    @Spy
    private TransactionTemplate transactionTemplate = new TransactionTemplate(txManager);

    @Spy
    private Clock clock = Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Almaty"));

    @InjectMocks
    private OrderChatService service;

    private User customer;
    private User brigade;
    private Order order;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        customer = user(UserRole.CUSTOMER, "Заказчик");
        brigade = user(UserRole.BRIGADE, "Бригада");
        order = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("Ремонт кухни")
                .status(OrderStatus.IN_PROGRESS)
                .build();
        orderId = UUID.randomUUID();
        order.setId(orderId);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        lenient().when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
    }

    // ── Access ────────────────────────────────────────────────────────────

    @Test
    void customerAndCurrentBrigadeCanRead() {
        when(messageRepository.findLatest(eq(orderId), eq(brigade.getId()), any()))
                .thenReturn(List.of());

        assertTrue(service.getMessages(orderId, customer.getId(), "CUSTOMER", null, null, null)
                .items()
                .isEmpty());
        assertTrue(service.getMessages(orderId, brigade.getId(), "BRIGADE", null, null, null)
                .items()
                .isEmpty());
    }

    @Test
    void strangerIsForbidden() {
        UUID stranger = UUID.randomUUID();

        assertThrows(
                ForbiddenException.class, () -> service.getMessages(orderId, stranger, "CUSTOMER", null, null, null));
        assertThrows(ForbiddenException.class, () -> service.getSummary(orderId, stranger, "BRIGADE"));
        assertThrows(ForbiddenException.class, () -> service.send(orderId, stranger, "BRIGADE", "hi", null));
        assertThrows(ForbiddenException.class, () -> service.markRead(orderId, stranger, "BRIGADE"));
    }

    @Test
    void previousBrigadeIsForbiddenAfterReassignment() {
        User previous = brigade;
        order.setBrigade(user(UserRole.BRIGADE, "Новая бригада"));

        assertThrows(
                ForbiddenException.class,
                () -> service.getMessages(orderId, previous.getId(), "BRIGADE", null, null, null));
    }

    @Test
    void newBrigadeSeesOnlyItsOwnConversation() {
        User newBrigade = user(UserRole.BRIGADE, "Новая бригада");
        order.setBrigade(newBrigade);
        when(messageRepository.findLatest(eq(orderId), eq(newBrigade.getId()), any()))
                .thenReturn(List.of());

        OrderMessagesPageDto page = service.getMessages(orderId, newBrigade.getId(), "BRIGADE", null, null, null);

        assertTrue(page.items().isEmpty());
        verify(messageRepository, never()).findLatest(eq(orderId), eq(brigade.getId()), any());
    }

    @Test
    void orderNotFound() {
        UUID missing = UUID.randomUUID();
        when(orderRepository.findById(missing)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getSummary(missing, customer.getId(), "CUSTOMER"));
    }

    @Test
    void adminReadsButCannotWrite() {
        UUID adminId = UUID.randomUUID();
        when(messageRepository.findLatest(eq(orderId), eq(brigade.getId()), any()))
                .thenReturn(List.of());

        assertNotNull(service.getMessages(orderId, adminId, "ADMIN", null, null, null));
        assertThrows(ForbiddenException.class, () -> service.send(orderId, adminId, "ADMIN", "hi", null));
        verifyNoInteractions(rateLimiter, notificationService);
    }

    @Test
    void adminSummaryIsReadOnlyWithBrigadeAsCounterpart() {
        UUID adminId = UUID.randomUUID();
        when(messageRepository.findLastMessageAt(orderId, brigade.getId())).thenReturn(Optional.of(NOW));

        OrderChatSummaryDto summary = service.getSummary(orderId, adminId, "ADMIN");

        assertTrue(summary.available());
        assertFalse(summary.canWrite());
        assertEquals(0, summary.unreadCount());
        assertEquals("BRIGADE", summary.counterpart().role());
        assertEquals(brigade.getId(), summary.counterpart().userId());
        assertEquals(NOW, summary.lastMessageAt());
    }

    @Test
    void adminMarkReadHasNoEffect() {
        service.markRead(orderId, UUID.randomUUID(), "ADMIN");

        verifyNoInteractions(readRepository, notificationRepository);
    }

    // ── Statuses ──────────────────────────────────────────────────────────

    @Test
    void noBrigadeSummaryIsUnavailableOthersConflict() {
        order.setBrigade(null);
        order.setStatus(OrderStatus.PUBLISHED);

        OrderChatSummaryDto summary = service.getSummary(orderId, customer.getId(), "CUSTOMER");

        assertFalse(summary.available());
        assertFalse(summary.canWrite());
        assertEquals(0, summary.unreadCount());
        assertNull(summary.counterpart());
        assertCode(
                ErrorCode.CHAT_NO_BRIGADE,
                () -> service.getMessages(orderId, customer.getId(), "CUSTOMER", null, null, null));
        assertCode(ErrorCode.CHAT_NO_BRIGADE, () -> service.send(orderId, customer.getId(), "CUSTOMER", "hi", null));
        assertCode(ErrorCode.CHAT_NO_BRIGADE, () -> service.markRead(orderId, customer.getId(), "CUSTOMER"));
    }

    @Test
    void cancelledOrderIsReadOnly() {
        order.setStatus(OrderStatus.CANCELLED);
        when(messageRepository.findLatest(eq(orderId), eq(brigade.getId()), any()))
                .thenReturn(List.of());
        when(messageRepository.findLastMessageAt(orderId, brigade.getId())).thenReturn(Optional.empty());
        when(readRepository.findById(any())).thenReturn(Optional.empty());

        assertNotNull(service.getMessages(orderId, customer.getId(), "CUSTOMER", null, null, null));
        assertFalse(service.getSummary(orderId, customer.getId(), "CUSTOMER").canWrite());
        assertCode(ErrorCode.CHAT_READ_ONLY, () -> service.send(orderId, customer.getId(), "CUSTOMER", "hi", null));
    }

    @Test
    void completedOrderIsWritable() {
        order.setStatus(OrderStatus.COMPLETED);
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        assertNotNull(service.send(orderId, customer.getId(), "CUSTOMER", "гарантия?", null));
    }

    // ── Validation ────────────────────────────────────────────────────────

    @Test
    void emptyMessageWithoutPhotosIsRejected() {
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE, () -> service.send(orderId, customer.getId(), "CUSTOMER", "   ", null));
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", null, List.of()));
        verify(messageRepository, never()).save(any());
    }

    @Test
    void textLimitIsFourThousandAfterTrim() {
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", "a".repeat(4001), null));

        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        assertNotNull(service.send(orderId, customer.getId(), "CUSTOMER", "  " + "a".repeat(4000) + "  ", null));
    }

    @Test
    void moreThanFivePhotosIsRejected() {
        List<MultipartFile> files = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            files.add(file("image/jpeg", 100));
        }

        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE, () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", files));
    }

    @Test
    void wrongTypeIsRejected() {
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file("application/pdf", 100))));
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file(null, 100))));
    }

    @Test
    void tenMegabytesPlusOneByteIsRejectedButTenMegabytesPasses() {
        long limit = 10L * 1024 * 1024;
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file("image/png", limit + 1))));

        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(storageService.getPresignedUrl(anyString(), anyString(), anyInt())).thenReturn("https://url");
        assertNotNull(service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file("image/png", limit))));
    }

    @Test
    void rateLimitIsAppliedPerUser() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        service.send(orderId, customer.getId(), "CUSTOMER", "hi", null);

        verify(rateLimiter)
                .checkAndIncrement(
                        eq("rate_limit:chat:" + customer.getId()), eq(30), eq(Duration.ofMinutes(1)), anyString());
    }

    // ── Sending ───────────────────────────────────────────────────────────

    @Test
    void sendTextSavesMessageMarksSenderReadAndNotifiesRecipient() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        OrderMessageDto dto = service.send(orderId, customer.getId(), "CUSTOMER", "  Когда приедете?  ", null);

        ArgumentCaptor<OrderMessage> saved = ArgumentCaptor.forClass(OrderMessage.class);
        verify(messageRepository).save(saved.capture());
        assertEquals("Когда приедете?", saved.getValue().getText());
        assertEquals(brigade.getId(), saved.getValue().getBrigade().getId());
        assertEquals(NOW, saved.getValue().getCreatedAt());
        assertTrue(dto.mine());
        assertEquals("CUSTOMER", dto.senderRole());
        assertEquals("Когда приедете?", dto.text());
        verify(readRepository).upsert(orderId, customer.getId(), NOW);
        verify(notificationService)
                .send(
                        brigade.getId(),
                        NotificationState.CHAT,
                        "Новое сообщение по заказу «Ремонт кухни»",
                        "Когда приедете?",
                        "/orders/" + orderId + "/chat");
    }

    @Test
    void brigadeMessageNotifiesCustomer() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        OrderMessageDto dto = service.send(orderId, brigade.getId(), "BRIGADE", "Едем", null);

        assertEquals("BRIGADE", dto.senderRole());
        verify(notificationService)
                .send(eq(customer.getId()), eq(NotificationState.CHAT), anyString(), eq("Едем"), anyString());
    }

    @Test
    void secondMessageWhileNotificationUnreadDoesNotNotifyAgain() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(notificationRepository.existsByUserIdAndTypeAndLinkAndIsReadFalse(
                        brigade.getId(), NotificationState.CHAT, "/orders/" + orderId + "/chat"))
                .thenReturn(true);

        service.send(orderId, customer.getId(), "CUSTOMER", "Второе", null);

        verifyNoInteractions(notificationService);
    }

    @Test
    void longTextAndTitleAreTrimmedInNotification() {
        order.setTitle("Я".repeat(500));
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        service.send(orderId, customer.getId(), "CUSTOMER", "б".repeat(150), null);

        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(notificationService)
                .send(eq(brigade.getId()), eq(NotificationState.CHAT), title.capture(), body.capture(), anyString());
        assertEquals(255, title.getValue().length());
        assertEquals("б".repeat(100) + "…", body.getValue());
    }

    @Test
    void photoOnlyMessageUsesPhotoBodyAndUploadsToChatFolder() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(storageService.getPresignedUrl(anyString(), anyString(), anyInt())).thenReturn("https://signed");

        OrderMessageDto dto = service.send(
                orderId, customer.getId(), "CUSTOMER", null, List.of(file("image/jpeg", 500), file("image/png", 700)));

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storageService, times(2)).uploadWithKey(eq("stroycheck-media"), any(), key.capture());
        assertTrue(key.getAllValues().get(0).matches("chat/" + orderId + "/[0-9a-f-]{36}/[0-9a-f-]{36}\\.jpg"));
        assertTrue(key.getAllValues().get(1).endsWith(".png"));
        assertTrue(key.getAllValues().get(0).contains("/" + dto.id() + "/"));
        assertNull(dto.text());
        assertEquals(2, dto.attachments().size());
        assertEquals("https://signed", dto.attachments().get(0).url());
        assertEquals("image/png", dto.attachments().get(1).contentType());
        assertEquals(700, dto.attachments().get(1).sizeBytes());
        verify(storageService, times(2)).getPresignedUrl(eq("stroycheck-media"), anyString(), eq(3600));
        verify(notificationService)
                .send(eq(brigade.getId()), eq(NotificationState.CHAT), anyString(), eq("Фото"), anyString());
    }

    @Test
    void uploadFailureCleansUpUploadedObjectsAndPropagates() {
        doNothing()
                .doThrow(new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED))
                .when(storageService)
                .uploadWithKey(anyString(), any(), anyString());

        assertThrows(
                BusinessException.class,
                () -> service.send(
                        orderId,
                        customer.getId(),
                        "CUSTOMER",
                        "x",
                        List.of(file("image/jpeg", 500), file("image/jpeg", 500))));

        ArgumentCaptor<String> uploaded = ArgumentCaptor.forClass(String.class);
        verify(storageService, times(2)).uploadWithKey(anyString(), any(), uploaded.capture());
        verify(storageService)
                .delete("stroycheck-media", uploaded.getAllValues().get(0));
        verify(messageRepository, never()).save(any());
        verifyNoInteractions(notificationService);
        verify(readRepository, never()).upsert(any(), any(), any());
    }

    @Test
    void createdAtIsAssignedAfterUploadUnderLockAndStrictlyAfterLastMessage() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(messageRepository.findLastMessageAt(orderId, brigade.getId())).thenReturn(Optional.of(NOW));

        service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file("image/jpeg", 500)));

        org.mockito.InOrder order = inOrder(storageService, messageRepository, readRepository);
        order.verify(storageService).uploadWithKey(anyString(), any(), anyString());
        order.verify(messageRepository).lockConversation("order-chat:" + orderId);
        order.verify(messageRepository).save(any());
        order.verify(readRepository).upsert(eq(orderId), eq(customer.getId()), any());
        ArgumentCaptor<OrderMessage> saved = ArgumentCaptor.forClass(OrderMessage.class);
        verify(messageRepository).save(saved.capture());
        assertEquals(NOW.plusNanos(1000), saved.getValue().getCreatedAt());
        verify(readRepository).upsert(orderId, customer.getId(), NOW.plusNanos(1000));
    }

    @Test
    void transactionFailureRemovesUploadedObjects() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        doThrow(new IllegalStateException("commit failed")).when(txManager).commit(any());

        assertThrows(
                IllegalStateException.class,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file("image/jpeg", 500))));

        ArgumentCaptor<String> uploaded = ArgumentCaptor.forClass(String.class);
        verify(storageService).uploadWithKey(anyString(), any(), uploaded.capture());
        verify(storageService).delete("stroycheck-media", uploaded.getValue());
    }

    @Test
    void brigadeChangedDuringUploadIsRejectedInsideTransaction() {
        Order changed = Order.builder()
                .customer(customer)
                .brigade(user(UserRole.BRIGADE, "Другая"))
                .title("Ремонт кухни")
                .status(OrderStatus.IN_PROGRESS)
                .build();
        changed.setId(orderId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order), Optional.of(changed));

        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", List.of(file("image/jpeg", 500))));

        verify(messageRepository, never()).save(any());
        verify(storageService).delete(eq("stroycheck-media"), anyString());
    }

    @Test
    void orderCancelledDuringUploadIsRejectedInsideTransaction() {
        Order cancelled = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("Ремонт кухни")
                .status(OrderStatus.CANCELLED)
                .build();
        cancelled.setId(orderId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order), Optional.of(cancelled));

        assertCode(ErrorCode.CHAT_READ_ONLY, () -> service.send(orderId, customer.getId(), "CUSTOMER", "x", null));
        verify(messageRepository, never()).save(any());
    }

    @Test
    void invalidMessageDoesNotConsumeRateLimit() {
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE, () -> service.send(orderId, customer.getId(), "CUSTOMER", " ", null));

        verifyNoInteractions(rateLimiter);
    }

    @Test
    void markReadTakesConversationLockBeforeUpsert() {
        service.markRead(orderId, customer.getId(), "CUSTOMER");

        org.mockito.InOrder order = inOrder(messageRepository, readRepository);
        order.verify(messageRepository).lockConversation("order-chat:" + orderId);
        order.verify(readRepository).upsert(orderId, customer.getId(), NOW);
    }

    // ── Pagination ────────────────────────────────────────────────────────

    @Test
    void latestPageIsAscendingWithHasMore() {
        OrderMessage m3 = message(customer, "3", NOW.plusMinutes(3));
        OrderMessage m2 = message(brigade, "2", NOW.plusMinutes(2));
        OrderMessage m1 = message(customer, "1", NOW.plusMinutes(1));
        when(messageRepository.findLatest(eq(orderId), eq(brigade.getId()), any()))
                .thenReturn(List.of(m3, m2, m1));

        OrderMessagesPageDto page = service.getMessages(orderId, customer.getId(), "CUSTOMER", null, null, 2);

        assertTrue(page.hasMore());
        assertEquals(
                List.of("2", "3"),
                page.items().stream().map(OrderMessageDto::text).toList());
        assertEquals(
                List.of(false, true),
                page.items().stream().map(OrderMessageDto::mine).toList());
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(messageRepository).findLatest(eq(orderId), eq(brigade.getId()), pageable.capture());
        assertEquals(3, pageable.getValue().getPageSize());
    }

    @Test
    void beforeCursorReturnsOlderAscending() {
        OrderMessage cursor = message(customer, "c", NOW.plusMinutes(5));
        OrderMessage m2 = message(customer, "2", NOW.plusMinutes(2));
        OrderMessage m1 = message(customer, "1", NOW.plusMinutes(1));
        when(messageRepository.findInConversation(cursor.getId(), orderId, brigade.getId()))
                .thenReturn(Optional.of(cursor));
        when(messageRepository.findOlder(
                        eq(orderId), eq(brigade.getId()), eq(cursor.getCreatedAt()), eq(cursor.getId()), any()))
                .thenReturn(List.of(m2, m1));

        OrderMessagesPageDto page =
                service.getMessages(orderId, customer.getId(), "CUSTOMER", cursor.getId(), null, 30);

        assertFalse(page.hasMore());
        assertEquals(
                List.of("1", "2"),
                page.items().stream().map(OrderMessageDto::text).toList());
    }

    @Test
    void afterCursorReturnsNewerAscendingWithHasMore() {
        OrderMessage cursor = message(customer, "c", NOW);
        OrderMessage m1 = message(brigade, "1", NOW.plusMinutes(1));
        OrderMessage m2 = message(brigade, "2", NOW.plusMinutes(2));
        when(messageRepository.findInConversation(cursor.getId(), orderId, brigade.getId()))
                .thenReturn(Optional.of(cursor));
        when(messageRepository.findNewer(
                        eq(orderId), eq(brigade.getId()), eq(cursor.getCreatedAt()), eq(cursor.getId()), any()))
                .thenReturn(List.of(m1, m2));

        OrderMessagesPageDto page = service.getMessages(orderId, customer.getId(), "CUSTOMER", null, cursor.getId(), 1);

        assertTrue(page.hasMore());
        assertEquals(
                List.of("1"), page.items().stream().map(OrderMessageDto::text).toList());
    }

    @Test
    void foreignOrBothCursorsAreRejected() {
        UUID foreign = UUID.randomUUID();
        when(messageRepository.findInConversation(foreign, orderId, brigade.getId()))
                .thenReturn(Optional.empty());

        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.getMessages(orderId, customer.getId(), "CUSTOMER", foreign, null, null));
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.getMessages(orderId, customer.getId(), "CUSTOMER", null, foreign, null));
        assertCode(
                ErrorCode.CHAT_INVALID_MESSAGE,
                () -> service.getMessages(orderId, customer.getId(), "CUSTOMER", foreign, foreign, null));
    }

    @Test
    void pageSizeIsClampedToHundred() {
        when(messageRepository.findLatest(eq(orderId), eq(brigade.getId()), any()))
                .thenReturn(List.of());

        service.getMessages(orderId, customer.getId(), "CUSTOMER", null, null, 1000);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(messageRepository).findLatest(eq(orderId), eq(brigade.getId()), pageable.capture());
        assertEquals(101, pageable.getValue().getPageSize());
    }

    // ── Unread / read ─────────────────────────────────────────────────────

    @Test
    void summaryCountsAllOtherSideMessagesWhenNeverRead() {
        when(readRepository.findById(new OrderChatRead.Key(orderId, customer.getId())))
                .thenReturn(Optional.empty());
        when(messageRepository.countUnread(orderId, brigade.getId(), customer.getId()))
                .thenReturn(3L);
        when(messageRepository.findLastMessageAt(orderId, brigade.getId())).thenReturn(Optional.of(NOW));

        OrderChatSummaryDto summary = service.getSummary(orderId, customer.getId(), "CUSTOMER");

        assertEquals(3, summary.unreadCount());
        assertTrue(summary.canWrite());
        assertEquals("BRIGADE", summary.counterpart().role());
        assertEquals("Бригада", summary.counterpart().name());
    }

    @Test
    void summaryCountsOnlyMessagesAfterLastRead() {
        OffsetDateTime readAt = NOW.minusHours(1);
        when(readRepository.findById(new OrderChatRead.Key(orderId, brigade.getId())))
                .thenReturn(Optional.of(new OrderChatRead(new OrderChatRead.Key(orderId, brigade.getId()), readAt)));
        when(messageRepository.countUnreadSince(orderId, brigade.getId(), brigade.getId(), readAt))
                .thenReturn(2L);
        when(messageRepository.findLastMessageAt(orderId, brigade.getId())).thenReturn(Optional.empty());

        OrderChatSummaryDto summary = service.getSummary(orderId, brigade.getId(), "BRIGADE");

        assertEquals(2, summary.unreadCount());
        assertEquals("CUSTOMER", summary.counterpart().role());
        assertNull(summary.lastMessageAt());
    }

    @Test
    void markReadSetsLastReadAndMarksChatNotificationsRead() {
        service.markRead(orderId, customer.getId(), "CUSTOMER");

        verify(readRepository).upsert(orderId, customer.getId(), NOW);
        verify(notificationRepository)
                .markReadByUserIdAndTypeAndLink(
                        customer.getId(), NotificationState.CHAT, "/orders/" + orderId + "/chat");
    }

    @Test
    void notificationIsCreatedAgainAfterRead() {
        when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        String link = "/orders/" + orderId + "/chat";
        when(notificationRepository.existsByUserIdAndTypeAndLinkAndIsReadFalse(
                        brigade.getId(), NotificationState.CHAT, link))
                .thenReturn(false, true, false);

        service.send(orderId, customer.getId(), "CUSTOMER", "1", null);
        service.send(orderId, customer.getId(), "CUSTOMER", "2", null);
        service.markRead(orderId, brigade.getId(), "BRIGADE");
        service.send(orderId, customer.getId(), "CUSTOMER", "3", null);

        verify(notificationService, times(2))
                .send(eq(brigade.getId()), eq(NotificationState.CHAT), anyString(), anyString(), eq(link));
        verify(notificationRepository).markReadByUserIdAndTypeAndLink(brigade.getId(), NotificationState.CHAT, link);
    }

    @Test
    void countUnreadByOrderIdsUsesSingleQuery() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(messageRepository.countUnreadByOrderIds(customer.getId(), List.of(a, b)))
                .thenReturn(List.<Object[]>of(new Object[] {a, 4L}));

        Map<UUID, Integer> result = service.countUnread(customer.getId(), List.of(a, b));

        assertEquals(Map.of(a, 4), result);
        verify(messageRepository, times(1)).countUnreadByOrderIds(any(), any());
    }

    @Test
    void countUnreadWithNoOrdersSkipsQuery() {
        assertTrue(service.countUnread(customer.getId(), List.of()).isEmpty());
        verifyNoInteractions(messageRepository);
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private static User user(UserRole role, String name) {
        User u = User.builder().role(role).fullName(name).build();
        u.setId(UUID.randomUUID());
        return u;
    }

    private OrderMessage message(User sender, String text, OffsetDateTime at) {
        OrderMessage m = OrderMessage.builder()
                .order(order)
                .brigade(brigade)
                .sender(sender)
                .text(text)
                .createdAt(at)
                .build();
        m.setId(UUID.randomUUID());
        return m;
    }

    private static MultipartFile file(String contentType, long size) {
        MultipartFile f = mock(MultipartFile.class);
        lenient().when(f.isEmpty()).thenReturn(false);
        lenient().when(f.getContentType()).thenReturn(contentType);
        lenient().when(f.getSize()).thenReturn(size);
        lenient().when(f.getOriginalFilename()).thenReturn("photo.jpg");
        return f;
    }

    private static void assertCode(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        BusinessException e = assertThrows(BusinessException.class, action);
        assertEquals(code, e.getErrorCode());
    }
}
