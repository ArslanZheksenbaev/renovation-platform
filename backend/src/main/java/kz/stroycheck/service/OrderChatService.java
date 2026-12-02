package kz.stroycheck.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.OrderChatSummaryDto;
import kz.stroycheck.dto.OrderMessageDto;
import kz.stroycheck.dto.OrderMessagesPageDto;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderChatRead;
import kz.stroycheck.entity.OrderMessage;
import kz.stroycheck.entity.OrderMessageAttachment;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Conversation of an order between the customer and the assigned brigade (TZ-8). A conversation is identified
 * by (order, brigade): only messages with the order's current brigade are visible. ADMIN can read, not write.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderChatService {

    static final int MAX_TEXT_LENGTH = 4000;
    static final int MAX_FILES = 5;
    static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    static final int DEFAULT_PAGE_SIZE = 30;
    static final int MAX_PAGE_SIZE = 100;
    static final int ATTACHMENT_URL_TTL_SECONDS = 3600;
    static final int RATE_LIMIT_PER_MINUTE = 30;
    static final int NOTIFICATION_TITLE_MAX = 255;
    static final int NOTIFICATION_BODY_MAX = 100;
    static final Map<String, String> EXTENSIONS = Map.of("image/jpeg", "jpg", "image/png", "png", "image/webp", "webp");
    private static final String ADMIN = "ADMIN";

    private final OrderRepository orderRepository;
    private final OrderMessageRepository messageRepository;
    private final OrderChatReadRepository readRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final OrderAccessChecker orderAccessChecker;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final AuthRateLimiter rateLimiter;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    // ── Queries ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public OrderChatSummaryDto getSummary(UUID orderId, UUID userId, String role) {
        Order order = loadAccessible(orderId, userId, role);
        if (order.getBrigade() == null) {
            return OrderChatSummaryDto.unavailable();
        }
        boolean admin = ADMIN.equals(role);
        UUID brigadeId = order.getBrigade().getId();
        int unread = admin ? 0 : (int) countUnread(orderId, brigadeId, userId);
        OffsetDateTime lastMessageAt =
                messageRepository.findLastMessageAt(orderId, brigadeId).orElse(null);

        OrderChatSummaryDto.Counterpart counterpart;
        if (admin || order.getCustomer().getId().equals(userId)) {
            User brigade = order.getBrigade();
            counterpart = new OrderChatSummaryDto.Counterpart(brigade.getId(), brigade.getFullName(), "BRIGADE");
        } else {
            User customer = order.getCustomer();
            counterpart = new OrderChatSummaryDto.Counterpart(customer.getId(), customer.getFullName(), "CUSTOMER");
        }
        return new OrderChatSummaryDto(true, !admin && isWritable(order), unread, lastMessageAt, counterpart);
    }

    @Transactional(readOnly = true)
    public OrderMessagesPageDto getMessages(
            UUID orderId, UUID userId, String role, UUID before, UUID after, Integer size) {
        Order order = loadAccessible(orderId, userId, role);
        UUID brigadeId = requireBrigade(order);
        if (before != null && after != null) {
            throw new BusinessException(ErrorCode.CHAT_INVALID_MESSAGE, "Укажите только один курсор: before или after");
        }
        int limit = size == null ? DEFAULT_PAGE_SIZE : Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        PageRequest page = PageRequest.of(0, limit + 1);

        List<OrderMessage> found;
        boolean ascending = false;
        if (before != null) {
            OrderMessage cursor = findCursor(before, orderId, brigadeId);
            found = messageRepository.findOlder(orderId, brigadeId, cursor.getCreatedAt(), cursor.getId(), page);
        } else if (after != null) {
            OrderMessage cursor = findCursor(after, orderId, brigadeId);
            found = messageRepository.findNewer(orderId, brigadeId, cursor.getCreatedAt(), cursor.getId(), page);
            ascending = true;
        } else {
            found = messageRepository.findLatest(orderId, brigadeId, page);
        }

        boolean hasMore = found.size() > limit;
        List<OrderMessage> window = new ArrayList<>(hasMore ? found.subList(0, limit) : found);
        if (!ascending) {
            Collections.reverse(window);
        }
        List<OrderMessageDto> items = window.stream().map(m -> toDto(m, userId)).toList();
        return new OrderMessagesPageDto(items, hasMore);
    }

    /** Unread messages per order (only orders that have some), one query for the whole list. */
    @Transactional(readOnly = true)
    public Map<UUID, Integer> countUnread(UUID userId, Collection<UUID> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Integer> result = new HashMap<>();
        for (Object[] row : messageRepository.countUnreadByOrderIds(userId, orderIds)) {
            result.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return result;
    }

    // ── Commands ──────────────────────────────────────────────────────────

    /**
     * Sends a message. Photos are uploaded before the transaction; the message gets its {@code createdAt} under the
     * conversation advisory lock inside a short transaction, so timestamps grow strictly in commit order and
     * polling by cursor / "created_at > last_read_at" can never skip a message.
     */
    public OrderMessageDto send(UUID orderId, UUID userId, String role, String rawText, List<MultipartFile> files) {
        Order order = loadAccessible(orderId, userId, role);
        requireWritable(order, role);
        UUID brigadeId = order.getBrigade().getId();

        String text = rawText == null ? "" : rawText.trim();
        List<MultipartFile> images = validate(text, files);
        rateLimiter.checkAndIncrement(
                "rate_limit:chat:" + userId,
                RATE_LIMIT_PER_MINUTE,
                Duration.ofMinutes(1),
                "Слишком много сообщений. Подождите минуту и попробуйте снова.");

        UUID messageId = UUID.randomUUID();
        String bucket = minioConfig.getBuckets().getMedia();
        List<String> uploaded = new ArrayList<>();
        try {
            List<OrderMessageAttachment> attachments = uploadAttachments(bucket, orderId, messageId, images, uploaded);
            return transactionTemplate.execute(
                    status -> persistMessage(orderId, userId, role, brigadeId, messageId, text, attachments));
        } catch (RuntimeException e) {
            cleanUp(bucket, uploaded);
            throw e;
        }
    }

    @Transactional
    public void markRead(UUID orderId, UUID userId, String role) {
        Order order = loadAccessible(orderId, userId, role);
        if (ADMIN.equals(role)) {
            return;
        }
        requireBrigade(order);
        // same lock as in send: a read must not jump over a message that is committing concurrently
        messageRepository.lockConversation(lockKey(orderId));
        readRepository.upsert(orderId, userId, now());
        notificationRepository.markReadByUserIdAndTypeAndLink(userId, NotificationState.CHAT, link(orderId));
    }

    private OrderMessageDto persistMessage(
            UUID orderId,
            UUID userId,
            String role,
            UUID expectedBrigadeId,
            UUID messageId,
            String text,
            List<OrderMessageAttachment> attachments) {
        messageRepository.lockConversation(lockKey(orderId));

        // state may have changed while the photos were uploading: re-check everything under the lock
        Order order = loadAccessible(orderId, userId, role);
        requireWritable(order, role);
        if (!order.getBrigade().getId().equals(expectedBrigadeId)) {
            throw new BusinessException(
                    ErrorCode.CHAT_INVALID_MESSAGE, "Бригада по заказу изменилась, обновите страницу и повторите");
        }

        User sender = order.getCustomer().getId().equals(userId) ? order.getCustomer() : order.getBrigade();
        OffsetDateTime createdAt = now();
        OffsetDateTime last =
                messageRepository.findLastMessageAt(orderId, expectedBrigadeId).orElse(null);
        if (last != null && !createdAt.isAfter(last)) {
            createdAt = last.plus(1, ChronoUnit.MICROS);
        }

        OrderMessage message = OrderMessage.builder()
                .id(messageId)
                .order(order)
                .brigade(order.getBrigade())
                .sender(sender)
                .text(text.isEmpty() ? null : text)
                .createdAt(createdAt)
                .build();
        attachments.forEach(message::addAttachment);
        message = messageRepository.save(message);
        messageRepository.flush();

        readRepository.upsert(orderId, userId, createdAt);
        notifyRecipient(order, sender, message);
        log.info("Chat message sent: orderId={}, messageId={}, attachments={}", orderId, messageId, attachments.size());
        return toDto(message, userId);
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    /** Loads the order and checks that the user is its customer, current brigade, or an admin. */
    private Order loadAccessible(UUID orderId, UUID userId, String role) {
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        orderAccessChecker.checkAccess(order, userId);
        if (!ADMIN.equals(role)) {
            boolean customer = order.getCustomer().getId().equals(userId);
            boolean brigade =
                    order.getBrigade() != null && order.getBrigade().getId().equals(userId);
            if (!customer && !brigade) {
                throw new ForbiddenException("Вы не участник этого заказа");
            }
        }
        return order;
    }

    /** Write access: not admin, the order has a brigade and is not cancelled. */
    private void requireWritable(Order order, String role) {
        if (ADMIN.equals(role)) {
            throw new ForbiddenException("Администратор может только читать переписку");
        }
        requireBrigade(order);
        if (!isWritable(order)) {
            throw new BusinessException(ErrorCode.CHAT_READ_ONLY);
        }
    }

    private static String lockKey(UUID orderId) {
        return "order-chat:" + orderId;
    }

    private UUID requireBrigade(Order order) {
        if (order.getBrigade() == null) {
            throw new BusinessException(ErrorCode.CHAT_NO_BRIGADE);
        }
        return order.getBrigade().getId();
    }

    private boolean isWritable(Order order) {
        return order.getStatus() != OrderStatus.CANCELLED;
    }

    private long countUnread(UUID orderId, UUID brigadeId, UUID userId) {
        return readRepository
                .findById(new OrderChatRead.Key(orderId, userId))
                .map(r -> messageRepository.countUnreadSince(orderId, brigadeId, userId, r.getLastReadAt()))
                .orElseGet(() -> messageRepository.countUnread(orderId, brigadeId, userId));
    }

    private OrderMessage findCursor(UUID messageId, UUID orderId, UUID brigadeId) {
        return messageRepository
                .findInConversation(messageId, orderId, brigadeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHAT_INVALID_MESSAGE, "Некорректный курсор"));
    }

    /** Validates text and files, returns non-empty files. */
    private List<MultipartFile> validate(String text, List<MultipartFile> files) {
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new BusinessException(
                    ErrorCode.CHAT_INVALID_MESSAGE,
                    "Сообщение слишком длинное: максимум " + MAX_TEXT_LENGTH + " символов");
        }
        List<MultipartFile> images = files == null
                ? List.of()
                : files.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (images.size() > MAX_FILES) {
            throw new BusinessException(
                    ErrorCode.CHAT_INVALID_MESSAGE, "К сообщению можно прикрепить не более " + MAX_FILES + " фото");
        }
        for (MultipartFile f : images) {
            String type = f.getContentType();
            if (type == null || !IMAGE_TYPES.contains(type.toLowerCase())) {
                throw new BusinessException(
                        ErrorCode.CHAT_INVALID_MESSAGE, "Допустимы только изображения JPEG, PNG или WebP");
            }
            if (f.getSize() > MAX_FILE_SIZE) {
                throw new BusinessException(ErrorCode.CHAT_INVALID_MESSAGE, "Размер фото не должен превышать 10 МБ");
            }
        }
        if (text.isEmpty() && images.isEmpty()) {
            throw new BusinessException(ErrorCode.CHAT_INVALID_MESSAGE, "Напишите сообщение или приложите фото");
        }
        return images;
    }

    /** Uploads the photos by explicit keys derived from the validated content type; collects keys for cleanup. */
    private List<OrderMessageAttachment> uploadAttachments(
            String bucket, UUID orderId, UUID messageId, List<MultipartFile> images, List<String> uploaded) {
        List<OrderMessageAttachment> result = new ArrayList<>();
        int position = 0;
        for (MultipartFile f : images) {
            String type = f.getContentType().toLowerCase();
            String key = "chat/" + orderId + "/" + messageId + "/" + UUID.randomUUID() + "." + EXTENSIONS.get(type);
            storageService.uploadWithKey(bucket, f, key);
            uploaded.add(key);
            result.add(OrderMessageAttachment.builder()
                    .objectKey(key)
                    .contentType(type)
                    .sizeBytes(f.getSize())
                    .originalName(cut(f.getOriginalFilename(), 255))
                    .position((short) position++)
                    .build());
        }
        return result;
    }

    private void cleanUp(String bucket, List<String> keys) {
        for (String key : keys) {
            try {
                storageService.delete(bucket, key);
            } catch (RuntimeException cleanup) {
                log.warn("Failed to clean up chat attachment {}", key, cleanup);
            }
        }
    }

    /** One unread CHAT notification per conversation: no new notification (and no push) while it is unread. */
    private void notifyRecipient(Order order, User sender, OrderMessage message) {
        User recipient = order.getCustomer().getId().equals(sender.getId()) ? order.getBrigade() : order.getCustomer();
        String link = link(order.getId());
        if (notificationRepository.existsByUserIdAndTypeAndLinkAndIsReadFalse(
                recipient.getId(), NotificationState.CHAT, link)) {
            return;
        }
        String prefix = "Новое сообщение по заказу «";
        String suffix = "»";
        String orderTitle = cut(order.getTitle(), NOTIFICATION_TITLE_MAX - prefix.length() - suffix.length());
        String body;
        String text = message.getText();
        if (text == null || text.isEmpty()) {
            body = "Фото";
        } else {
            body = text.length() > NOTIFICATION_BODY_MAX ? text.substring(0, NOTIFICATION_BODY_MAX) + "…" : text;
        }
        notificationService.send(recipient.getId(), NotificationState.CHAT, prefix + orderTitle + suffix, body, link);
    }

    OrderMessageDto toDto(OrderMessage m, UUID currentUserId) {
        String bucket = minioConfig.getBuckets().getMedia();
        List<OrderMessageDto.Attachment> attachments = m.getAttachments().stream()
                .map(a -> new OrderMessageDto.Attachment(
                        a.getId(),
                        storageService.getPresignedUrl(bucket, a.getObjectKey(), ATTACHMENT_URL_TTL_SECONDS),
                        a.getContentType(),
                        a.getSizeBytes()))
                .toList();
        User sender = m.getSender();
        return new OrderMessageDto(
                m.getId(),
                sender.getId(),
                sender.getFullName(),
                sender.getRole().name(),
                sender.getId().equals(currentUserId),
                m.getText(),
                attachments,
                m.getCreatedAt());
    }

    private static String link(UUID orderId) {
        return "/orders/" + orderId + "/chat";
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
