package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.CriterionDto;
import kz.stroycheck.dto.CriterionProposalRequest;
import kz.stroycheck.dto.CriterionRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.MilestoneCriterionRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CriteriaServiceTest {

    @Mock
    private MilestoneCriterionRepository criterionRepository;

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private NotificationService notificationService;

    @Mock
    private ContractHistoryService historyService;

    @InjectMocks
    private CriteriaService service;

    private final UUID orderId = UUID.randomUUID();
    private final UUID milestoneId = UUID.randomUUID();
    private User customer;
    private User brigade;
    private Order order;
    private Milestone milestone;

    @BeforeEach
    void setUp() {
        customer = User.builder().build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder().build();
        brigade.setId(UUID.randomUUID());
        order = Order.builder().customer(customer).brigade(brigade).build();
        order.setId(orderId);
        milestone = Milestone.builder()
                .order(order)
                .title("Стяжка")
                .status(MilestoneStatus.PENDING)
                .media(new ArrayList<>())
                .criteria(new ArrayList<>())
                .build();
        milestone.setId(milestoneId);

        when(milestoneRepository.findById(milestoneId)).thenReturn(Optional.of(milestone));
        when(criterionRepository.save(any())).thenAnswer(i -> {
            MilestoneCriterion c = i.getArgument(0);
            if (c.getId() == null) {
                c.setId(UUID.randomUUID());
            }
            return c;
        });
        when(contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(orderId, ContractStatus.CANCELLED))
                .thenReturn(Optional.empty());
    }

    private MilestoneCriterion existing(String text) {
        MilestoneCriterion c = MilestoneCriterion.builder()
                .milestone(milestone)
                .text(text)
                .state(CriterionState.ACTIVE)
                .build();
        c.setId(UUID.randomUUID());
        milestone.getCriteria().add(c);
        return c;
    }

    private Contract contract(ContractStatus status) {
        Contract c = Contract.builder().order(order).status(status).build();
        c.setId(UUID.randomUUID());
        c.setCustomerSignedAt(java.time.OffsetDateTime.now());
        when(contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(orderId, ContractStatus.CANCELLED))
                .thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void createInitial_SavesActiveCriteriaInOrder() {
        service.createInitial(
                milestone, List.of(new CriterionRequest(" Ровно ", true), new CriterionRequest("Чисто", false)));

        assertEquals(2, milestone.getCriteria().size());
        MilestoneCriterion first = milestone.getCriteria().get(0);
        assertEquals("Ровно", first.getText());
        assertTrue(first.isPhotoRequired());
        assertEquals(CriterionState.ACTIVE, first.getState());
        assertEquals(1, milestone.getCriteria().get(1).getSortOrder());
        verify(criterionRepository).saveAll(anyList());
    }

    @Test
    void createInitial_NoCriteria_DoesNothing() {
        service.createInitial(milestone, null);
        verifyNoInteractions(criterionRepository);
    }

    @Test
    void replaceCriteria_ByCustomer_ReplacesAll() {
        existing("Старый");

        List<CriterionDto> result = service.replaceCriteria(
                orderId, milestoneId, customer.getId(), List.of(new CriterionRequest("Новый", false)));

        assertEquals(1, result.size());
        assertEquals("Новый", milestone.getCriteria().get(0).getText());
        verify(milestoneRepository).save(milestone);
    }

    @Test
    void replaceCriteria_Empty_Rejected() {
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.replaceCriteria(orderId, milestoneId, customer.getId(), List.of()));
        assertEquals(ErrorCode.CRITERIA_MISSING, ex.getErrorCode());
    }

    @Test
    void replaceCriteria_ByBrigade_Forbidden() {
        assertThrows(
                ForbiddenException.class,
                () -> service.replaceCriteria(
                        orderId, milestoneId, brigade.getId(), List.of(new CriterionRequest("x", false))));
    }

    @Test
    void replaceCriteria_AfterFullySigned_Frozen() {
        contract(ContractStatus.FULLY_SIGNED);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.replaceCriteria(
                        orderId, milestoneId, customer.getId(), List.of(new CriterionRequest("x", false))));
        assertEquals(ErrorCode.CRITERIA_FROZEN, ex.getErrorCode());
    }

    @Test
    void replaceCriteria_AfterWorkStarted_Frozen() {
        milestone.setStatus(MilestoneStatus.SUBMITTED);

        assertThrows(
                BusinessException.class,
                () -> service.replaceCriteria(
                        orderId, milestoneId, customer.getId(), List.of(new CriterionRequest("x", false))));
    }

    @Test
    void replaceCriteria_AfterPdfGenerated_ReturnsContractToNegotiation() {
        Contract c = contract(ContractStatus.CUSTOMER_SIGNED);
        c.setCustomerReady(true);
        c.setBrigadierReady(true);

        service.replaceCriteria(orderId, milestoneId, customer.getId(), List.of(new CriterionRequest("x", false)));

        // TZ-3 (K-11): both parties approve the contract with the new criteria again
        assertEquals(ContractStatus.PENDING_FILLING, c.getStatus());
        assertNull(c.getCustomerSignedAt());
        assertFalse(c.isCustomerReady());
        assertFalse(c.isBrigadierReady());
        assertEquals(2, c.getRevision());
        verify(contractRepository).save(c);
        verify(historyService).reopened(eq(c), isNull(), contains("Стяжка"));
        verify(notificationService, times(2))
                .send(any(), eq(NotificationState.ORDER), eq("Договор обновлён"), anyString(), anyString());
    }

    @Test
    void replaceCriteria_WhileNegotiating_NoApprovals_DoesNotTouchContract() {
        Contract c = contract(ContractStatus.PENDING_FILLING);

        service.replaceCriteria(orderId, milestoneId, customer.getId(), List.of(new CriterionRequest("x", false)));

        assertEquals(ContractStatus.PENDING_FILLING, c.getStatus());
        assertEquals(1, c.getRevision());
        verify(contractRepository, never()).save(any(Contract.class));
        verifyNoInteractions(historyService);
    }

    @Test
    void replaceCriteria_WhileNegotiating_ResetsApprovals() {
        Contract c = contract(ContractStatus.PENDING_FILLING);
        c.setCustomerReady(true);

        service.replaceCriteria(orderId, milestoneId, customer.getId(), List.of(new CriterionRequest("x", false)));

        assertFalse(c.isCustomerReady());
        assertEquals(2, c.getRevision());
        verify(historyService).reopened(eq(c), isNull(), anyString());
    }

    @Test
    void propose_ChangeOfExisting_ThenAccept() {
        MilestoneCriterion c = existing("Старый");

        service.propose(orderId, milestoneId, brigade.getId(), new CriterionProposalRequest(c.getId(), "Новый", true));
        assertEquals("Новый", c.getProposedText());
        assertEquals("Старый", c.getText());
        verify(notificationService).send(eq(customer.getId()), any(), anyString(), anyString(), anyString());

        CriterionDto dto = service.acceptProposal(orderId, milestoneId, c.getId(), customer.getId());
        assertEquals("Новый", dto.text());
        assertTrue(dto.photoRequired());
        assertNull(c.getProposedText());
    }

    @Test
    void propose_New_ThenReject_Removes() {
        CriterionDto proposed = service.propose(
                orderId, milestoneId, brigade.getId(), new CriterionProposalRequest(null, "Доп. критерий", null));
        assertEquals(CriterionState.PROPOSED, proposed.state());
        assertEquals(1, milestone.getCriteria().size());

        service.rejectProposal(orderId, milestoneId, proposed.id(), customer.getId());

        assertTrue(milestone.getCriteria().isEmpty());
        verify(criterionRepository).delete(any(MilestoneCriterion.class));
    }

    @Test
    void propose_New_ThenAccept_BecomesActive() {
        CriterionDto proposed = service.propose(
                orderId, milestoneId, brigade.getId(), new CriterionProposalRequest(null, "Доп. критерий", true));

        CriterionDto accepted = service.acceptProposal(orderId, milestoneId, proposed.id(), customer.getId());

        assertEquals(CriterionState.ACTIVE, accepted.state());
    }

    @Test
    void rejectChangeProposal_KeepsOriginal() {
        MilestoneCriterion c = existing("Старый");
        c.setProposedText("Новый");

        service.rejectProposal(orderId, milestoneId, c.getId(), customer.getId());

        assertEquals("Старый", c.getText());
        assertNull(c.getProposedText());
    }

    @Test
    void acceptWithoutProposal_Rejected() {
        MilestoneCriterion c = existing("Старый");

        assertThrows(
                BusinessException.class,
                () -> service.acceptProposal(orderId, milestoneId, c.getId(), customer.getId()));
        assertThrows(
                BusinessException.class,
                () -> service.rejectProposal(orderId, milestoneId, c.getId(), customer.getId()));
    }

    @Test
    void propose_ByCustomer_Forbidden() {
        assertThrows(
                ForbiddenException.class,
                () -> service.propose(
                        orderId, milestoneId, customer.getId(), new CriterionProposalRequest(null, "x", null)));
    }

    @Test
    void propose_UnknownCriterion_NotFound() {
        assertThrows(
                ResourceNotFoundException.class,
                () -> service.propose(
                        orderId,
                        milestoneId,
                        brigade.getId(),
                        new CriterionProposalRequest(UUID.randomUUID(), "x", null)));
    }

    @Test
    void milestoneOfOtherOrder_Rejected() {
        assertThrows(
                BusinessException.class, () -> service.getCriteria(UUID.randomUUID(), milestoneId, customer.getId()));
    }

    @Test
    void getCriteria_ChecksAccess() {
        MilestoneCriterion c = existing("A");
        when(criterionRepository.findByMilestoneIdOrderBySortOrderAsc(milestoneId))
                .thenReturn(List.of(c));

        assertEquals(
                1, service.getCriteria(orderId, milestoneId, brigade.getId()).size());
        verify(orderAccessChecker).checkAccess(order, brigade.getId());
    }

    @Test
    void requireCriteriaForContract_MissingCriteria_ListsMilestones() {
        when(milestoneRepository.countByOrderId(orderId)).thenReturn(2L);
        when(criterionRepository.findMilestonesWithoutCriteria(orderId)).thenReturn(List.of("Плитка"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.requireCriteriaForContract(orderId));
        assertEquals(ErrorCode.CRITERIA_MISSING, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("Плитка"));
    }

    @Test
    void requireCriteriaForContract_NoMilestones_Rejected() {
        when(milestoneRepository.countByOrderId(orderId)).thenReturn(0L);
        assertThrows(BusinessException.class, () -> service.requireCriteriaForContract(orderId));
    }

    @Test
    void requireCriteriaForContract_AllPresent_Passes() {
        when(milestoneRepository.countByOrderId(orderId)).thenReturn(1L);
        when(criterionRepository.findMilestonesWithoutCriteria(orderId)).thenReturn(List.of());

        assertDoesNotThrow(() -> service.requireCriteriaForContract(orderId));
    }

    @Test
    void templates_CoverTypicalWorks() {
        List<String> codes = service.getTemplates().stream().map(t -> t.code()).toList();
        assertEquals(List.of("SCREED", "TILE", "ELECTRIC"), codes);
        service.getTemplates().forEach(t -> assertFalse(t.criteria().isEmpty()));
    }

    @Test
    void getActiveCriteriaForOrder_Delegates() {
        service.getActiveCriteriaForOrder(orderId);
        verify(criterionRepository).findByOrderIdAndState(orderId, CriterionState.ACTIVE);
    }
}
