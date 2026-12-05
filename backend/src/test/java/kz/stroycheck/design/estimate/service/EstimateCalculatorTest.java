package kz.stroycheck.design.estimate.service;

import static kz.stroycheck.design.estimate.service.EstimateFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.estimate.dto.EstimateParams;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimateTier;
import kz.stroycheck.design.estimate.entity.PriceSource;
import kz.stroycheck.design.estimate.entity.RoomCondition;
import kz.stroycheck.design.estimate.service.EstimateCalculator.CategorySummary;
import kz.stroycheck.design.estimate.service.EstimateCalculator.Input;
import kz.stroycheck.design.estimate.service.EstimateCalculator.Line;
import kz.stroycheck.design.estimate.service.EstimateCalculator.Result;
import org.junit.jupiter.api.Test;

class EstimateCalculatorTest {

    private static Input living(EstimateParams params, EstimateCalculator.MaterialSpec... materials) {
        return input(DesignRoomType.LIVING, livingGeometry(), params, List.of(materials));
    }

    private static Input with(
            Input i, Map<String, EstimateParserPrice> prices, String materialsCoef, String worksCoef) {
        return new Input(
                i.roomType(),
                i.geometry(),
                i.params(),
                i.materials(),
                i.wallsRest(),
                i.apronHeightM(),
                i.recipes(),
                i.items(),
                prices,
                bd(materialsCoef),
                bd(worksCoef),
                i.reservePct(),
                i.accuracyPct(),
                i.now(),
                i.parserMaxAge());
    }

    private static Input withPrices(Input i, Map<String, EstimateParserPrice> prices) {
        return with(i, prices, "1", "1");
    }

    private static EstimateParams params(
            EstimateTier tier,
            RoomCondition condition,
            boolean works,
            boolean reserve,
            DesignMaterialCategory... excluded) {
        return new EstimateParams(tier, "Алматы", condition, 1, 1, null, List.of(excluded), works, reserve);
    }

    private static Line line(Result r, String itemCode) {
        return r.lines().stream()
                .filter(l -> l.itemCode().equals(itemCode))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no line " + itemCode));
    }

    private static List<String> codes(Result r, DesignMaterialCategory category) {
        return r.lines().stream()
                .filter(l -> l.category() == category)
                .map(Line::itemCode)
                .toList();
    }

    // ── the example of the TZ, p. 4.6 ───────────────────────────────────────────────────

    @Test
    void laminateExample_quantitiesPricesAndPerSquareMetre() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), laminate()));

        Line lam = line(r, "MAT_LAMINATE");
        assertEquals(bd("21.34"), lam.quantity());
        assertEquals(5330L, lam.unitPrice());
        assertEquals(113_742L, lam.total());
        assertEquals(PriceSource.PARSER, lam.priceSource());
        assertEquals("FLOOR_LAMINATE_GREY", lam.designMaterialCode());
        Line underlay = line(r, "MAT_UNDERLAY");
        assertEquals(bd("20.75"), underlay.quantity());
        assertEquals(12_450L, underlay.total());
        assertEquals(PriceSource.MANUAL, underlay.priceSource());
        Line work = line(r, "WORK_LAMINATE");
        assertEquals(bd("19.76"), work.quantity());
        assertEquals(49_400L, work.total());

        CategorySummary floor =
                EstimateCalculator.summarize(r.lines(), livingGeometry()).get(0);
        assertEquals(DesignMaterialCategory.FLOOR, floor.category());
        assertEquals(bd("19.76"), floor.measure());
        assertEquals("M2", floor.measureUnit());
        assertEquals(126_192L, floor.materialsTotal());
        assertEquals(49_400L, floor.worksTotal());
        assertEquals(6_386L, floor.materialsPerUnit());
        assertEquals(2_500L, floor.worksPerUnit());
    }

    @Test
    void totals_reserveAndRange() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), laminate()));

        assertEquals(126_192L, r.totals().materials());
        assertEquals(49_400L, r.totals().works());
        assertEquals(17_559L, r.totals().reserve());
        assertEquals(193_151L, r.totals().grand());
        assertEquals(160_000L, r.totals().rangeFrom());
        assertEquals(220_000L, r.totals().rangeTo());
        assertFalse(r.incomplete());
    }

    @Test
    void range_exampleOfTheTz() {
        assertEquals(1_560_000L, EstimateCalculator.rangeBound(1_831_500L, BigDecimal.valueOf(15), false));
        assertEquals(2_110_000L, EstimateCalculator.rangeBound(1_831_500L, BigDecimal.valueOf(15), true));
    }

    @Test
    void reserveOff_grandIsMaterialsPlusWorks() {
        Result r = EstimateCalculator.calculate(
                living(params(EstimateTier.STANDARD, RoomCondition.READY, true, false), laminate()));

        assertEquals(0L, r.totals().reserve());
        assertEquals(175_592L, r.totals().grand());
    }

    @Test
    void worksOff_noWorkLinesAndNoWorksTotal() {
        Result r = EstimateCalculator.calculate(
                living(params(EstimateTier.STANDARD, RoomCondition.NEW_BUILDING, false, true), laminate()));

        assertTrue(r.lines().stream().noneMatch(l -> l.kind() == EstimateItemKind.WORK));
        assertEquals(0L, r.totals().works());
        assertTrue(r.lines().stream().anyMatch(l -> l.prep()), "preparation materials stay");
    }

    // ── prices ───────────────────────────────────────────────────────────────────────────

    @Test
    void tiers_economyMin_standardMedian_premiumMax() {
        for (Object[] c : new Object[][] {
            {EstimateTier.ECONOMY, 4390L, 1456L},
            {EstimateTier.STANDARD, 5330L, 1536L},
            {EstimateTier.PREMIUM, 12020L, 2318L}
        }) {
            Result r = EstimateCalculator.calculate(
                    living(params((EstimateTier) c[0], RoomCondition.READY, true, true), laminate(), paint()));
            assertEquals(c[1], line(r, "MAT_LAMINATE").unitPrice(), c[0].toString());
            assertEquals(c[2], line(r, "MAT_PAINT").unitPrice(), c[0].toString());
        }
    }

    @Test
    void tier_doesNotChangeManualPrices() {
        Result economy = EstimateCalculator.calculate(
                living(params(EstimateTier.ECONOMY, RoomCondition.READY, true, true), laminate()));
        Result premium = EstimateCalculator.calculate(
                living(params(EstimateTier.PREMIUM, RoomCondition.READY, true, true), laminate()));

        assertEquals(
                line(economy, "MAT_UNDERLAY").unitPrice(),
                line(premium, "MAT_UNDERLAY").unitPrice());
        assertEquals(
                line(economy, "WORK_LAMINATE").total(),
                line(premium, "WORK_LAMINATE").total());
    }

    @Test
    void priceInfo_ofTheParserLine() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), laminate()));

        Line lam = line(r, "MAT_LAMINATE");
        assertEquals(5, lam.shops());
        assertEquals(101, lam.products());
        assertEquals(4390L, lam.priceMin());
        assertEquals(12020L, lam.priceMax());
        assertNull(line(r, "MAT_UNDERLAY").shops());
    }

    @Test
    void noParserPrice_fallsBackToManualPrice() {
        Input in = withPrices(living(defaultParams(RoomCondition.READY), paint()), Map.of());

        Line paint = line(EstimateCalculator.calculate(in), "MAT_PAINT");

        assertEquals(PriceSource.MANUAL, paint.priceSource());
        assertEquals(1700L, paint.unitPrice());
        assertNull(paint.shops());
    }

    @Test
    void noPriceAtAll_lineIsNoneAndTheEstimateIncomplete() {
        Input in = withPrices(living(defaultParams(RoomCondition.READY), laminate()), Map.of());

        Result r = EstimateCalculator.calculate(in);

        Line lam = line(r, "MAT_LAMINATE");
        assertEquals(PriceSource.NONE, lam.priceSource());
        assertNull(lam.unitPrice());
        assertNull(lam.total());
        assertEquals(bd("21.34"), lam.quantity());
        assertTrue(r.incomplete());
        assertEquals(12_450L, r.totals().materials(), "the unpriced line is not in the total");
        assertNull(r.pricesCollectedAt());
    }

    @Test
    void outdatedParserPrice_fallsBackToManual_andPriceOfExactlyMaxAgeStillCounts() {
        Input fresh = withPrices(
                living(defaultParams(RoomCondition.READY), paint()), parserPrices(NOW.minus(Duration.ofDays(90))));
        Input stale = withPrices(
                living(defaultParams(RoomCondition.READY), paint()),
                parserPrices(NOW.minus(Duration.ofDays(90)).minusSeconds(1)));

        assertEquals(
                PriceSource.PARSER,
                line(EstimateCalculator.calculate(fresh), "MAT_PAINT").priceSource());
        Line outdated = line(EstimateCalculator.calculate(stale), "MAT_PAINT");
        assertEquals(PriceSource.MANUAL, outdated.priceSource());
        assertEquals(1700L, outdated.unitPrice());
    }

    @Test
    void cityCoefficients_materialsAndWorksSeparately_andRoundedBeforeTheTotal() {
        Input in =
                with(living(defaultParams(RoomCondition.READY), laminate()), parserPrices(COLLECTED), "1.05", "0.80");

        Result r = EstimateCalculator.calculate(in);

        Line lam = line(r, "MAT_LAMINATE");
        assertEquals(5597L, lam.unitPrice(), "5330.01 * 1.05 = 5596.51");
        assertEquals(119_440L, lam.total(), "21.34 * 5597");
        assertEquals(630L, line(r, "MAT_UNDERLAY").unitPrice());
        assertEquals(2000L, line(r, "WORK_LAMINATE").unitPrice());
        assertEquals(39_520L, line(r, "WORK_LAMINATE").total());
        assertEquals(4390L, lam.priceMin(), "the price info is without the city coefficient");
    }

    @Test
    void pricesCollectedAt_isTheEarliestOfTheUsedParserPrices() {
        OffsetDateTime older = COLLECTED.minusDays(5);
        Map<String, EstimateParserPrice> prices = new java.util.HashMap<>(parserPrices(COLLECTED));
        prices.put("paint", parserPrice("paint", "1536.25", "1455.56", "2318.06", 3, 29, older));

        Result both = EstimateCalculator.calculate(
                withPrices(living(defaultParams(RoomCondition.READY), laminate(), paint()), prices));
        Result floorOnly = EstimateCalculator.calculate(
                withPrices(living(defaultParams(RoomCondition.READY), laminate()), prices));

        assertEquals(older, both.pricesCollectedAt());
        assertEquals(COLLECTED, floorOnly.pricesCollectedAt());
    }

    // ── room condition and categories ────────────────────────────────────────────────────

    @Test
    void newBuilding_addsPreparationBeforeTheMaterials() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.NEW_BUILDING), laminate()));

        assertEquals(
                List.of("MAT_SCREED", "WORK_SCREED", "MAT_LAMINATE", "MAT_UNDERLAY", "WORK_LAMINATE"),
                codes(r, DesignMaterialCategory.FLOOR));
        Line screed = line(r, "MAT_SCREED");
        assertTrue(screed.prep());
        assertNull(screed.designMaterialCode());
        assertFalse(screed.fromPrompt());
        assertEquals(bd("414.96"), screed.quantity(), "19.76 * 20 * 1.05");
        assertEquals(24_898L, screed.total());
        assertEquals(69_160L, line(r, "WORK_SCREED").total());
        assertFalse(line(r, "MAT_LAMINATE").prep());
    }

    @Test
    void secondary_demolitionInsteadOfScreed() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.SECONDARY), laminate()));

        assertEquals(
                List.of("WORK_DEMOLISH_FLOOR", "WORK_DEBRIS", "MAT_LAMINATE", "MAT_UNDERLAY", "WORK_LAMINATE"),
                codes(r, DesignMaterialCategory.FLOOR));
        assertEquals(29_640L, line(r, "WORK_DEMOLISH_FLOOR").total());
        assertEquals(9_880L, line(r, "WORK_DEBRIS").total());
    }

    @Test
    void ready_hasNoPreparation() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), laminate()));

        assertTrue(r.lines().stream().noneMatch(Line::prep));
    }

    @Test
    void excludedCategory_hasNeitherLinesNorPreparation() {
        Result r = EstimateCalculator.calculate(living(
                params(EstimateTier.STANDARD, RoomCondition.NEW_BUILDING, true, true, DesignMaterialCategory.FLOOR),
                laminate(),
                paint()));

        assertTrue(codes(r, DesignMaterialCategory.FLOOR).isEmpty());
        assertTrue(r.lines().stream().noneMatch(l -> l.category() == DesignMaterialCategory.FLOOR));
        assertEquals(
                List.of(DesignMaterialCategory.WALLS),
                EstimateCalculator.summarize(r.lines(), livingGeometry()).stream()
                        .map(CategorySummary::category)
                        .toList());
    }

    @Test
    void categoriesInTheFixedOrder_andSortOrderIsContinuous() {
        Result r =
                EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), spots(), paint(), laminate()));

        List<DesignMaterialCategory> order = EstimateCalculator.summarize(r.lines(), livingGeometry()).stream()
                .map(CategorySummary::category)
                .toList();
        assertEquals(
                List.of(DesignMaterialCategory.FLOOR, DesignMaterialCategory.WALLS, DesignMaterialCategory.LIGHTING),
                order);
        for (int i = 0; i < r.lines().size(); i++) {
            assertEquals(i, r.lines().get(i).sortOrder());
        }
    }

    @Test
    void lighting_piecesAreRoundedUp_andHasNoMeasure() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), spots()));

        Line spot = line(r, "MAT_SPOT");
        assertEquals(0, bd("10").compareTo(spot.quantity()), "19.76 * 0.5 = 9.88 -> 10");
        assertEquals(35_000L, spot.total());
        assertEquals(30_000L, line(r, "WORK_SPOT").total());
        CategorySummary lighting =
                EstimateCalculator.summarize(r.lines(), livingGeometry()).get(0);
        assertNull(lighting.measure());
        assertNull(lighting.measureUnit());
        assertNull(lighting.materialsPerUnit());
        assertNull(lighting.worksPerUnit());
    }

    @Test
    void wallsCategory_perSquareMetreOfTheWalls() {
        Result r = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), paint()));

        CategorySummary walls =
                EstimateCalculator.summarize(r.lines(), livingGeometry()).get(0);
        assertEquals(bd("44.75"), walls.measure());
        assertEquals(1500L, walls.worksPerUnit());
        assertEquals(bd("46.99"), line(r, "MAT_PAINT").quantity(), "44.75 * 1.05");
    }

    // ── bathroom and kitchen ─────────────────────────────────────────────────────────────

    @Test
    void bathroom_addsItsOwnRowsOnly() {
        Result bathroom = EstimateCalculator.calculate(input(
                DesignRoomType.BATHROOM, livingGeometry(), defaultParams(RoomCondition.READY), List.of(floorTile())));
        Result livingRoom = EstimateCalculator.calculate(living(defaultParams(RoomCondition.READY), floorTile()));

        assertEquals(bd("29.64"), line(bathroom, "MAT_WATERPROOFING").quantity());
        assertEquals(39_520L, line(bathroom, "WORK_WATERPROOFING").total());
        assertTrue(livingRoom.lines().stream().noneMatch(l -> l.itemCode().contains("WATERPROOFING")));
    }

    private static Input kitchen(EstimateParams params, boolean wallsFromPrompt, boolean styleHasKitchenWalls) {
        Input base = input(DesignRoomType.KITCHEN, kitchenGeometry(), params, List.of(wallTile(wallsFromPrompt)));
        return new Input(
                base.roomType(),
                base.geometry(),
                base.params(),
                base.materials(),
                styleHasKitchenWalls ? paint() : null,
                base.apronHeightM(),
                base.recipes(),
                base.items(),
                base.parserPrices(),
                base.materialsCoef(),
                base.worksCoef(),
                base.reservePct(),
                base.accuracyPct(),
                base.now(),
                base.parserMaxAge());
    }

    @Test
    void kitchenApron_styleMaterialOnTheApron_restOfWallsInTheStyleWallMaterial() {
        Result r = EstimateCalculator.calculate(kitchen(defaultParams(RoomCondition.READY), false, true));

        List<Line> walls = r.lines().stream()
                .filter(l -> l.category() == DesignMaterialCategory.WALLS)
                .toList();
        assertEquals(
                List.of("MAT_PORCELAIN", "MAT_TILE_GLUE", "WORK_WALL_TILE", "MAT_PAINT", "MAT_PRIMER", "WORK_PAINT"),
                walls.stream().map(Line::itemCode).toList());
        assertEquals(bd("1.98"), walls.get(0).quantity(), "apron: 3.00 m * 0.6 = 1.8 m2, +10%");
        assertEquals(bd("1.80"), walls.get(2).quantity());
        assertEquals("WALLS_TILE_PORCELAIN_GREY", walls.get(0).designMaterialCode());
        assertEquals(bd("25.25"), walls.get(3).quantity(), "the rest: 25.85 - 1.8 = 24.05, +5%");
        assertEquals(bd("24.05"), walls.get(5).quantity());
        assertEquals("WALLS_PAINT_WHITE", walls.get(3).designMaterialCode());
    }

    @Test
    void kitchenApron_lengthFromTheParameter_andCappedByTheWalls() {
        EstimateParams custom = new EstimateParams(
                EstimateTier.STANDARD, "Алматы", RoomCondition.READY, 1, 1, bd("1.0"), List.of(), true, true);
        EstimateParams huge = new EstimateParams(
                EstimateTier.STANDARD, "Алматы", RoomCondition.READY, 1, 1, bd("50.0"), List.of(), true, true);

        Result shortApron = EstimateCalculator.calculate(kitchen(custom, false, true));
        Result wholeWalls = EstimateCalculator.calculate(kitchen(huge, false, true));

        assertEquals(bd("0.66"), line(shortApron, "MAT_PORCELAIN").quantity(), "1.0 * 0.6 * 1.1");
        assertTrue(wholeWalls.lines().stream().noneMatch(l -> l.itemCode().equals("MAT_PAINT")), "nothing is left");
    }

    @Test
    void kitchenWallsFromThePrompt_areOneMaterialOnTheWholeArea() {
        Result r = EstimateCalculator.calculate(kitchen(defaultParams(RoomCondition.READY), true, true));

        List<Line> walls = r.lines().stream()
                .filter(l -> l.category() == DesignMaterialCategory.WALLS)
                .toList();
        assertEquals(3, walls.size());
        assertEquals(bd("28.44"), walls.get(0).quantity(), "25.85 * 1.1");
        assertTrue(walls.stream().allMatch(Line::fromPrompt));
    }

    @Test
    void kitchenWithoutOwnKitchenWallsRowInTheStyle_isOneMaterialOnTheWholeArea() {
        Result r = EstimateCalculator.calculate(kitchen(defaultParams(RoomCondition.READY), false, false));

        List<Line> walls = r.lines().stream()
                .filter(l -> l.category() == DesignMaterialCategory.WALLS)
                .toList();
        assertEquals(3, walls.size());
        assertEquals(bd("28.44"), walls.get(0).quantity());
        assertTrue(walls.stream().noneMatch(Line::fromPrompt));
    }

    // ── snapshot ─────────────────────────────────────────────────────────────────────────

    @Test
    void snapshot_livingRoomNewBuilding() {
        Result r = EstimateCalculator.calculate(
                living(defaultParams(RoomCondition.NEW_BUILDING), laminate(), paint(), spots()));

        assertEquals(260_951L, r.totals().materials());
        assertEquals(215_685L, r.totals().works());
        assertEquals(47_664L, r.totals().reserve());
        assertEquals(524_300L, r.totals().grand());
        assertEquals(450_000L, r.totals().rangeFrom());
        assertEquals(600_000L, r.totals().rangeTo());
        assertEquals(72_177L, line(r, "MAT_PAINT").total());
        assertEquals(2_684L, line(r, "MAT_PRIMER").total());
        assertEquals(COLLECTED, r.pricesCollectedAt());
        List<CategorySummary> categories = EstimateCalculator.summarize(r.lines(), livingGeometry());
        assertEquals(151_090L, categories.get(0).materialsTotal());
        assertEquals(7_646L, categories.get(0).materialsPerUnit());
        assertEquals(6_000L, categories.get(0).worksPerUnit());
        assertEquals(1_673L, categories.get(1).materialsPerUnit());
        assertEquals(1_500L, categories.get(1).worksPerUnit());
    }
}
