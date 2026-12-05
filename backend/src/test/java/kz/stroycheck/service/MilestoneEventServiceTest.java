package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.MilestoneEventDto;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneEvent;
import kz.stroycheck.entity.MilestoneEventType;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.PaymentMethod;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.MilestoneEventRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MilestoneEventServiceTest {

    @Mock
    private MilestoneEventRepository eventRepository;

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-24T10:00:00Z"), ZoneId.of("Asia/Almaty"));

    private MilestoneEventService service() {
        return new MilestoneEventService(eventRepository, milestoneRepository, orderAccessChecker, clock);
    }

    @Test
    void record_StoresPayloadAsStrings_DropsNulls() {
        UUID milestoneId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();

        service()
                .record(
                        milestoneId,
                        actor,
                        MilestoneEventType.PAYMENT_MARKED_PAID,
                        "method",
                        PaymentMethod.CASH,
                        "amount",
                        new BigDecimal("10.50"),
                        "receipt",
                        null);

        ArgumentCaptor<MilestoneEvent> captor = ArgumentCaptor.forClass(MilestoneEvent.class);
        verify(eventRepository).save(captor.capture());
        MilestoneEvent e = captor.getValue();
        assertEquals(milestoneId, e.getMilestoneId());
        assertEquals(actor, e.getActorId());
        assertEquals("CASH", e.getPayload().get("method"));
        assertEquals("10.50", e.getPayload().get("amount"));
        assertFalse(e.getPayload().containsKey("receipt"));
        assertEquals(OffsetDateTime.now(clock), e.getCreatedAt());
    }

    @Test
    void record_OddPayload_Rejected() {
        assertThrows(IllegalArgumentException.class, () -> service()
                .record(UUID.randomUUID(), null, MilestoneEventType.SUBMITTED, "key"));
    }

    @Test
    void getEvents_ChecksAccessAndOrder() {
        Order order = Order.builder().build();
        order.setId(UUID.randomUUID());
        Milestone m = Milestone.builder().order(order).build();
        m.setId(UUID.randomUUID());
        UUID user = UUID.randomUUID();
        when(milestoneRepository.findById(m.getId())).thenReturn(Optional.of(m));
        MilestoneEvent e = MilestoneEvent.builder()
                .id(UUID.randomUUID())
                .milestoneId(m.getId())
                .type(MilestoneEventType.SUBMITTED)
                .createdAt(OffsetDateTime.now(clock))
                .build();
        when(eventRepository.findByMilestoneIdOrderByCreatedAtAsc(m.getId())).thenReturn(List.of(e));

        List<MilestoneEventDto> events = service().getEvents(order.getId(), m.getId(), user);

        assertEquals(1, events.size());
        assertEquals(MilestoneEventType.SUBMITTED, events.get(0).type());
        verify(orderAccessChecker).checkAccess(order, user);
        assertThrows(BusinessException.class, () -> service().getEvents(UUID.randomUUID(), m.getId(), user));
    }

    @Test
    void getEvents_UnknownMilestone_NotFound() {
        UUID id = UUID.randomUUID();
        when(milestoneRepository.findById(id)).thenReturn(Optional.empty());
        assertThrows(
                ResourceNotFoundException.class, () -> service().getEvents(UUID.randomUUID(), id, UUID.randomUUID()));
    }
}
