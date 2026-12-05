package kz.stroycheck.scheduler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneStatus;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.User;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.service.MilestoneService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class AutoConfirmSchedulerTest {

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private MilestoneService milestoneService;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @org.mockito.Spy
    private java.time.Clock clock = java.time.Clock.systemUTC();

    @InjectMocks
    private AutoConfirmScheduler autoConfirmScheduler;

    @Test
    void processAutoConfirmations_ShouldNotRun_WhenLockNotAcquired() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        autoConfirmScheduler.processAutoConfirmations();

        verify(milestoneRepository, never()).findByStatusAndAutoConfirmAtBefore(any(), any(), any());
    }

    @Test
    void processAutoConfirmations_ShouldConfirmMilestones() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);

        Milestone milestone = new Milestone();
        milestone.setId(UUID.randomUUID());
        Order order = new Order();
        order.setId(UUID.randomUUID());
        User customer = new User();
        customer.setId(UUID.randomUUID());
        order.setCustomer(customer);
        milestone.setOrder(order);

        when(milestoneRepository.findByStatusAndAutoConfirmAtBefore(
                        eq(MilestoneStatus.SUBMITTED), any(OffsetDateTime.class), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(milestone)))
                .thenReturn(new PageImpl<>(List.of())); // Second call returns empty

        when(milestoneService.autoConfirmMilestone(milestone.getId())).thenReturn(true);

        autoConfirmScheduler.processAutoConfirmations();

        verify(milestoneService).autoConfirmMilestone(milestone.getId());
        verify(stringRedisTemplate).delete(anyString());
    }

    @Test
    void processAutoConfirmations_ShouldHandleException() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);

        Milestone milestone = new Milestone();
        milestone.setId(UUID.randomUUID());
        Order order = new Order();
        order.setId(UUID.randomUUID());
        User customer = new User();
        customer.setId(UUID.randomUUID());
        order.setCustomer(customer);
        milestone.setOrder(order);

        when(milestoneRepository.findByStatusAndAutoConfirmAtBefore(
                        eq(MilestoneStatus.SUBMITTED), any(OffsetDateTime.class), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(milestone)));

        doThrow(new RuntimeException("Test Error")).when(milestoneService).autoConfirmMilestone(any());

        autoConfirmScheduler.processAutoConfirmations();

        verify(milestoneService).autoConfirmMilestone(milestone.getId());
        verify(stringRedisTemplate).delete(anyString());
    }
}
