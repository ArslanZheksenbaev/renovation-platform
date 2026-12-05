package kz.stroycheck.design.estimate.service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignQtyBasis;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.estimate.dto.EstimateParams;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimateRecipe;
import kz.stroycheck.design.estimate.entity.EstimateTier;
import kz.stroycheck.design.estimate.entity.RoomCondition;

/** A small directory with the same shape as the seed of V26, for the calculator tests. */
final class EstimateFixtures {

    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-28T10:00:00Z");
    static final OffsetDateTime COLLECTED = OffsetDateTime.parse("2026-11-13T07:34:09Z");

    private EstimateFixtures() {}

    static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    static EstimateItem item(String code, EstimateItemKind kind, String unit, String parserCategory, Long manualPrice) {
        return EstimateItem.builder()
                .code(code)
                .kind(kind)
                .nameRu("Name " + code)
                .unit(unit)
                .parserCategory(parserCategory)
                .manualPrice(manualPrice)
                .updatedAt(NOW)
                .build();
    }

    static Map<String, EstimateItem> items() {
        EstimateItemKind m = EstimateItemKind.MATERIAL;
        EstimateItemKind w = EstimateItemKind.WORK;
        return List.of(
                        item("MAT_LAMINATE", m, "M2", "laminate", null),
                        item("MAT_UNDERLAY", m, "M2", null, 600L),
                        item("WORK_LAMINATE", w, "M2", null, 2500L),
                        item("MAT_PAINT", m, "M2", "paint", 1700L),
                        item("MAT_PRIMER", m, "L", null, 400L),
                        item("WORK_PAINT", w, "M2", null, 1500L),
                        item("MAT_PORCELAIN", m, "M2", "porcelain_tile", null),
                        item("MAT_TILE_GLUE", m, "KG", null, 120L),
                        item("WORK_WALL_TILE", w, "M2", null, 8000L),
                        item("WORK_FLOOR_TILE", w, "M2", null, 7000L),
                        item("MAT_WATERPROOFING", m, "KG", null, 1000L),
                        item("WORK_WATERPROOFING", w, "M2", null, 2000L),
                        item("MAT_SCREED", m, "KG", null, 60L),
                        item("WORK_SCREED", w, "M2", null, 3500L),
                        item("WORK_DEMOLISH_FLOOR", w, "M2", null, 1500L),
                        item("WORK_DEBRIS", w, "M2", null, 500L),
                        item("MAT_SPOT", m, "PCS", null, 3500L),
                        item("WORK_SPOT", w, "PCS", null, 3000L),
                        item("MAT_NOPRICE", m, "M2", null, null))
                .stream()
                .collect(Collectors.toMap(EstimateItem::getCode, Function.identity()));
    }

    static EstimateRecipe recipe(
            String materialCode, DesignRoomType roomType, String item, String consumption, int waste, int order) {
        return EstimateRecipe.builder()
                .materialCode(materialCode)
                .roomType(roomType)
                .itemCode(item)
                .consumption(bd(consumption))
                .wastePct(BigDecimal.valueOf(waste))
                .sortOrder(order)
                .build();
    }

    static EstimateRecipe prep(
            DesignMaterialCategory category,
            RoomCondition condition,
            String item,
            String consumption,
            int waste,
            int order) {
        return EstimateRecipe.builder()
                .category(category)
                .roomCondition(condition)
                .itemCode(item)
                .consumption(bd(consumption))
                .wastePct(BigDecimal.valueOf(waste))
                .sortOrder(order)
                .build();
    }

    static List<EstimateRecipe> recipes() {
        return List.of(
                recipe("FLOOR_LAMINATE_GREY", null, "MAT_LAMINATE", "1", 8, 1),
                recipe("FLOOR_LAMINATE_GREY", null, "MAT_UNDERLAY", "1", 5, 2),
                recipe("FLOOR_LAMINATE_GREY", null, "WORK_LAMINATE", "1", 0, 3),
                recipe("FLOOR_PORCELAIN_LIGHT", null, "MAT_PORCELAIN", "1", 10, 1),
                recipe("FLOOR_PORCELAIN_LIGHT", null, "MAT_TILE_GLUE", "5", 0, 2),
                recipe("FLOOR_PORCELAIN_LIGHT", null, "WORK_FLOOR_TILE", "1", 0, 3),
                recipe("FLOOR_PORCELAIN_LIGHT", DesignRoomType.BATHROOM, "MAT_WATERPROOFING", "1.5", 0, 4),
                recipe("FLOOR_PORCELAIN_LIGHT", DesignRoomType.BATHROOM, "WORK_WATERPROOFING", "1", 0, 5),
                recipe("WALLS_PAINT_WHITE", null, "MAT_PAINT", "1", 5, 1),
                recipe("WALLS_PAINT_WHITE", null, "MAT_PRIMER", "0.15", 0, 2),
                recipe("WALLS_PAINT_WHITE", null, "WORK_PAINT", "1", 0, 3),
                recipe("WALLS_TILE_PORCELAIN_GREY", null, "MAT_PORCELAIN", "1", 10, 1),
                recipe("WALLS_TILE_PORCELAIN_GREY", null, "MAT_TILE_GLUE", "5", 0, 2),
                recipe("WALLS_TILE_PORCELAIN_GREY", null, "WORK_WALL_TILE", "1", 0, 3),
                recipe("LIGHTING_SPOTS_RECESSED", null, "MAT_SPOT", "1", 0, 1),
                recipe("LIGHTING_SPOTS_RECESSED", null, "WORK_SPOT", "1", 0, 2),
                recipe("FLOOR_NOPRICE", null, "MAT_NOPRICE", "1", 0, 1),
                prep(DesignMaterialCategory.FLOOR, RoomCondition.NEW_BUILDING, "MAT_SCREED", "20", 5, 1),
                prep(DesignMaterialCategory.FLOOR, RoomCondition.NEW_BUILDING, "WORK_SCREED", "1", 0, 2),
                prep(DesignMaterialCategory.FLOOR, RoomCondition.SECONDARY, "WORK_DEMOLISH_FLOOR", "1", 0, 1),
                prep(DesignMaterialCategory.FLOOR, RoomCondition.SECONDARY, "WORK_DEBRIS", "1", 0, 2));
    }

    static EstimateParserPrice parserPrice(
            String category, String median, String min, String max, int sources, int products, OffsetDateTime at) {
        return EstimateParserPrice.builder()
                .parserCategory(category)
                .median(bd(median))
                .min(bd(min))
                .max(bd(max))
                .nSources(sources)
                .nProducts(products)
                .perSiteMedian(Map.of())
                .runId("run")
                .collectedAt(at)
                .updatedAt(at)
                .build();
    }

    static Map<String, EstimateParserPrice> parserPrices(OffsetDateTime at) {
        return List.of(
                        parserPrice("laminate", "5330.01", "4390.00", "12020.02", 5, 101, at),
                        parserPrice("paint", "1536.25", "1455.56", "2318.06", 3, 29, at),
                        parserPrice("porcelain_tile", "8300.00", "6190.05", "10990.28", 3, 44, at))
                .stream()
                .collect(Collectors.toMap(EstimateParserPrice::getParserCategory, Function.identity()));
    }

    static EstimateCalculator.MaterialSpec spec(
            DesignMaterialCategory category,
            String code,
            String unit,
            DesignQtyBasis basis,
            String rate,
            boolean fromPrompt) {
        return new EstimateCalculator.MaterialSpec(category, code, unit, basis, bd(rate), fromPrompt);
    }

    static EstimateCalculator.MaterialSpec laminate() {
        return spec(DesignMaterialCategory.FLOOR, "FLOOR_LAMINATE_GREY", "M2", DesignQtyBasis.FLOOR_AREA, "1", false);
    }

    static EstimateCalculator.MaterialSpec floorTile() {
        return spec(DesignMaterialCategory.FLOOR, "FLOOR_PORCELAIN_LIGHT", "M2", DesignQtyBasis.FLOOR_AREA, "1", false);
    }

    static EstimateCalculator.MaterialSpec paint() {
        return spec(DesignMaterialCategory.WALLS, "WALLS_PAINT_WHITE", "M2", DesignQtyBasis.WALL_AREA, "1", false);
    }

    static EstimateCalculator.MaterialSpec wallTile(boolean fromPrompt) {
        return spec(
                DesignMaterialCategory.WALLS,
                "WALLS_TILE_PORCELAIN_GREY",
                "M2",
                DesignQtyBasis.WALL_AREA,
                "1",
                fromPrompt);
    }

    static EstimateCalculator.MaterialSpec spots() {
        return spec(
                DesignMaterialCategory.LIGHTING,
                "LIGHTING_SPOTS_RECESSED",
                "PCS",
                DesignQtyBasis.FLOOR_AREA,
                "0.5",
                false);
    }

    static EstimateParams defaultParams(RoomCondition condition) {
        return new EstimateParams(EstimateTier.STANDARD, "Алматы", condition, 1, 1, null, List.of(), true, true);
    }

    static RoomGeometry livingGeometry() {
        return RoomGeometry.of(
                bd("5.2"),
                bd("3.8"),
                bd("2.7"),
                1,
                1,
                new RoomGeometry.Opening(bd("0.8"), bd("2.0")),
                new RoomGeometry.Opening(bd("1.5"), bd("1.5")));
    }

    static RoomGeometry kitchenGeometry() {
        return RoomGeometry.of(
                bd("3.0"),
                bd("2.5"),
                bd("2.7"),
                1,
                1,
                new RoomGeometry.Opening(bd("0.8"), bd("2.0")),
                new RoomGeometry.Opening(bd("1.5"), bd("1.5")));
    }

    static EstimateCalculator.Input input(
            DesignRoomType roomType,
            RoomGeometry geometry,
            EstimateParams params,
            List<EstimateCalculator.MaterialSpec> materials) {
        return new EstimateCalculator.Input(
                roomType,
                geometry,
                params,
                materials,
                null,
                bd("0.6"),
                recipes(),
                items(),
                parserPrices(COLLECTED),
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.TEN,
                BigDecimal.valueOf(15),
                NOW,
                java.time.Duration.ofDays(90));
    }
}
