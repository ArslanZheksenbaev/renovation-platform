package kz.stroycheck.design.estimate.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyleMaterial;
import kz.stroycheck.design.estimate.config.EstimateProperties;
import kz.stroycheck.design.estimate.dto.EstimateDto;
import kz.stroycheck.design.estimate.dto.EstimateOptionsDto;
import kz.stroycheck.design.estimate.dto.EstimateParams;
import kz.stroycheck.design.estimate.dto.EstimateParamsRequest;
import kz.stroycheck.design.estimate.dto.EstimateUpdateRequest;
import kz.stroycheck.design.estimate.entity.DesignEstimate;
import kz.stroycheck.design.estimate.entity.DesignEstimateLine;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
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
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The estimate of a generation (TZ-10): access, defaults, loading the data, the calculation by
 * {@link EstimateCalculator}, the snapshot and the {@code pricesOutdated} flag. No external calls.
 */
@Service
@RequiredArgsConstructor
public class DesignEstimateService {

    private static final int MAX_OPENINGS = 4;

    private final DesignGenerationRepository generationRepository;
    private final DesignGenerationMaterialRepository generationMaterialRepository;
    private final DesignStyleMaterialRepository styleMaterialRepository;
    private final DesignStyleService styleService;
    private final DesignEstimateRepository estimateRepository;
    private final EstimateItemRepository itemRepository;
    private final EstimateRecipeRepository recipeRepository;
    private final EstimateRegionRepository regionRepository;
    private final EstimateParserPriceRepository parserPriceRepository;
    private final UserRepository userRepository;
    private final AuthRateLimiter rateLimiter;
    private final EstimateProperties properties;
    private final Clock clock;

    /** Values of the estimate form; the default city is the city of the user if it is in the table. */
    @Transactional(readOnly = true)
    public EstimateOptionsDto options(UUID userId) {
        List<EstimateParserPrice> prices = parserPriceRepository.findAll();
        return new EstimateOptionsDto(
                regionRepository.findAll().stream()
                        .map(EstimateRegion::getCity)
                        .filter(city -> !EstimateRegion.OTHER.equals(city))
                        .sorted()
                        .toList(),
                defaultCity(userId),
                List.of(
                        new EstimateOptionsDto.OptionDto("ECONOMY", "Эконом", "самый дешёвый магазин"),
                        new EstimateOptionsDto.OptionDto("STANDARD", "Стандарт", "медиана по магазинам"),
                        new EstimateOptionsDto.OptionDto("PREMIUM", "Премиум", "самый дорогой магазин")),
                List.of(
                        new EstimateOptionsDto.OptionDto("READY", "Ремонт готов, только отделка", null),
                        new EstimateOptionsDto.OptionDto("NEW_BUILDING", "Новостройка, черновая отделка", null),
                        new EstimateOptionsDto.OptionDto(
                                "SECONDARY", "Вторичное жильё: демонтаж и выравнивание", null)),
                prices.stream()
                        .map(EstimateParserPrice::getCollectedAt)
                        .min(Comparator.naturalOrder())
                        .orElse(null),
                prices.stream()
                        .flatMap(p -> p.getPerSiteMedian().keySet().stream())
                        .distinct()
                        .sorted()
                        .toList(),
                properties.getReservePct(),
                properties.getAccuracyPct());
    }

    @Transactional(readOnly = true)
    public EstimateDto get(UUID userId, UUID generationId) {
        DesignGeneration generation = requireGeneration(userId, generationId);
        DesignEstimate estimate = estimateRepository
                .findByGenerationId(generationId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ESTIMATE_NOT_FOUND));
        return toDto(estimate, generation);
    }

    /** Creates or recalculates the estimate: the lines are replaced as a whole in one transaction. */
    @Transactional
    public EstimateDto put(UUID userId, UUID generationId, EstimateUpdateRequest request) {
        EstimateProperties.RateLimit limit = properties.getRateLimit();
        rateLimiter.checkAndIncrement(
                "rate_limit:estimate:" + userId,
                limit.getMax(),
                limit.getWindow(),
                "Слишком много пересчётов сметы. Попробуйте позже");

        DesignGeneration generation = requireGeneration(userId, generationId);
        if (generation.getStatus() != DesignGenerationStatus.DONE) {
            throw new BusinessException(ErrorCode.ESTIMATE_GENERATION_NOT_DONE);
        }
        DesignEstimate existing =
                estimateRepository.findByGenerationId(generationId).orElse(null);
        if (request != null && request.version() != null && existing != null) {
            if (!Objects.equals(request.version(), existing.getVersion())) {
                throw new BusinessException(ErrorCode.ESTIMATE_VERSION_CONFLICT);
            }
        }

        Map<String, EstimateRegion> regions =
                regionRepository.findAll().stream().collect(Collectors.toMap(EstimateRegion::getCity, r -> r));
        EstimateParamsRequest in = request == null || request.params() == null ? null : request.params();
        ResolvedParams resolved = resolveParams(userId, generation, existing, in, regions);

        // the database keeps microseconds: the answer of PUT must equal the later GET
        OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        EstimateRegion region = regions.getOrDefault(resolved.params().city(), regions.get(EstimateRegion.OTHER));
        BigDecimal materialsCoef = region == null ? BigDecimal.ONE : region.getMaterialsCoef();
        BigDecimal worksCoef = region == null ? BigDecimal.ONE : region.getWorksCoef();
        Map<String, EstimateParserPrice> parserPrices = parserPriceRepository.findAll().stream()
                .collect(Collectors.toMap(EstimateParserPrice::getParserCategory, Function.identity()));

        EstimateCalculator.Result result = EstimateCalculator.calculate(new EstimateCalculator.Input(
                generation.getRoomType(),
                resolved.geometry(),
                resolved.params(),
                materialSpecs(generation),
                kitchenWallsRest(generation),
                properties.getApronHeightM(),
                recipeRepository.findAll(),
                itemRepository.findAll().stream().collect(Collectors.toMap(EstimateItem::getCode, i -> i)),
                parserPrices,
                materialsCoef,
                worksCoef,
                properties.getReservePct(),
                properties.getAccuracyPct(),
                now,
                properties.getParser().getMaxAge()));

        DesignEstimate estimate = existing != null
                ? existing
                : DesignEstimate.builder()
                        .generationId(generationId)
                        .userId(userId)
                        .build();
        EstimateParams p = resolved.params();
        estimate.setTier(p.tier());
        estimate.setCity(p.city());
        estimate.setRoomCondition(p.roomCondition());
        estimate.setDoors((short) p.doors());
        estimate.setWindows((short) p.windows());
        estimate.setApronLengthM(p.apronLengthM());
        estimate.setExcludedCategories(new ArrayList<>(p.excludedCategories()));
        estimate.setIncludeWorks(p.includeWorks());
        estimate.setIncludeReserve(p.includeReserve());
        estimate.setReservePct(properties.getReservePct());
        estimate.setMaterialsCoef(materialsCoef);
        estimate.setWorksCoef(worksCoef);
        estimate.setMaterialsTotal(result.totals().materials());
        estimate.setWorksTotal(result.totals().works());
        estimate.setReserveTotal(result.totals().reserve());
        estimate.setGrandTotal(result.totals().grand());
        estimate.setIncomplete(result.incomplete());
        estimate.setPricesCollectedAt(result.pricesCollectedAt());
        estimate.setCalculatedAt(now);
        estimate.getLines().clear();
        for (EstimateCalculator.Line line : result.lines()) {
            estimate.getLines().add(toEntity(line, estimate));
        }
        DesignEstimate saved;
        try {
            saved = estimateRepository.saveAndFlush(estimate);
        } catch (org.springframework.orm.ObjectOptimisticLockingFailureException
                | org.springframework.dao.DataIntegrityViolationException e) {
            // a parallel PUT won the race (same version, or two first PUTs on the unique generation_id)
            throw new BusinessException(ErrorCode.ESTIMATE_VERSION_CONFLICT);
        }
        return toDto(saved, generation);
    }

    // ── access ───────────────────────────────────────────────────────────────────────────

    private DesignGeneration requireGeneration(UUID userId, UUID generationId) {
        return generationRepository
                .findByIdAndUserId(generationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND));
    }

    // ── parameters ───────────────────────────────────────────────────────────────────────

    private record ResolvedParams(EstimateParams params, RoomGeometry geometry) {}

    /** The request value, else the saved estimate's one, else the default (TZ-10, p. 4.8). */
    private ResolvedParams resolveParams(
            UUID userId,
            DesignGeneration generation,
            DesignEstimate existing,
            EstimateParamsRequest in,
            Map<String, EstimateRegion> regions) {
        DesignRoomType roomType = generation.getRoomType();
        EstimateTier tier = in != null && in.tier() != null
                ? parseEnum(EstimateTier.class, in.tier(), "tier")
                : existing != null ? existing.getTier() : EstimateTier.STANDARD;
        RoomCondition condition = in != null && in.roomCondition() != null
                ? parseEnum(RoomCondition.class, in.roomCondition(), "roomCondition")
                : existing != null ? existing.getRoomCondition() : RoomCondition.NEW_BUILDING;

        String city;
        if (in != null && in.city() != null) {
            city = in.city().trim();
            if (EstimateRegion.OTHER.equals(city) || !regions.containsKey(city)) {
                throw invalid("Unknown city: " + city);
            }
        } else if (existing != null) {
            city = existing.getCity();
        } else {
            city = defaultCity(userId, regions);
        }

        int defaultWindows = roomType == DesignRoomType.BATHROOM || roomType == DesignRoomType.HALLWAY ? 0 : 1;
        int doors = openings(in == null ? null : in.doors(), existing == null ? 1 : existing.getDoors(), "doors");
        int windows = openings(
                in == null ? null : in.windows(), existing == null ? defaultWindows : existing.getWindows(), "windows");

        RoomGeometry geometry = RoomGeometry.of(
                generation.getRoomLengthM(),
                generation.getRoomWidthM(),
                generation.getRoomHeightM(),
                doors,
                windows,
                new RoomGeometry.Opening(
                        properties.getDoor().getWidthM(), properties.getDoor().getHeightM()),
                new RoomGeometry.Opening(
                        properties.getWindow().getWidthM(),
                        properties.getWindow().getHeightM()));

        BigDecimal apron = null;
        if (roomType == DesignRoomType.KITCHEN) {
            if (in != null && in.apronLengthM() != null) {
                apron = in.apronLengthM().setScale(2, RoundingMode.HALF_UP);
                if (apron.signum() < 0 || apron.compareTo(geometry.perimeter()) > 0) {
                    throw invalid("apronLengthM must be between 0 and the perimeter of the room");
                }
            } else if (existing != null && existing.getApronLengthM() != null) {
                apron = existing.getApronLengthM();
            } else {
                apron = geometry.lengthM().max(geometry.widthM());
            }
        }

        List<DesignMaterialCategory> excluded = in != null && in.excludedCategories() != null
                ? in.excludedCategories().stream()
                        .map(c -> parseEnum(DesignMaterialCategory.class, c, "excludedCategories"))
                        .distinct()
                        .sorted()
                        .toList()
                : existing != null ? List.copyOf(existing.getExcludedCategories()) : List.of();

        boolean includeWorks = in != null && in.includeWorks() != null
                ? in.includeWorks()
                : existing == null || existing.isIncludeWorks();
        boolean includeReserve = in != null && in.includeReserve() != null
                ? in.includeReserve()
                : existing == null || existing.isIncludeReserve();
        return new ResolvedParams(
                new EstimateParams(
                        tier, city, condition, doors, windows, apron, excluded, includeWorks, includeReserve),
                geometry);
    }

    private static int openings(Integer requested, int fallback, String name) {
        int value = requested != null ? requested : fallback;
        if (value < 0 || value > MAX_OPENINGS) {
            throw invalid(name + " must be between 0 and " + MAX_OPENINGS);
        }
        return value;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException e) {
            throw invalid("Unknown value of " + field + ": " + value);
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.ESTIMATE_INVALID_PARAMS, message);
    }

    private String defaultCity(UUID userId) {
        return defaultCity(
                userId, regionRepository.findAll().stream().collect(Collectors.toMap(EstimateRegion::getCity, r -> r)));
    }

    private String defaultCity(UUID userId, Map<String, EstimateRegion> regions) {
        String city = userRepository
                .findById(userId)
                .map(u -> u.getCity() == null ? null : u.getCity().trim())
                .orElse(null);
        return city != null && !EstimateRegion.OTHER.equals(city) && regions.containsKey(city)
                ? city
                : properties.getDefaultCity();
    }

    // ── data of the generation ───────────────────────────────────────────────────────────

    private List<EstimateCalculator.MaterialSpec> materialSpecs(DesignGeneration generation) {
        Map<String, DesignMaterial> catalog = styleService.materialsByCode();
        List<EstimateCalculator.MaterialSpec> specs = new ArrayList<>();
        for (DesignGenerationMaterial row : generationMaterialRepository.findByGenerationId(generation.getId())) {
            DesignMaterial material = catalog.get(row.getMaterialCode());
            if (material != null) {
                specs.add(spec(material, row.getSource() == DesignMaterialSource.PROMPT));
            }
        }
        return specs;
    }

    /**
     * The style walls material for any room type, only when the style has its own kitchen walls row: that row is
     * the apron, the rest of the walls is this one (TZ-10, p. 4.2).
     */
    private EstimateCalculator.MaterialSpec kitchenWallsRest(DesignGeneration generation) {
        if (generation.getRoomType() != DesignRoomType.KITCHEN) {
            return null;
        }
        boolean ownKitchenWalls = styleMaterialRepository.findByStyleCode(generation.getStyleCode()).stream()
                .anyMatch((DesignStyleMaterial row) -> row.getRoomType() == DesignRoomType.KITCHEN
                        && row.getCategory() == DesignMaterialCategory.WALLS);
        if (!ownKitchenWalls) {
            return null;
        }
        DesignMaterial rest =
                styleService.resolveMaterials(generation.getStyleCode(), null).get(DesignMaterialCategory.WALLS);
        return rest == null ? null : spec(rest, false);
    }

    private static EstimateCalculator.MaterialSpec spec(DesignMaterial material, boolean fromPrompt) {
        return new EstimateCalculator.MaterialSpec(
                material.getCategory(),
                material.getCode(),
                material.getUnit(),
                material.getQtyBasis(),
                material.getQtyRate(),
                fromPrompt);
    }

    // ── mapping ──────────────────────────────────────────────────────────────────────────

    private static DesignEstimateLine toEntity(EstimateCalculator.Line l, DesignEstimate estimate) {
        return DesignEstimateLine.builder()
                .estimate(estimate)
                .category(l.category())
                .kind(l.kind())
                .prep(l.prep())
                .fromPrompt(l.fromPrompt())
                .designMaterialCode(l.designMaterialCode())
                .itemCode(l.itemCode())
                .nameRu(l.name())
                .unit(l.unit())
                .quantity(l.quantity())
                .unitPrice(l.unitPrice())
                .total(l.total())
                .priceSource(l.priceSource())
                .priceShops(l.shops())
                .priceProducts(l.products())
                .priceMin(l.priceMin())
                .priceMax(l.priceMax())
                .sortOrder(l.sortOrder())
                .build();
    }

    private static EstimateCalculator.Line toLine(DesignEstimateLine e) {
        return new EstimateCalculator.Line(
                e.getCategory(),
                e.getKind(),
                e.isPrep(),
                e.isFromPrompt(),
                e.getDesignMaterialCode(),
                e.getItemCode(),
                e.getNameRu(),
                e.getUnit(),
                e.getQuantity(),
                e.getUnitPrice(),
                e.getTotal(),
                e.getPriceSource(),
                e.getPriceShops(),
                e.getPriceProducts(),
                e.getPriceMin(),
                e.getPriceMax(),
                e.getSortOrder());
    }

    /** The response is always built from the saved snapshot, so GET after PUT returns the same. */
    private EstimateDto toDto(DesignEstimate e, DesignGeneration generation) {
        RoomGeometry g = RoomGeometry.of(
                generation.getRoomLengthM(),
                generation.getRoomWidthM(),
                generation.getRoomHeightM(),
                e.getDoors(),
                e.getWindows(),
                new RoomGeometry.Opening(
                        properties.getDoor().getWidthM(), properties.getDoor().getHeightM()),
                new RoomGeometry.Opening(
                        properties.getWindow().getWidthM(),
                        properties.getWindow().getHeightM()));
        List<EstimateCalculator.Line> lines =
                e.getLines().stream().map(DesignEstimateService::toLine).toList();
        List<EstimateDto.CategoryDto> categories =
                EstimateCalculator.summarize(lines, g, shownCategories(e, generation)).stream()
                        .map(c -> new EstimateDto.CategoryDto(
                                c.category(),
                                c.category().getNameRu(),
                                c.measure(),
                                c.measureUnit(),
                                c.materialsTotal(),
                                c.worksTotal(),
                                c.materialsPerUnit(),
                                c.worksPerUnit(),
                                c.lines().stream()
                                        .map(DesignEstimateService::toLineDto)
                                        .toList()))
                        .toList();
        return new EstimateDto(
                e.getId(),
                e.getGenerationId(),
                e.getVersion(),
                e.getCalculatedAt(),
                e.getPricesCollectedAt(),
                isOutdated(e),
                e.isIncomplete(),
                new EstimateParams(
                        e.getTier(),
                        e.getCity(),
                        e.getRoomCondition(),
                        e.getDoors(),
                        e.getWindows(),
                        e.getApronLengthM(),
                        List.copyOf(e.getExcludedCategories()),
                        e.isIncludeWorks(),
                        e.isIncludeReserve()),
                new EstimateDto.RoomDto(
                        g.lengthM(),
                        g.widthM(),
                        g.heightM(),
                        g.floorArea(),
                        g.wallArea(),
                        g.ceilingArea(),
                        g.perimeter(),
                        g.baseboardLength()),
                categories,
                generation.getNotInCatalog(),
                new EstimateDto.TotalsDto(
                        e.getMaterialsTotal(),
                        e.getWorksTotal(),
                        e.getReserveTotal(),
                        e.getGrandTotal(),
                        EstimateCalculator.rangeBound(e.getGrandTotal(), properties.getAccuracyPct(), false),
                        EstimateCalculator.rangeBound(e.getGrandTotal(), properties.getAccuracyPct(), true)));
    }

    private static EstimateDto.LineDto toLineDto(EstimateCalculator.Line l) {
        EstimateDto.PriceInfoDto info = l.priceSource() == PriceSource.PARSER
                ? new EstimateDto.PriceInfoDto(l.shops(), l.products(), l.priceMin(), l.priceMax())
                : null;
        return new EstimateDto.LineDto(
                l.kind(),
                l.itemCode(),
                l.name(),
                l.designMaterialCode(),
                l.prep(),
                l.fromPrompt(),
                l.quantity(),
                l.unit(),
                l.unitPrice(),
                l.total(),
                l.priceSource(),
                info);
    }

    /** The categories the generation has a material for, without the excluded ones. */
    private Set<DesignMaterialCategory> shownCategories(DesignEstimate e, DesignGeneration generation) {
        Set<DesignMaterialCategory> shown = generationMaterialRepository.findByGenerationId(generation.getId()).stream()
                .map(DesignGenerationMaterial::getCategory)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DesignMaterialCategory.class)));
        shown.removeAll(e.getExcludedCategories());
        return shown;
    }

    /** A price import or a manual price change after the calculation (TZ-10, p. 4.8). */
    private boolean isOutdated(DesignEstimate e) {
        OffsetDateTime parser = parserPriceRepository.findLatestUpdate();
        OffsetDateTime items = itemRepository.findLatestUpdate();
        OffsetDateTime latest = parser == null ? items : items == null || parser.isAfter(items) ? parser : items;
        return latest != null && e.getCalculatedAt().isBefore(latest);
    }
}
