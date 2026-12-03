package kz.stroycheck.design.estimate.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignQtyBasis;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.estimate.dto.EstimateParams;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimateRecipe;
import kz.stroycheck.design.estimate.entity.PriceSource;
import kz.stroycheck.design.estimate.entity.RoomCondition;

/**
 * The estimate calculation of TZ-10, p. 4.2 - 4.8. Pure: no Spring, no database, no clock (the moment is an
 * argument): everything it needs is in {@link Input}.
 */
public final class EstimateCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal RANGE_STEP = BigDecimal.valueOf(10_000);

    private EstimateCalculator() {}

    /** A catalog material of the generation (or of the style) with its amount rule. */
    public record MaterialSpec(
            DesignMaterialCategory category,
            String code,
            String unit,
            DesignQtyBasis basis,
            BigDecimal rate,
            boolean fromPrompt) {}

    /**
     * @param materials one material per category of the generation
     * @param wallsRest style walls material of the kitchen (room type NULL); not null only if the style has its own
     *     kitchen walls row, which then counts only the apron (p. 4.2)
     */
    public record Input(
            DesignRoomType roomType,
            RoomGeometry geometry,
            EstimateParams params,
            List<MaterialSpec> materials,
            MaterialSpec wallsRest,
            BigDecimal apronHeightM,
            List<EstimateRecipe> recipes,
            Map<String, EstimateItem> items,
            Map<String, EstimateParserPrice> parserPrices,
            BigDecimal materialsCoef,
            BigDecimal worksCoef,
            BigDecimal reservePct,
            BigDecimal accuracyPct,
            OffsetDateTime now,
            Duration parserMaxAge) {}

    /** A line of the estimate; price fields are null when the price is not known ({@link PriceSource#NONE}). */
    public record Line(
            DesignMaterialCategory category,
            EstimateItemKind kind,
            boolean prep,
            boolean fromPrompt,
            String designMaterialCode,
            String itemCode,
            String name,
            String unit,
            BigDecimal quantity,
            Long unitPrice,
            Long total,
            PriceSource priceSource,
            Integer shops,
            Integer products,
            Long priceMin,
            Long priceMax,
            int sortOrder) {}

    public record Totals(long materials, long works, long reserve, long grand, long rangeFrom, long rangeTo) {}

    public record Result(List<Line> lines, Totals totals, boolean incomplete, OffsetDateTime pricesCollectedAt) {}

    /** Totals of a category; {@code measure} and the per-unit prices are null for the lighting. */
    public record CategorySummary(
            DesignMaterialCategory category,
            BigDecimal measure,
            String measureUnit,
            long materialsTotal,
            long worksTotal,
            Long materialsPerUnit,
            Long worksPerUnit,
            List<Line> lines) {}

    private record Slot(MaterialSpec spec, BigDecimal base) {}

    public static Result calculate(Input in) {
        RoomGeometry g = in.geometry();
        List<Line> lines = new ArrayList<>();
        for (DesignMaterialCategory category : DesignMaterialCategory.values()) {
            if (in.params().excludedCategories().contains(category)) {
                continue;
            }
            List<Slot> slots = slots(in, category);
            if (slots.isEmpty()) {
                continue;
            }
            addPreparation(in, category, lines);
            for (Slot slot : slots) {
                addMaterialLines(in, slot, lines);
            }
        }
        List<Line> numbered = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            numbered.add(withSortOrder(lines.get(i), i));
        }
        return totals(in, numbered);
    }

    /** Groups the lines by category in the fixed order; the categories without lines are absent. */
    public static List<CategorySummary> summarize(List<Line> lines, RoomGeometry g) {
        return summarize(lines, g, lines.stream().map(Line::category).collect(Collectors.toCollection(HashSet::new)));
    }

    /**
     * Groups the lines by the given categories in the fixed order. A category may have no lines (a stretch
     * ceiling is only a work, and the works are off): it is still shown, with zero totals.
     */
    public static List<CategorySummary> summarize(
            List<Line> lines, RoomGeometry g, Collection<DesignMaterialCategory> categories) {
        Map<DesignMaterialCategory, List<Line>> byCategory = new EnumMap<>(DesignMaterialCategory.class);
        for (Line line : lines) {
            byCategory.computeIfAbsent(line.category(), k -> new ArrayList<>()).add(line);
        }
        List<CategorySummary> result = new ArrayList<>();
        for (DesignMaterialCategory category : DesignMaterialCategory.values()) {
            if (!categories.contains(category)) {
                continue;
            }
            List<Line> own = byCategory.getOrDefault(category, List.of());
            long materials = sum(own, EstimateItemKind.MATERIAL);
            long works = sum(own, EstimateItemKind.WORK);
            BigDecimal measure = measure(category, g);
            result.add(new CategorySummary(
                    category,
                    measure,
                    measureUnit(category),
                    materials,
                    works,
                    perUnit(materials, measure),
                    perUnit(works, measure),
                    own));
        }
        return result;
    }

    // ── slots ────────────────────────────────────────────────────────────────────────────

    private static List<Slot> slots(Input in, DesignMaterialCategory category) {
        MaterialSpec spec = in.materials().stream()
                .filter(m -> m.category() == category)
                .findFirst()
                .orElse(null);
        if (spec == null) {
            return List.of();
        }
        RoomGeometry g = in.geometry();
        boolean apron = category == DesignMaterialCategory.WALLS
                && in.roomType() == DesignRoomType.KITCHEN
                && !spec.fromPrompt()
                && in.wallsRest() != null;
        if (!apron) {
            return List.of(new Slot(spec, base(spec.basis(), g, g.wallArea())));
        }
        BigDecimal length = in.params().apronLengthM() != null
                ? in.params().apronLengthM()
                : g.lengthM().max(g.widthM());
        BigDecimal apronArea = length.multiply(in.apronHeightM()).min(g.wallArea());
        BigDecimal restArea = g.wallArea().subtract(apronArea).max(BigDecimal.ZERO);
        return List.of(new Slot(spec, apronArea), new Slot(in.wallsRest(), restArea));
    }

    private static BigDecimal base(DesignQtyBasis basis, RoomGeometry g, BigDecimal wallArea) {
        return switch (basis) {
            case FLOOR_AREA -> g.floorArea();
            case CEILING_AREA -> g.ceilingArea();
            case WALL_AREA -> wallArea;
            case BASEBOARD_LENGTH -> g.baseboardLength();
            case PERIMETER -> g.perimeter();
            case ROOM -> BigDecimal.ONE;
        };
    }

    // ── lines ────────────────────────────────────────────────────────────────────────────

    private static void addPreparation(Input in, DesignMaterialCategory category, List<Line> lines) {
        RoomGeometry g = in.geometry();
        BigDecimal base =
                switch (category) {
                    case FLOOR -> g.floorArea();
                    case WALLS -> g.wallArea();
                    case CEILING -> g.ceilingArea();
                    default -> null;
                };
        if (base == null || in.params().roomCondition() == RoomCondition.READY || base.signum() <= 0) {
            return;
        }
        in.recipes().stream()
                .filter(r -> r.getCategory() == category && applies(r, in))
                .sorted(Comparator.comparingInt(EstimateRecipe::getSortOrder))
                .forEach(r -> addLine(in, r, category, null, false, true, base, lines));
    }

    private static void addMaterialLines(Input in, Slot slot, List<Line> lines) {
        MaterialSpec spec = slot.spec();
        BigDecimal q = slot.base().multiply(spec.rate());
        if (q.signum() <= 0) {
            return;
        }
        if ("PCS".equals(spec.unit())) {
            q = RoomGeometry.pieces(q);
        }
        BigDecimal quantity = q;
        in.recipes().stream()
                .filter(r -> spec.code().equals(r.getMaterialCode()) && applies(r, in))
                .sorted(Comparator.comparingInt(EstimateRecipe::getSortOrder))
                .forEach(r -> addLine(in, r, spec.category(), spec.code(), spec.fromPrompt(), false, quantity, lines));
    }

    private static boolean applies(EstimateRecipe r, Input in) {
        return (r.getRoomType() == null || r.getRoomType() == in.roomType())
                && (r.getRoomCondition() == null
                        || r.getRoomCondition() == in.params().roomCondition());
    }

    private static void addLine(
            Input in,
            EstimateRecipe recipe,
            DesignMaterialCategory category,
            String designMaterialCode,
            boolean fromPrompt,
            boolean prep,
            BigDecimal q,
            List<Line> lines) {
        EstimateItem item = in.items().get(recipe.getItemCode());
        if (item == null || !item.isActive()) {
            return;
        }
        if (item.getKind() == EstimateItemKind.WORK && !in.params().includeWorks()) {
            return;
        }
        BigDecimal need = q.multiply(recipe.getConsumption());
        if (item.getKind() == EstimateItemKind.MATERIAL) {
            need = need.multiply(BigDecimal.ONE.add(recipe.getWastePct().divide(HUNDRED)));
        }
        BigDecimal quantity =
                ("PCS".equals(item.getUnit()) ? RoomGeometry.pieces(need) : need).setScale(2, RoundingMode.HALF_UP);
        lines.add(price(in, item, category, designMaterialCode, fromPrompt, prep, quantity));
    }

    private static Line price(
            Input in,
            EstimateItem item,
            DesignMaterialCategory category,
            String designMaterialCode,
            boolean fromPrompt,
            boolean prep,
            BigDecimal quantity) {
        BigDecimal coef = item.getKind() == EstimateItemKind.MATERIAL ? in.materialsCoef() : in.worksCoef();
        BigDecimal base = null;
        PriceSource source = PriceSource.NONE;
        EstimateParserPrice parser = null;
        EstimateParserPrice candidate =
                item.getParserCategory() == null ? null : in.parserPrices().get(item.getParserCategory());
        if (candidate != null && !candidate.getCollectedAt().isBefore(in.now().minus(in.parserMaxAge()))) {
            parser = candidate;
            base = switch (in.params().tier()) {
                case ECONOMY -> candidate.getMin();
                case STANDARD -> candidate.getMedian();
                case PREMIUM -> candidate.getMax();};
            source = PriceSource.PARSER;
        } else if (item.getManualPrice() != null) {
            base = BigDecimal.valueOf(item.getManualPrice());
            source = PriceSource.MANUAL;
        }
        Long unitPrice = null;
        Long total = null;
        if (base != null) {
            unitPrice = base.multiply(coef).setScale(0, RoundingMode.HALF_UP).longValueExact();
            total = quantity.multiply(BigDecimal.valueOf(unitPrice))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
        }
        return new Line(
                category,
                item.getKind(),
                prep,
                fromPrompt,
                designMaterialCode,
                item.getCode(),
                item.getNameRu(),
                item.getUnit(),
                quantity,
                unitPrice,
                total,
                source,
                parser == null ? null : parser.getNSources(),
                parser == null ? null : parser.getNProducts(),
                parser == null ? null : round(parser.getMin()),
                parser == null ? null : round(parser.getMax()),
                0);
    }

    private static Line withSortOrder(Line l, int order) {
        return new Line(
                l.category(),
                l.kind(),
                l.prep(),
                l.fromPrompt(),
                l.designMaterialCode(),
                l.itemCode(),
                l.name(),
                l.unit(),
                l.quantity(),
                l.unitPrice(),
                l.total(),
                l.priceSource(),
                l.shops(),
                l.products(),
                l.priceMin(),
                l.priceMax(),
                order);
    }

    // ── totals ───────────────────────────────────────────────────────────────────────────

    private static Result totals(Input in, List<Line> lines) {
        long materials = sum(lines, EstimateItemKind.MATERIAL);
        long works = sum(lines, EstimateItemKind.WORK);
        long reserve = 0;
        if (in.params().includeReserve()) {
            reserve = BigDecimal.valueOf(materials + works)
                    .multiply(in.reservePct())
                    .divide(HUNDRED, 0, RoundingMode.HALF_UP)
                    .longValueExact();
        }
        long grand = materials + works + reserve;
        long rangeFrom = rangeBound(grand, in.accuracyPct(), false);
        long rangeTo = rangeBound(grand, in.accuracyPct(), true);
        boolean incomplete = lines.stream().anyMatch(l -> l.priceSource() == PriceSource.NONE);
        OffsetDateTime collectedAt = lines.stream()
                .filter(l -> l.priceSource() == PriceSource.PARSER)
                .map(l -> in.parserPrices()
                        .get(in.items().get(l.itemCode()).getParserCategory())
                        .getCollectedAt())
                .min(Comparator.naturalOrder())
                .orElse(null);
        return new Result(
                lines, new Totals(materials, works, reserve, grand, rangeFrom, rangeTo), incomplete, collectedAt);
    }

    /** {@code grand * (1 +- accuracy / 100)}, rounded to 10 000 (HALF_UP). */
    public static long rangeBound(long grand, BigDecimal accuracyPct, boolean upper) {
        BigDecimal accuracy = accuracyPct.divide(HUNDRED);
        BigDecimal factor = upper ? BigDecimal.ONE.add(accuracy) : BigDecimal.ONE.subtract(accuracy);
        return BigDecimal.valueOf(grand)
                .multiply(factor)
                .divide(RANGE_STEP, 0, RoundingMode.HALF_UP)
                .multiply(RANGE_STEP)
                .longValueExact();
    }

    private static long sum(List<Line> lines, EstimateItemKind kind) {
        return lines.stream()
                .filter(l -> l.kind() == kind && l.total() != null)
                .mapToLong(Line::total)
                .sum();
    }

    private static long round(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static BigDecimal measure(DesignMaterialCategory category, RoomGeometry g) {
        return switch (category) {
            case FLOOR -> g.floorArea();
            case WALLS -> g.wallArea();
            case CEILING -> g.ceilingArea();
            case BASEBOARD -> g.baseboardLength();
            case LIGHTING -> null;
        };
    }

    private static String measureUnit(DesignMaterialCategory category) {
        return switch (category) {
            case BASEBOARD -> "M";
            case LIGHTING -> null;
            default -> "M2";
        };
    }

    private static Long perUnit(long total, BigDecimal measure) {
        if (measure == null || measure.signum() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(total)
                .divide(measure, 0, RoundingMode.HALF_UP)
                .longValueExact();
    }
}
