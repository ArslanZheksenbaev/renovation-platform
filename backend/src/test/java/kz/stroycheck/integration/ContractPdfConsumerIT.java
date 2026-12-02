package kz.stroycheck.integration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.service.ContractPdfService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;

public class ContractPdfConsumerIT extends BaseIntegrationTest {

    @MockBean
    private ContractPdfService contractPdfService;

    @Autowired
    private ContractRepository contractRepository;

    @BeforeEach
    void setUp() {
        contractRepository.deleteAll();
    }

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private kz.stroycheck.kafka.ContractPdfConsumer contractPdfConsumer;

    @Test
    void consumesMessageAndGeneratesPdf() throws Exception {
        kz.stroycheck.entity.User customer = kz.stroycheck.entity.User.builder()
                .email("c@ex.com")
                .phone("+77777777777")
                .passwordHash("h")
                .fullName("C")
                .role(kz.stroycheck.entity.UserRole.CUSTOMER)
                .build();
        userRepository.saveAndFlush(customer);

        kz.stroycheck.entity.Order order = kz.stroycheck.entity.Order.builder()
                .title("T")
                .address("A")
                .city("C")
                .totalAmount(1L)
                .customer(customer)
                .build();
        orderRepository.saveAndFlush(order);

        Contract contract = Contract.builder()
                .order(order)
                .number("SC-2026-" + System.nanoTime() % 1_000_000)
                .status(ContractStatus.READY_FOR_GENERATION)
                .totalAmount(5000L)
                .build();
        contractRepository.saveAndFlush(contract);

        String key = ContractPdfService.revisionKey(contract, 1);
        doReturn(new ContractPdfService.StoredPdf(key, "sha"))
                .when(contractPdfService)
                .renderAndStore(any(Contract.class), eq(key));

        // Act
        contractPdfConsumer.consume(contract.getId().toString());

        // Assert: the PDF of revision 1 is ready for signing
        verify(contractPdfService, timeout(5000)).renderAndStore(any(Contract.class), eq(key));
        Contract saved = contractRepository.findById(contract.getId()).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(ContractStatus.PENDING_SIGN, saved.getStatus());
        org.junit.jupiter.api.Assertions.assertEquals(key, saved.getPdfKey());
        org.junit.jupiter.api.Assertions.assertEquals("sha", saved.getPdfSha256());
    }
}
