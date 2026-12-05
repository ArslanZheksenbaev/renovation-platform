package kz.stroycheck.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.MilestoneEventDto;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneEvent;
import kz.stroycheck.entity.MilestoneEventType;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.MilestoneEventRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only journal of milestone, payment and dispute transitions (TZ-2, p. 4).
 * Records are written in the same transaction as the transition they describe.
 */
@Service
@RequiredArgsConstructor
public class MilestoneEventService {

    private final MilestoneEventRepository eventRepository;
    private final MilestoneRepository milestoneRepository;
    private final OrderAccessChecker orderAccessChecker;
    private final Clock clock;

    /**
     * Writes a journal record.
     *
     * @param actorId user who caused the event, null for system actions
     * @param payload key/value pairs; null values are dropped
     */
    @Transactional
    public void record(UUID milestoneId, UUID actorId, MilestoneEventType type, Object... payload) {
        if (payload.length % 2 != 0) {
            throw new IllegalArgumentException("payload must be key/value pairs");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        for (int i = 0; i < payload.length; i += 2) {
            Object value = payload[i + 1];
            if (value != null) {
                data.put(String.valueOf(payload[i]), value instanceof Enum<?> e ? e.name() : String.valueOf(value));
            }
        }
        eventRepository.save(MilestoneEvent.builder()
                .milestoneId(milestoneId)
                .actorId(actorId)
                .type(type)
                .payload(data)
                .createdAt(OffsetDateTime.now(clock))
                .build());
    }

    @Transactional(readOnly = true)
    public List<MilestoneEventDto> getEvents(UUID orderId, UUID milestoneId, UUID userId) {
        Milestone m = milestoneRepository
                .findById(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.MILESTONE_NOT_FOUND));
        if (!m.getOrder().getId().equals(orderId)) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Milestone does not belong to this order");
        }
        orderAccessChecker.checkAccess(m.getOrder(), userId);
        return eventRepository.findByMilestoneIdOrderByCreatedAtAsc(milestoneId).stream()
                .map(e -> new MilestoneEventDto(
                        e.getId(), e.getMilestoneId(), e.getActorId(), e.getType(), e.getPayload(), e.getCreatedAt()))
                .toList();
    }
}
