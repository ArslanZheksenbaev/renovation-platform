package kz.stroycheck.kafka;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.UUID;
import kz.stroycheck.service.MilestoneActService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MilestoneActConsumerTest {

    @Mock
    private MilestoneActService actService;

    @InjectMocks
    private MilestoneActConsumer consumer;

    @Test
    void generatesAct() {
        UUID id = UUID.randomUUID();

        consumer.consume(id.toString());

        verify(actService).generate(id);
    }

    @Test
    void rethrowsForKafkaRetry() {
        when(actService.generate(any())).thenThrow(new RuntimeException("minio down"));

        assertThrows(
                RuntimeException.class, () -> consumer.consume(UUID.randomUUID().toString()));
    }
}
