package kz.stroycheck.design.estimate.service;

import static kz.stroycheck.design.estimate.service.EstimateFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignQtyBasis;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyleMaterial;
import kz.stroycheck.design.estimate.config.EstimateProperties;
import kz.stroycheck.design.estimate.dto.EstimateDto;
import kz.stroycheck.design.estimate.dto.EstimateParamsRequest;
import kz.stroycheck.design.estimate.dto.EstimateUpdateRequest;
import kz.stroycheck.design.estimate.entity.DesignEstimate;
import kz.stroycheck.design.estimate.entity.EstimateRegion;
import kz.stroycheck.design.estimate.entity.EstimateTier;
import kz.stroycheck.design.estimate.entity.PriceSource;
import kz.stroycheck.design.estimate.entity.RoomCondition;
import kz.stroycheck.design.estimate.repository.DesignEstimateRepository;
import kz.stroycheck.design.estimate.repository.EstimateItemRepository;
import kz.stroycheck.design.estimate.repository.EstimateParserPriceRepository;
import kz.stroycheck.design.estimate.repository.EstimateRecipeRepository;
import kz.stroycheck.design.estimate.repository.EstimateRegionRepository;
import kz.stroycheck.design.repository.DesignGenerationMaterialRepository;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.design.repository.DesignStyleMaterialRepository;
import kz.stroycheck.design.service.DesignStyleService;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DesignEstimateServiceTest {

    @Mock
    private DesignGenerationRepository generationRepository;

    @Mock
    private DesignGenerationMaterialRepository generationMaterialRepository;

    @Mock
    private DesignStyleMaterialRepository styleMaterialRepository;

    @Mock
    private DesignStyleService styleService;

    @Mock
    private DesignEstimateRepository estimateRepository;

    @Mock
    private EstimateItemRepository itemRepository;

    @Mock
    private EstimateRecipeRepository recipeRepository;

    @Mock
    private EstimateRegionRepository regionRepository;

    @Mock
    private EstimateParserPriceRepository parserPriceRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuthRateLimiter rateLimiter;

    private DesignEstimateService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID generationId = UUID.randomUUID();
    private DesignGeneration generation;

    @BeforeEach
    void setUp() {
        Clock clock = DesignTestSupport.clockAt("2026-11-28T10:00:00Z");
        service = new DesignEstimateService(
                generationRepository,
                generationMaterialRepository,
                styleMaterialRepository,
                styleService,
                estimateRepository,
                itemRepository,
                recipeRepository,
                regionRepository,
                parserPriceRepository,
                userRepository,
                rateLimiter,
                new EstimateProperties(),
                clock);
        generation = generation(DesignRoomType.LIVING, DesignGenerationStatus.DONE);
        when(generationRepository.findByIdAndUserId(generationId, userId)).thenReturn(Optional.of(generation));
        when(generationMaterialRepository.findByGenerationId(generationId))
                .thenReturn(List.of(DesignGenerationMaterial.builder()
                        .generationId(generationId)
                        .category(DesignMaterialCategory.FLOOR)
                        .materialCode("FLOOR_LAMINATE_GREY")
                        .source(DesignMaterialSource.STYLE)
                        .build()));
        when(styleService.materialsByCode())
                .thenReturn(java.util.Map.of(
                        "FLOOR_LAMINATE_GREY",
                        DesignMaterial.builder()
                                .code("FLOOR_LAMINATE_GREY")
                                .category(DesignMaterialCategory.FLOOR)
                                .nameRu("Ламинат")
                                .promptEn("x")
                                .unit("M2")
                                .qtyBasis(DesignQtyBasis.FLOOR_AREA)
                                .qtyRate(BigDecimal.ONE)
                                .build()));
        when(regionRepository.findAll()).thenReturn(regions());
        when(recipeRepository.findAll()).thenReturn(recipes());
        when(itemRepository.findAll()).thenReturn(List.copyOf(items().values()));
        when(parserPriceRepository.findAll())
                .thenReturn(List.copyOf(parserPrices(COLLECTED).values()));
        when(estimateRepository.saveAndFlush(any(DesignEstimate.class))).thenAnswer(i -> {
            DesignEstimate e = i.getArgument(0);
            if (e.getVersion() == null) {
                e.setVersion(0L);
            }
            if (e.getId() == null) {
                e.setId(UUID.randomUUID());
            }
            return e;
        });
    }

    private DesignGeneration generation(DesignRoomType roomType, DesignGenerationStatus status) {
        return DesignGeneration.builder()
                .id(generationId)
                .userId(userId)
                .status(status)
                .roomType(roomType)
                .styleCode("SCANDI")
                .roomLengthM(bd("5.2"))
                .roomWidthM(bd("3.8"))
                .roomHeightM(bd("2.7"))
                .notInCatalog(List.of("мраморная столешница"))
                .build();
    }

    private static List<EstimateRegion> regions() {
        return List.of(
                EstimateRegion.builder()
                        .city("Алматы")
                        .materialsCoef(bd("1.00"))
                        .worksCoef(bd("1.00"))
                        .build(),
                EstimateRegion.builder()
                        .city("Астана")
                        .materialsCoef(bd("1.00"))
                        .worksCoef(bd("1.05"))
                        .build(),
                EstimateRegion.builder()
                        .city("*")
                        .materialsCoef(bd("1.05"))
                        .worksCoef(bd("0.80"))
                        .build());
    }

    private static EstimateUpdateRequest params(EstimateParamsRequest params) {
        return new EstimateUpdateRequest(params, null);
    }

    private static EstimateParamsRequest p(
            String tier,
            String city,
            String condition,
            Integer doors,
            Integer windows,
            BigDecimal apron,
            List<String> excluded,
            Boolean works,
            Boolean reserve) {
        return new EstimateParamsRequest(tier, city, condition, doors, windows, apron, excluded, works, reserve);
    }

    private static EstimateParamsRequest onlyCity(String city) {
        return p(null, city, null, null, null, null, null, null, null);
    }

    private void assertCode(ErrorCode code, Runnable action) {
        BusinessException e = assertThrows(BusinessException.class, action::run);
        assertEquals(code, e.getErrorCode());
    }

    // ── access ───────────────────────────────────────────────────────────────────────────

    @Test
    void get_someoneElsesOrMissingGeneration_isDesign404() {
        UUID other = UUID.randomUUID();
        when(generationRepository.findByIdAndUserId(other, userId)).thenReturn(Optional.empty());

        BusinessException e = assertThrows(ResourceNotFoundException.class, () -> service.get(userId, other));
        assertEquals(ErrorCode.DESIGN_NOT_FOUND, e.getErrorCode());
        assertThrows(ResourceNotFoundException.class, () -> service.put(userId, other, null));
    }

    @Test
    void get_withoutEstimate_isEstimate404() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());

        BusinessException e = assertThrows(ResourceNotFoundException.class, () -> service.get(userId, generationId));
        assertEquals(ErrorCode.ESTIMATE_NOT_FOUND, e.getErrorCode());
    }

    @Test
    void put_generationNotDone_isEstimate001() {
        for (DesignGenerationStatus status : List.of(
                DesignGenerationStatus.QUEUED, DesignGenerationStatus.PROCESSING, DesignGenerationStatus.FAILED)) {
            generation.setStatus(status);
            assertCode(ErrorCode.ESTIMATE_GENERATION_NOT_DONE, () -> service.put(userId, generationId, null));
        }
        verify(estimateRepository, never()).saveAndFlush(any());
    }

    @Test
    void put_countsTheRateLimitOfTheUser() {
        service.put(userId, generationId, null);

        verify(rateLimiter)
                .checkAndIncrement(eq("rate_limit:estimate:" + userId), eq(60), eq(Duration.ofHours(1)), anyString());
    }

    // ── defaults ─────────────────────────────────────────────────────────────────────────

    @Test
    void put_emptyBody_createsTheEstimateWithDefaults() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        User user = User.builder().city("Астана").build();
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        EstimateDto dto = service.put(userId, generationId, null);

        assertEquals(EstimateTier.STANDARD, dto.params().tier());
        assertEquals(RoomCondition.NEW_BUILDING, dto.params().roomCondition());
        assertEquals("Астана", dto.params().city());
        assertEquals(1, dto.params().doors());
        assertEquals(1, dto.params().windows());
        assertNull(dto.params().apronLengthM());
        assertTrue(dto.params().excludedCategories().isEmpty());
        assertTrue(dto.params().includeWorks());
        assertTrue(dto.params().includeReserve());
        assertEquals(0L, dto.version());
        assertEquals(List.of("мраморная столешница"), dto.notInCatalog());
        assertEquals(bd("19.76"), dto.room().floorAreaM2());
        assertEquals(bd("44.75"), dto.room().wallAreaM2());
        assertEquals(bd("17.20"), dto.room().baseboardLengthM());
        assertEquals(1, dto.categories().size());
        EstimateDto.CategoryDto floor = dto.categories().get(0);
        assertEquals("Пол", floor.categoryName());
        assertEquals("FLOOR_LAMINATE_GREY", floor.lines().get(2).designMaterialCode());
        assertEquals(PriceSource.PARSER, floor.lines().get(2).priceSource());
        assertNotNull(floor.lines().get(2).priceInfo());
        assertNull(floor.lines().get(0).priceInfo(), "the screed has a manual price");
        assertEquals(COLLECTED, dto.pricesCollectedAt());
        assertEquals(OffsetDateTime.parse("2026-11-28T10:00:00Z"), dto.calculatedAt());
        assertFalse(dto.pricesOutdated());
        assertFalse(dto.incomplete());

        ArgumentCaptor<DesignEstimate> saved = ArgumentCaptor.forClass(DesignEstimate.class);
        verify(estimateRepository).saveAndFlush(saved.capture());
        assertEquals(userId, saved.getValue().getUserId());
        assertEquals(generationId, saved.getValue().getGenerationId());
        assertEquals(5, saved.getValue().getLines().size());
        assertSame(saved.getValue(), saved.getValue().getLines().get(0).getEstimate());
        assertEquals(bd("10"), saved.getValue().getReservePct());
        assertEquals(dto.totals().grand(), saved.getValue().getGrandTotal());
    }

    @Test
    void put_userCityOutsideTheTable_orMissing_fallsBackToTheDefaultCity() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        when(userRepository.findById(userId))
                .thenReturn(Optional.of(User.builder().city("Нарния").build()));
        assertEquals("Алматы", service.put(userId, generationId, null).params().city());

        when(userRepository.findById(userId))
                .thenReturn(Optional.of(User.builder().build()));
        assertEquals("Алматы", service.put(userId, generationId, null).params().city());
    }

    @Test
    void put_bathroomAndHallway_haveNoWindowsByDefault() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        for (DesignRoomType type : List.of(DesignRoomType.BATHROOM, DesignRoomType.HALLWAY)) {
            generation.setRoomType(type);
            assertEquals(0, service.put(userId, generationId, null).params().windows(), type.name());
        }
        generation.setRoomType(DesignRoomType.BEDROOM);
        assertEquals(1, service.put(userId, generationId, null).params().windows());
    }

    @Test
    void put_kitchen_apronDefaultsToTheLongerSide_otherRoomsHaveNone() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        generation.setRoomType(DesignRoomType.KITCHEN);

        EstimateDto kitchen = service.put(userId, generationId, null);
        assertEquals(bd("5.20"), kitchen.params().apronLengthM());

        EstimateDto custom = service.put(
                userId, generationId, params(p(null, null, null, null, null, bd("3.456"), null, null, null)));
        assertEquals(bd("3.46"), custom.params().apronLengthM());

        generation.setRoomType(DesignRoomType.LIVING);
        EstimateDto living =
                service.put(userId, generationId, params(p(null, null, null, null, null, bd("3"), null, null, null)));
        assertNull(living.params().apronLengthM());
    }

    // ── validation ───────────────────────────────────────────────────────────────────────

    @Test
    void put_invalidParameters_areEstimate002() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        generation.setRoomType(DesignRoomType.KITCHEN);

        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS, () -> service.put(userId, generationId, params(onlyCity("Нарния"))));
        assertCode(ErrorCode.ESTIMATE_INVALID_PARAMS, () -> service.put(userId, generationId, params(onlyCity("*"))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(
                        userId, generationId, params(p("LUX", null, null, null, null, null, null, null, null))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(
                        userId, generationId, params(p(null, null, "RUINS", null, null, null, null, null, null))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(userId, generationId, params(p(null, null, null, 5, null, null, null, null, null))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(userId, generationId, params(p(null, null, null, null, -1, null, null, null, null))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(
                        userId, generationId, params(p(null, null, null, null, null, bd("18.01"), null, null, null))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(
                        userId, generationId, params(p(null, null, null, null, null, bd("-1"), null, null, null))));
        assertCode(
                ErrorCode.ESTIMATE_INVALID_PARAMS,
                () -> service.put(
                        userId,
                        generationId,
                        params(p(null, null, null, null, null, null, List.of("ROOF"), null, null))));
        verify(estimateRepository, never()).saveAndFlush(any());
    }

    @Test
    void put_acceptsTheBordersOfTheRanges() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        generation.setRoomType(DesignRoomType.KITCHEN);

        EstimateDto dto = service.put(
                userId,
                generationId,
                params(p(
                        "PREMIUM",
                        "Астана",
                        "SECONDARY",
                        0,
                        4,
                        bd("18"),
                        List.of("LIGHTING", "FLOOR", "FLOOR"),
                        false,
                        false)));

        assertEquals(EstimateTier.PREMIUM, dto.params().tier());
        assertEquals("Астана", dto.params().city());
        assertEquals(RoomCondition.SECONDARY, dto.params().roomCondition());
        assertEquals(0, dto.params().doors());
        assertEquals(4, dto.params().windows());
        assertEquals(bd("18.00"), dto.params().apronLengthM());
        assertEquals(
                List.of(DesignMaterialCategory.FLOOR, DesignMaterialCategory.LIGHTING),
                dto.params().excludedCategories());
        assertFalse(dto.params().includeWorks());
        assertFalse(dto.params().includeReserve());
        assertTrue(dto.categories().isEmpty(), "the only category with a material is excluded");
        assertEquals(0L, dto.totals().grand());
    }

    // ── recalculation ────────────────────────────────────────────────────────────────────

    private DesignEstimate saved(long version) {
        DesignEstimate e = DesignEstimate.builder()
                .id(UUID.randomUUID())
                .generationId(generationId)
                .userId(userId)
                .tier(EstimateTier.ECONOMY)
                .city("Астана")
                .roomCondition(RoomCondition.READY)
                .doors((short) 2)
                .windows((short) 0)
                .includeWorks(false)
                .includeReserve(false)
                .reservePct(bd("10"))
                .materialsCoef(BigDecimal.ONE)
                .worksCoef(BigDecimal.ONE)
                .excludedCategories(new java.util.ArrayList<>(List.of(DesignMaterialCategory.WALLS)))
                .calculatedAt(OffsetDateTime.parse("2026-11-20T10:00:00Z"))
                .version(version)
                .build();
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.of(e));
        return e;
    }

    @Test
    void put_missingFieldsKeepTheSavedValues_andTheLinesAreReplaced() {
        DesignEstimate existing = saved(3L);
        existing.getLines()
                .add(kz.stroycheck.design.estimate.entity.DesignEstimateLine.builder()
                        .estimate(existing)
                        .category(DesignMaterialCategory.FLOOR)
                        .kind(kz.stroycheck.design.estimate.entity.EstimateItemKind.WORK)
                        .itemCode("OLD")
                        .nameRu("old")
                        .unit("M2")
                        .quantity(BigDecimal.ONE)
                        .priceSource(PriceSource.NONE)
                        .sortOrder(0)
                        .build());

        EstimateDto dto = service.put(userId, generationId, new EstimateUpdateRequest(onlyCity("Алматы"), 3L));

        assertEquals(EstimateTier.ECONOMY, dto.params().tier());
        assertEquals("Алматы", dto.params().city());
        assertEquals(2, dto.params().doors());
        assertEquals(0, dto.params().windows());
        assertFalse(dto.params().includeWorks());
        assertEquals(List.of(DesignMaterialCategory.WALLS), dto.params().excludedCategories());
        assertEquals(
                List.of("MAT_LAMINATE", "MAT_UNDERLAY"),
                existing.getLines().stream()
                        .map(kz.stroycheck.design.estimate.entity.DesignEstimateLine::getItemCode)
                        .collect(Collectors.toList()),
                "the old line is gone, the works are off");
        assertEquals(4390L, existing.getLines().get(0).getUnitPrice(), "ECONOMY: the cheapest shop");
        assertEquals(OffsetDateTime.parse("2026-11-28T10:00:00Z"), existing.getCalculatedAt());
    }

    @Test
    void put_staleVersion_isEstimate003() {
        saved(3L);

        assertCode(
                ErrorCode.ESTIMATE_VERSION_CONFLICT,
                () -> service.put(userId, generationId, new EstimateUpdateRequest(null, 2L)));
        verify(estimateRepository, never()).saveAndFlush(any());
    }

    @Test
    void put_unknownCityOfAnOldEstimate_usesTheOtherCitiesRow() {
        DesignEstimate existing = saved(0L);
        existing.setCity("Закрытый город");
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.of(existing));

        service.put(userId, generationId, null);

        assertEquals(bd("1.05"), existing.getMaterialsCoef());
        assertEquals(bd("0.80"), existing.getWorksCoef());
    }

    @Test
    void put_cityCoefficientsAreStoredInTheSnapshot() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());

        service.put(userId, generationId, params(onlyCity("Астана")));

        ArgumentCaptor<DesignEstimate> saved = ArgumentCaptor.forClass(DesignEstimate.class);
        verify(estimateRepository).saveAndFlush(saved.capture());
        assertEquals(bd("1.00"), saved.getValue().getMaterialsCoef());
        assertEquals(bd("1.05"), saved.getValue().getWorksCoef());
    }

    // ── kitchen apron from the style ─────────────────────────────────────────────────────

    @Test
    void put_kitchenWithOwnKitchenWallsRow_splitsTheWalls() {
        when(estimateRepository.findByGenerationId(generationId)).thenReturn(Optional.empty());
        generation.setRoomType(DesignRoomType.KITCHEN);
        generation.setStyleCode("MODERN");
        when(generationMaterialRepository.findByGenerationId(generationId))
                .thenReturn(List.of(DesignGenerationMaterial.builder()
                        .generationId(generationId)
                        .category(DesignMaterialCategory.WALLS)
                        .materialCode("WALLS_TILE_PORCELAIN_GREY")
                        .source(DesignMaterialSource.STYLE)
                        .build()));
        DesignMaterial tile = DesignMaterial.builder()
                .code("WALLS_TILE_PORCELAIN_GREY")
                .category(DesignMaterialCategory.WALLS)
                .nameRu("Плитка")
                .promptEn("x")
                .unit("M2")
                .qtyBasis(DesignQtyBasis.WALL_AREA)
                .qtyRate(BigDecimal.ONE)
                .build();
        DesignMaterial paint = DesignMaterial.builder()
                .code("WALLS_PAINT_WHITE")
                .category(DesignMaterialCategory.WALLS)
                .nameRu("Краска")
                .promptEn("x")
                .unit("M2")
                .qtyBasis(DesignQtyBasis.WALL_AREA)
                .qtyRate(BigDecimal.ONE)
                .build();
        when(styleService.materialsByCode()).thenReturn(java.util.Map.of(tile.getCode(), tile, paint.getCode(), paint));
        when(styleMaterialRepository.findByStyleCode("MODERN"))
                .thenReturn(List.of(
                        DesignStyleMaterial.builder()
                                .category(DesignMaterialCategory.WALLS)
                                .roomType(DesignRoomType.KITCHEN)
                                .materialCode(tile.getCode())
                                .build(),
                        DesignStyleMaterial.builder()
                                .category(DesignMaterialCategory.WALLS)
                                .materialCode(paint.getCode())
                                .build()));
        when(styleService.resolveMaterials("MODERN", null))
                .thenReturn(java.util.Map.of(DesignMaterialCategory.WALLS, paint));

        EstimateDto dto =
                service.put(userId, generationId, params(p(null, null, "READY", null, null, null, null, null, null)));

        List<String> designCodes = dto.categories().get(0).lines().stream()
                .map(EstimateDto.LineDto::designMaterialCode)
                .distinct()
                .toList();
        assertEquals(List.of("WALLS_TILE_PORCELAIN_GREY", "WALLS_PAINT_WHITE"), designCodes);
    }

    // ── pricesOutdated ───────────────────────────────────────────────────────────────────

    @Test
    void get_pricesOutdated_afterAnImportOrAManualPriceChange() {
        DesignEstimate existing = saved(1L);
        OffsetDateTime calculated = existing.getCalculatedAt();
        when(parserPriceRepository.findLatestUpdate()).thenReturn(calculated.minusDays(1));
        when(itemRepository.findLatestUpdate()).thenReturn(calculated.minusDays(2));
        assertFalse(service.get(userId, generationId).pricesOutdated());

        when(parserPriceRepository.findLatestUpdate()).thenReturn(calculated.plusMinutes(1));
        assertTrue(service.get(userId, generationId).pricesOutdated(), "a new import");

        when(parserPriceRepository.findLatestUpdate()).thenReturn(null);
        when(itemRepository.findLatestUpdate()).thenReturn(calculated.plusSeconds(1));
        assertTrue(service.get(userId, generationId).pricesOutdated(), "a manual price was changed");

        when(itemRepository.findLatestUpdate()).thenReturn(null);
        assertFalse(service.get(userId, generationId).pricesOutdated());
    }

    @Test
    void get_returnsTheSnapshot_notARecalculation() {
        DesignEstimate existing = saved(1L);
        existing.setMaterialsTotal(100);
        existing.setWorksTotal(50);
        existing.setReserveTotal(15);
        existing.setGrandTotal(524_300);

        EstimateDto dto = service.get(userId, generationId);

        assertEquals(524_300L, dto.totals().grand());
        assertEquals(450_000L, dto.totals().rangeFrom());
        assertEquals(600_000L, dto.totals().rangeTo());
        verify(recipeRepository, never()).findAll();
    }

    @Test
    void options_listsTheCitiesWithoutTheOtherRow_andThePriceDate() {
        when(userRepository.findById(userId))
                .thenReturn(Optional.of(User.builder().city("Астана").build()));

        var options = service.options(userId);

        assertEquals(List.of("Алматы", "Астана"), options.cities());
        assertEquals("Астана", options.defaultCity());
        assertEquals(3, options.tiers().size());
        assertEquals(3, options.roomConditions().size());
        assertEquals(COLLECTED, options.pricesCollectedAt());
        assertEquals(bd("10"), options.reservePct());
        assertEquals(bd("15"), options.accuracyPct());
    }
}
