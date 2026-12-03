package kz.stroycheck.design.estimate.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.stroycheck.design.estimate.config.EstimateProperties;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportHistoryDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ItemDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ParserPriceDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.RegionDto;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimatePriceImport;
import kz.stroycheck.design.estimate.entity.EstimateRegion;
import kz.stroycheck.design.estimate.entity.PriceSource;
import kz.stroycheck.design.estimate.repository.EstimateItemRepository;
import kz.stroycheck.design.estimate.repository.EstimateParserPriceRepository;
import kz.stroycheck.design.estimate.repository.EstimatePriceImportRepository;
import kz.stroycheck.design.estimate.repository.EstimateRegionRepository;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Items, manual prices, parser prices and city coefficients for the administrator (TZ-10, p. 5.4). */
@Service
@RequiredArgsConstructor
public class EstimateAdminService {

    private static final BigDecimal MIN_COEF = new BigDecimal("0.50");
    private static final BigDecimal MAX_COEF = new BigDecimal("2.00");
    /** A manual price above this is a typo (the largest seed price is 120 000). */
    private static final long MAX_MANUAL_PRICE = 100_000_000L;

    private final EstimateItemRepository itemRepository;
    private final EstimateParserPriceRepository parserPriceRepository;
    private final EstimatePriceImportRepository importRepository;
    private final EstimateRegionRepository regionRepository;
    private final UserRepository userRepository;
    private final EstimateProperties properties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ItemDto> listItems(EstimateItemKind kind, String query) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        Map<String, EstimateParserPrice> prices = parserPrices();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return itemRepository.findAllByOrderByKindAscNameRuAsc().stream()
                .filter(i -> kind == null || i.getKind() == kind)
                .filter(i -> needle.isEmpty()
                        || i.getNameRu().toLowerCase(Locale.ROOT).contains(needle)
                        || i.getCode().toLowerCase(Locale.ROOT).contains(needle))
                .map(i -> toDto(i, prices, now))
                .toList();
    }

    /** {@code manualPrice == null} removes the price. */
    @Transactional
    public ItemDto setManualPrice(String code, Long manualPrice, UUID adminId) {
        EstimateItem item =
                itemRepository.findById(code).orElseThrow(() -> new ResourceNotFoundException("Estimate item", code));
        if (manualPrice != null && (manualPrice < 0 || manualPrice > MAX_MANUAL_PRICE)) {
            throw new BusinessException(
                    ErrorCode.ESTIMATE_INVALID_IMPORT, "manualPrice must be between 0 and " + MAX_MANUAL_PRICE);
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        item.setManualPrice(manualPrice);
        item.setUpdatedAt(now);
        item.setUpdatedBy(adminId);
        itemRepository.save(item);
        return toDto(item, parserPrices(), now);
    }

    @Transactional(readOnly = true)
    public List<ParserPriceDto> listParserPrices() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return parserPriceRepository.findAll().stream()
                .sorted(Comparator.comparing(EstimateParserPrice::getParserCategory))
                .map(p -> new ParserPriceDto(
                        p.getParserCategory(),
                        p.getMedian(),
                        p.getMin(),
                        p.getMax(),
                        p.getNSources(),
                        p.getNProducts(),
                        p.getPerSiteMedian(),
                        p.getRunId(),
                        p.getCollectedAt(),
                        p.getUpdatedAt(),
                        isStale(p, now)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ImportHistoryDto> listImports() {
        List<EstimatePriceImport> imports = importRepository.findAllByOrderByImportedAtDesc();
        Set<UUID> adminIds = imports.stream()
                .map(EstimatePriceImport::getImportedBy)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> names = userRepository.findAllById(adminIds).stream()
                .collect(Collectors.toMap(User::getId, User::getFullName, (a, b) -> a));
        return imports.stream()
                .map(i -> new ImportHistoryDto(
                        i.getId(),
                        i.getRunId(),
                        i.getParserVersion(),
                        i.getCollectedAt(),
                        i.getImportedAt(),
                        i.getImportedBy(),
                        i.getImportedBy() == null ? null : names.get(i.getImportedBy())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RegionDto> listRegions() {
        return regionRepository.findAll().stream()
                .sorted(Comparator.comparing((EstimateRegion r) -> EstimateRegion.OTHER.equals(r.getCity()))
                        .thenComparing(EstimateRegion::getCity))
                .map(r -> new RegionDto(r.getCity(), r.getMaterialsCoef(), r.getWorksCoef()))
                .toList();
    }

    /** Creates the city if it is new; the coefficients are 0.50 - 2.00. */
    @Transactional
    public RegionDto saveRegion(String city, BigDecimal materialsCoef, BigDecimal worksCoef) {
        if (city == null || city.isBlank() || city.length() > 100) {
            throw new BusinessException(ErrorCode.ESTIMATE_INVALID_IMPORT, "The city is empty or too long");
        }
        BigDecimal materials = coef(materialsCoef, "materialsCoef");
        BigDecimal works = coef(worksCoef, "worksCoef");
        EstimateRegion region = regionRepository
                .findById(city)
                .orElseGet(() -> EstimateRegion.builder().city(city).build());
        region.setMaterialsCoef(materials);
        region.setWorksCoef(works);
        regionRepository.save(region);
        return new RegionDto(region.getCity(), materials, works);
    }

    private static BigDecimal coef(BigDecimal value, String name) {
        if (value == null) {
            throw new BusinessException(ErrorCode.ESTIMATE_INVALID_IMPORT, name + " is required");
        }
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        if (rounded.compareTo(MIN_COEF) < 0 || rounded.compareTo(MAX_COEF) > 0) {
            throw new BusinessException(ErrorCode.ESTIMATE_INVALID_IMPORT, name + " must be between 0.50 and 2.00");
        }
        return rounded;
    }

    private Map<String, EstimateParserPrice> parserPrices() {
        return parserPriceRepository.findAll().stream()
                .collect(Collectors.toMap(EstimateParserPrice::getParserCategory, p -> p));
    }

    private boolean isStale(EstimateParserPrice price, OffsetDateTime now) {
        return price.getCollectedAt().isBefore(now.minus(properties.getParser().getMaxAge()));
    }

    /** The price now, the parser median for the standard tier or the manual one (TZ-10, p. 4.3). */
    private ItemDto toDto(EstimateItem item, Map<String, EstimateParserPrice> prices, OffsetDateTime now) {
        EstimateParserPrice parser = item.getParserCategory() == null ? null : prices.get(item.getParserCategory());
        Long effective = null;
        PriceSource source = PriceSource.NONE;
        if (parser != null && !isStale(parser, now)) {
            effective = parser.getMedian().setScale(0, RoundingMode.HALF_UP).longValueExact();
            source = PriceSource.PARSER;
        } else if (item.getManualPrice() != null) {
            effective = item.getManualPrice();
            source = PriceSource.MANUAL;
        }
        return new ItemDto(
                item.getCode(),
                item.getKind(),
                item.getNameRu(),
                item.getUnit(),
                item.getParserCategory(),
                item.getManualPrice(),
                item.isActive(),
                effective,
                source,
                item.getUpdatedAt());
    }
}
