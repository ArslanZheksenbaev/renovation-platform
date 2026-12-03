package kz.stroycheck.design.estimate.service;

import static kz.stroycheck.design.estimate.service.EstimateFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.estimate.config.EstimateProperties;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ItemDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ParserPriceDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.RegionDto;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.EstimateRegion;
import kz.stroycheck.design.estimate.entity.PriceSource;
import kz.stroycheck.design.estimate.repository.EstimateItemRepository;
import kz.stroycheck.design.estimate.repository.EstimateParserPriceRepository;
import kz.stroycheck.design.estimate.repository.EstimatePriceImportRepository;
import kz.stroycheck.design.estimate.repository.EstimateRegionRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EstimateAdminServiceTest {

    @Mock
    private EstimateItemRepository itemRepository;

    @Mock
    private EstimateParserPriceRepository parserPriceRepository;

    @Mock
    private EstimatePriceImportRepository importRepository;

    @Mock
    private EstimateRegionRepository regionRepository;

    @Mock
    private UserRepository userRepository;

    private EstimateAdminService service;
    private final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new EstimateAdminService(
                itemRepository,
                parserPriceRepository,
                importRepository,
                regionRepository,
                userRepository,
                new EstimateProperties(),
                DesignTestSupport.clockAt("2026-11-28T10:00:00Z"));
        when(itemRepository.findAllByOrderByKindAscNameRuAsc()).thenReturn(List.copyOf(items().values()));
        when(parserPriceRepository.findAll())
                .thenReturn(List.copyOf(parserPrices(COLLECTED).values()));
    }

    @Test
    void items_showThePriceInForceAndItsSource() {
        List<ItemDto> items = service.listItems(null, null);

        ItemDto laminate = items.stream()
                .filter(i -> i.code().equals("MAT_LAMINATE"))
                .findFirst()
                .orElseThrow();
        assertEquals(PriceSource.PARSER, laminate.effectiveSource());
        assertEquals(5330L, laminate.effectivePrice());
        ItemDto underlay = items.stream()
                .filter(i -> i.code().equals("MAT_UNDERLAY"))
                .findFirst()
                .orElseThrow();
        assertEquals(PriceSource.MANUAL, underlay.effectiveSource());
        assertEquals(600L, underlay.effectivePrice());
        ItemDto none = items.stream()
                .filter(i -> i.code().equals("MAT_NOPRICE"))
                .findFirst()
                .orElseThrow();
        assertEquals(PriceSource.NONE, none.effectiveSource());
        assertNull(none.effectivePrice());
    }

    @Test
    void items_filterByKindAndText() {
        assertTrue(service.listItems(EstimateItemKind.WORK, null).stream()
                .allMatch(i -> i.kind() == EstimateItemKind.WORK));
        List<ItemDto> found = service.listItems(null, "  laminate ");
        assertEquals(
                List.of("MAT_LAMINATE", "WORK_LAMINATE"),
                found.stream().map(ItemDto::code).sorted().toList());
        assertTrue(service.listItems(null, "zzz").isEmpty());
    }

    @Test
    void items_oldParserPriceShowsTheManualOne() {
        when(parserPriceRepository.findAll())
                .thenReturn(List.copyOf(parserPrices(COLLECTED.minusDays(100)).values()));

        ItemDto paint = service.listItems(null, "MAT_PAINT").get(0);

        assertEquals(PriceSource.MANUAL, paint.effectiveSource());
        assertEquals(1700L, paint.effectivePrice());
    }

    @Test
    void manualPrice_isSetWithTheAuthorAndTheTime_andCanBeRemoved() {
        EstimateItem underlay = items().get("MAT_UNDERLAY");
        when(itemRepository.findById("MAT_UNDERLAY")).thenReturn(Optional.of(underlay));

        ItemDto set = service.setManualPrice("MAT_UNDERLAY", 750L, admin);

        assertEquals(750L, set.manualPrice());
        assertEquals(admin, underlay.getUpdatedBy());
        assertEquals(OffsetDateTime.parse("2026-11-28T10:00:00Z"), underlay.getUpdatedAt());
        verify(itemRepository).save(underlay);

        ItemDto removed = service.setManualPrice("MAT_UNDERLAY", null, admin);
        assertNull(removed.manualPrice());
        assertEquals(PriceSource.NONE, removed.effectiveSource());
    }

    @Test
    void manualPrice_invalidOrUnknown() {
        when(itemRepository.findById("MAT_UNDERLAY")).thenReturn(Optional.of(items().get("MAT_UNDERLAY")));
        when(itemRepository.findById("NOPE")).thenReturn(Optional.empty());

        BusinessException negative =
                assertThrows(BusinessException.class, () -> service.setManualPrice("MAT_UNDERLAY", -1L, admin));
        assertEquals(ErrorCode.ESTIMATE_INVALID_IMPORT, negative.getErrorCode());
        assertThrows(BusinessException.class, () -> service.setManualPrice("MAT_UNDERLAY", 1_000_000_000L, admin));
        assertThrows(ResourceNotFoundException.class, () -> service.setManualPrice("NOPE", 10L, admin));
    }

    @Test
    void parserPrices_areMarkedOutdatedAfterNinetyDays() {
        when(parserPriceRepository.findAll())
                .thenReturn(List.of(
                        parserPrice("laminate", "5330.01", "4390", "12020.02", 5, 101, COLLECTED),
                        parserPrice("paint", "1536.25", "1455.56", "2318.06", 3, 29, COLLECTED.minusDays(100))));

        List<ParserPriceDto> prices = service.listParserPrices();

        assertEquals("laminate", prices.get(0).category());
        assertFalse(prices.get(0).outdated());
        assertEquals("paint", prices.get(1).category());
        assertTrue(prices.get(1).outdated());
    }

    @Test
    void regions_coefficientsInRange_areSaved_newCityIsCreated() {
        when(regionRepository.findById("Алматы"))
                .thenReturn(Optional.of(EstimateRegion.builder()
                        .city("Алматы")
                        .materialsCoef(BigDecimal.ONE)
                        .worksCoef(BigDecimal.ONE)
                        .build()));
        when(regionRepository.findById("Новый")).thenReturn(Optional.empty());

        RegionDto changed = service.saveRegion("Алматы", bd("1.055"), bd("0.5"));
        RegionDto created = service.saveRegion("Новый", bd("2"), bd("1"));

        assertEquals(bd("1.06"), changed.materialsCoef());
        assertEquals(bd("0.50"), changed.worksCoef());
        assertEquals("Новый", created.city());
        verify(regionRepository, org.mockito.Mockito.times(2)).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void regions_outOfRangeIsRejected() {
        for (String[] bad : new String[][] {{"0.49", "1"}, {"1", "2.01"}, {"-1", "1"}}) {
            BusinessException e =
                    assertThrows(BusinessException.class, () -> service.saveRegion("Алматы", bd(bad[0]), bd(bad[1])));
            assertEquals(ErrorCode.ESTIMATE_INVALID_IMPORT, e.getErrorCode());
        }
        assertThrows(BusinessException.class, () -> service.saveRegion("Алматы", null, bd("1")));
        assertThrows(BusinessException.class, () -> service.saveRegion(" ", bd("1"), bd("1")));
    }

    @Test
    void regions_listPutsTheOtherCitiesLast() {
        when(regionRepository.findAll())
                .thenReturn(List.of(
                        EstimateRegion.builder()
                                .city("*")
                                .materialsCoef(bd("1.05"))
                                .worksCoef(bd("0.8"))
                                .build(),
                        EstimateRegion.builder()
                                .city("Астана")
                                .materialsCoef(bd("1"))
                                .worksCoef(bd("1.05"))
                                .build(),
                        EstimateRegion.builder()
                                .city("Алматы")
                                .materialsCoef(bd("1"))
                                .worksCoef(bd("1"))
                                .build()));

        assertEquals(
                List.of("Алматы", "Астана", "*"),
                service.listRegions().stream().map(RegionDto::city).toList());
    }
}
