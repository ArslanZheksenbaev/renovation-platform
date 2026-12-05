package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.dto.UpdateContractRequest;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.kafka.event.ContractPdfEvent;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractWorkflowServiceTest {

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private CriteriaService criteriaService;

    @Mock
    private ContractHistoryService historyService;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private ContractWorkflowService service;

    private User customer;
    private User brigade;
    private Order order;
    private Contract contract;
    private final UUID orderId = UUID.randomUUID();
    private final UUID contractId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        customer = User.builder().phone("+77011112233").build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder().phone("+77019998877").build();
        brigade.setId(UUID.randomUUID());
        order = Order.builder().customer(customer).brigade(brigade).build();
        order.setId(orderId);

        contract = Contract.builder()
                .order(order)
                .number("SC-2026-000001")
                .revision(1)
                .status(ContractStatus.PENDING_FILLING)
                .customerFullName("Иванов Иван")
                .customerIin("900101300123")
                .brigadeFullName("Сейтов Сейткали")
                .brigadeIin("850202400456")
                .workDescription("Ремонт ванной")
                .workAddress("ул. Абая 1")
                .workCity("Алматы")
                .totalAmount(500_000L)
                .startDate(LocalDate.of(2026, 12, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        contract.setId(contractId);

        when(contractRepository.findByIdWithLock(contractId)).thenReturn(Optional.of(contract));
        when(contractRepository.save(any(Contract.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static UpdateContractRequest edit(
            int baseRevision, String customerFullName, String brigadeFullName, LocalDate endDate, String conditions) {
        return new UpdateContractRequest(
                baseRevision,
                "комментарий",
                customerFullName,
                null,
                null,
                brigadeFullName,
                null,
                null,
                null,
                null,
                null,
                null,
                endDate,
                null,
                null,
                conditions);
    }

    // ── Edit ────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    @Test
    void edit_sharedTerm_bumpsRevisionResetsApprovalsAndRecordsDiff() {
        contract.setCustomerReady(true);
        contract.setBrigadierReady(true);

        ContractDto dto = service.update(
                orderId, contractId, brigade.getId(), edit(1, null, null, LocalDate.of(2027, 1, 15), null));

        assertEquals(2, dto.revision());
        assertFalse(dto.customerApproved());
        assertFalse(dto.brigadeApproved());
        assertEquals(LocalDate.of(2027, 1, 15), dto.endDate());

        ArgumentCaptor<List<Map<String, String>>> diff = ArgumentCaptor.forClass(List.class);
        verify(historyService).edited(eq(contract), eq(brigade.getId()), diff.capture(), eq("комментарий"));
        assertEquals("endDate", diff.getValue().get(0).get("field"));
        assertEquals("2026-12-31", diff.getValue().get(0).get("oldValue"));
        assertEquals("2027-01-15", diff.getValue().get(0).get("newValue"));
        verify(notificationService)
                .send(eq(customer.getId()), any(), eq("Договор изменён"), contains("дата окончания"), any());
    }

    @Test
    void edit_withoutChanges_keepsRevisionAndApprovals() {
        contract.setCustomerReady(true);

        ContractDto dto =
                service.update(orderId, contractId, customer.getId(), edit(1, "Иванов Иван", null, null, null));

        assertEquals(1, dto.revision());
        assertTrue(dto.customerApproved());
        verify(historyService, never()).edited(any(), any(), any(), any());
        verify(contractRepository, never()).save(any());
    }

    @Test
    void edit_staleRevision_conflict() {
        contract.setRevision(3);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.update(orderId, contractId, customer.getId(), edit(2, null, null, null, "x")));
        assertEquals(ErrorCode.CONTRACT_REVISION_CONFLICT, ex.getErrorCode());
    }

    @Test
    void edit_customerCannotChangeBrigadeFields() {
        assertThrows(
                ForbiddenException.class,
                () -> service.update(orderId, contractId, customer.getId(), edit(1, null, "Другое имя", null, null)));
    }

    @Test
    void edit_brigadeCannotChangeCustomerFields() {
        assertThrows(
                ForbiddenException.class,
                () -> service.update(orderId, contractId, brigade.getId(), edit(1, "Другое имя", null, null, null)));
    }

    @Test
    void edit_emptyStringClearsTextField() {
        contract.setSpecialConditions("материалы заказчика");

        ContractDto dto = service.update(orderId, contractId, customer.getId(), edit(1, null, null, null, "  "));

        assertNull(dto.specialConditions());
        assertEquals(2, dto.revision());
    }

    @Test
    void edit_endBeforeStart_rejected() {
        assertThrows(
                BusinessException.class,
                () -> service.update(
                        orderId, contractId, customer.getId(), edit(1, null, null, LocalDate.of(2026, 11, 1), null)));
    }

    @Test
    void edit_notInNegotiation_rejected() {
        contract.setStatus(ContractStatus.PENDING_SIGN);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.update(orderId, contractId, customer.getId(), edit(1, null, null, null, "x")));
        assertEquals(ErrorCode.CONTRACT_NOT_EDITABLE, ex.getErrorCode());
    }

    @Test
    void edit_fullySigned_rejected() {
        contract.setStatus(ContractStatus.FULLY_SIGNED);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.update(orderId, contractId, customer.getId(), edit(1, null, null, null, "x")));
        assertEquals(ErrorCode.CONTRACT_ALREADY_SIGNED, ex.getErrorCode());
    }

    @Test
    void edit_penaltyComparedByValue() {
        ContractDto dto = service.update(
                orderId,
                contractId,
                customer.getId(),
                new UpdateContractRequest(
                        1,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        new BigDecimal("0.5"),
                        null));

        assertEquals(1, dto.revision(), "0.5 equals the default 0.50");
    }

    @Test
    void edit_wrongOrder_notFound() {
        assertThrows(
                Exception.class,
                () -> service.update(UUID.randomUUID(), contractId, customer.getId(), edit(1, null, null, null, "x")));
    }

    // ── Approve ─────────────────────────────────────────────────

    @Test
    void approve_firstParty_waitsForOther() {
        ContractDto dto = service.approve(orderId, contractId, customer.getId(), 1);

        assertTrue(dto.customerApproved());
        assertEquals(ContractStatus.PENDING_FILLING, dto.status());
        assertEquals("+77011112233", dto.customerPhone(), "account phone is used for signing");
        verify(historyService).approved(contract, customer.getId());
        verify(eventPublisher, never()).publishEvent(any());
        verify(notificationService).send(eq(brigade.getId()), any(), any(), any(), any());
    }

    @Test
    void approve_bothParties_generatesPdf() {
        contract.setCustomerReady(true);

        ContractDto dto = service.approve(orderId, contractId, brigade.getId(), 1);

        assertEquals(ContractStatus.READY_FOR_GENERATION, dto.status());
        verify(criteriaService).requireCriteriaForContract(orderId);
        verify(eventPublisher).publishEvent(any(ContractPdfEvent.class));
    }

    @Test
    void approve_staleRevision_conflict() {
        contract.setRevision(2);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.approve(orderId, contractId, customer.getId(), 1));
        assertEquals(ErrorCode.CONTRACT_REVISION_CONFLICT, ex.getErrorCode());
    }

    @Test
    void approve_incomplete_rejected() {
        contract.setCustomerIin("123");
        contract.setEndDate(null);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.approve(orderId, contractId, customer.getId(), 1));
        assertEquals(ErrorCode.CONTRACT_INCOMPLETE, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("customerIin"));
        assertTrue(ex.getMessage().contains("endDate"));
    }

    @Test
    void approve_ownFieldsOnly_otherPartyMayBeIncomplete() {
        contract.setBrigadeIin(null);

        ContractDto dto = service.approve(orderId, contractId, customer.getId(), 1);

        assertTrue(dto.customerApproved());
    }

    @Test
    void approve_criteriaMissing_blocksGeneration() {
        contract.setCustomerReady(true);
        doThrow(new BusinessException(ErrorCode.CRITERIA_MISSING))
                .when(criteriaService)
                .requireCriteriaForContract(orderId);

        assertThrows(BusinessException.class, () -> service.approve(orderId, contractId, brigade.getId(), 1));
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void approve_strangerForbidden() {
        assertThrows(ForbiddenException.class, () -> service.approve(orderId, contractId, UUID.randomUUID(), 1));
    }

    // ── Reopen ──────────────────────────────────────────────────

    @Test
    void reopen_afterOneSignature_resetsEverything() {
        contract.setStatus(ContractStatus.CUSTOMER_SIGNED);
        contract.setCustomerReady(true);
        contract.setBrigadierReady(true);
        contract.setCustomerSignedAt(OffsetDateTime.now());

        ContractDto dto = service.reopen(orderId, contractId, brigade.getId(), " неверный адрес ");

        assertEquals(ContractStatus.PENDING_FILLING, dto.status());
        assertEquals(2, dto.revision());
        assertNull(dto.customerSignedAt());
        assertFalse(dto.customerApproved());
        assertFalse(dto.brigadeApproved());
        verify(historyService).reopened(contract, brigade.getId(), "неверный адрес");
        verify(notificationService).send(eq(customer.getId()), any(), any(), contains("неверный адрес"), any());
    }

    @Test
    void reopen_fullySigned_rejected() {
        contract.setStatus(ContractStatus.FULLY_SIGNED);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.reopen(orderId, contractId, customer.getId(), "x"));
        assertEquals(ErrorCode.CONTRACT_ALREADY_SIGNED, ex.getErrorCode());
    }

    @Test
    void reopen_duringNegotiation_rejected() {
        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.reopen(orderId, contractId, customer.getId(), "x"));
        assertEquals(ErrorCode.CONTRACT_NOT_EDITABLE, ex.getErrorCode());
    }
}
