package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractServiceTest {

    @Mock
    private ContractPdfService contractPdfService;

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private ContractHistoryService historyService;

    private ContractService contractService;

    private Order order;
    private User customer;
    private User brigade;
    private Contract contract;
    private final UUID orderId = UUID.randomUUID();
    private final UUID contractId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-24T10:00:00Z"), ZoneId.of("Asia/Almaty"));
        contractService = new ContractService(
                contractPdfService, contractRepository, orderRepository, orderAccessChecker, historyService, clock);

        customer = User.builder()
                .fullName("Иванов Иван")
                .iin("900101300123")
                .phone("+77011112233")
                .build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder()
                .fullName("Сейтов Сейткали")
                .iin("850202400456")
                .phone("+77019998877")
                .build();
        brigade.setId(UUID.randomUUID());

        Milestone m1 = Milestone.builder().dueDate(LocalDate.of(2026, 12, 10)).build();
        Milestone m2 = Milestone.builder().dueDate(LocalDate.of(2027, 1, 20)).build();
        order = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("Ремонт ванной")
                .description("Плитка и сантехника")
                .address("ул. Абая 1")
                .city("Алматы")
                .totalAmount(500_000L)
                .status(OrderStatus.ACTIVE)
                .milestones(new ArrayList<>(List.of(m1, m2)))
                .build();
        order.setId(orderId);

        contract = Contract.builder()
                .order(order)
                .number("SC-2026-000001")
                .status(ContractStatus.PENDING_FILLING)
                .build();
        contract.setId(contractId);

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(contractRepository.save(any(Contract.class))).thenAnswer(i -> {
            Contract c = i.getArgument(0);
            if (c.getId() == null) c.setId(contractId);
            return c;
        });
    }

    @Test
    void createDraft_prefillsFromOrderAndAccounts() {
        when(contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(orderId, ContractStatus.CANCELLED))
                .thenReturn(Optional.empty());
        when(contractRepository.nextContractNumber()).thenReturn(42L);

        ContractDto dto = contractService.createDraftContract(orderId, customer.getId());

        assertEquals("SC-2026-000042", dto.number());
        assertEquals(1, dto.revision());
        assertEquals("Иванов Иван", dto.customerFullName());
        assertEquals("+77011112233", dto.customerPhone());
        assertEquals("850202400456", dto.brigadeIin());
        assertEquals("+77019998877", dto.brigadePhone());
        assertEquals("Ремонт ванной. Плитка и сантехника", dto.workDescription());
        assertEquals("Алматы", dto.workCity());
        assertEquals(500_000L, dto.totalAmount(), "amount comes from the order, not typed in (K-4)");
        assertEquals(LocalDate.of(2026, 11, 24), dto.startDate());
        assertEquals(LocalDate.of(2027, 1, 20), dto.endDate(), "the latest milestone due date");
        assertFalse(dto.customerApproved());
        verify(historyService).created(any(Contract.class), eq(customer.getId()));
    }

    @Test
    void createDraft_returnsExistingDraft() {
        when(contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(orderId, ContractStatus.CANCELLED))
                .thenReturn(Optional.of(contract));

        ContractDto dto = contractService.createDraftContract(orderId, customer.getId());

        assertEquals(contractId, dto.id());
        verify(contractRepository, never()).save(any());
    }

    @Test
    void createDraft_rejectsWhenFullySigned() {
        contract.setStatus(ContractStatus.FULLY_SIGNED);
        when(contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(orderId, ContractStatus.CANCELLED))
                .thenReturn(Optional.of(contract));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> contractService.createDraftContract(orderId, customer.getId()));
        assertEquals(ErrorCode.CONTRACT_ALREADY_SIGNED, ex.getErrorCode());
    }

    @Test
    void createDraft_requiresAcceptedOrder() {
        order.setStatus(OrderStatus.PENDING_BRIGADE);
        when(contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(orderId, ContractStatus.CANCELLED))
                .thenReturn(Optional.empty());

        BusinessException ex = assertThrows(
                BusinessException.class, () -> contractService.createDraftContract(orderId, customer.getId()));
        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void createDraft_onlyCustomer() {
        assertThrows(ForbiddenException.class, () -> contractService.createDraftContract(orderId, brigade.getId()));
    }

    @Test
    void getContract_success() {
        when(contractRepository.findByIdAndOrderId(contractId, orderId)).thenReturn(Optional.of(contract));

        ContractDto dto = contractService.getContract(orderId, customer.getId(), contractId);

        assertEquals("SC-2026-000001", dto.number());
        verify(orderAccessChecker).checkAccess(order, customer.getId());
    }

    @Test
    void listContracts_success() {
        when(contractRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(List.of(contract));

        assertEquals(1, contractService.listContracts(orderId, customer.getId()).size());
    }

    @Test
    void pdfUrl_notAvailableDuringNegotiation() {
        when(contractRepository.findByIdAndOrderId(contractId, orderId)).thenReturn(Optional.of(contract));

        assertThrows(
                BusinessException.class,
                () -> contractService.getContractPdfUrl(orderId, customer.getId(), contractId));
    }

    @Test
    void pdfUrl_generating() {
        contract.setStatus(ContractStatus.READY_FOR_GENERATION);
        when(contractRepository.findByIdAndOrderId(contractId, orderId)).thenReturn(Optional.of(contract));

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> contractService.getContractPdfUrl(orderId, customer.getId(), contractId));
        assertEquals(ErrorCode.CONTRACT_PDF_GENERATING, ex.getErrorCode());
    }

    @Test
    void pdfUrl_prefersSignedCopy() {
        contract.setStatus(ContractStatus.FULLY_SIGNED);
        contract.setPdfKey("contracts/x/r1.pdf");
        contract.setSignedPdfKey("contracts/x/signed-r1.pdf");
        when(contractRepository.findByIdAndOrderId(contractId, orderId)).thenReturn(Optional.of(contract));
        when(contractPdfService.presignedUrl("contracts/x/signed-r1.pdf")).thenReturn("http://signed");

        assertEquals("http://signed", contractService.getContractPdfUrl(orderId, customer.getId(), contractId));
    }

    @Test
    void pdfUrl_forSigning() {
        contract.setStatus(ContractStatus.PENDING_SIGN);
        contract.setPdfKey("contracts/x/r1.pdf");
        when(contractRepository.findByIdAndOrderId(contractId, orderId)).thenReturn(Optional.of(contract));
        when(contractPdfService.presignedUrl("contracts/x/r1.pdf")).thenReturn("http://r1");

        assertEquals("http://r1", contractService.getContractPdfUrl(orderId, customer.getId(), contractId));
    }
}
