package kz.stroycheck.design.estimate.service;

import static kz.stroycheck.design.estimate.service.EstimateFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignQtyBasis;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimateRecipe;
import kz.stroycheck.design.estimate.entity.EstimateTier;
import kz.stroycheck.design.estimate.entity.RoomCondition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Checks the seed of V26 without a database: the rules of TZ-10, p. 4.6 hold for the SQL file itself. */
class EstimateSeedDataTest {

    private static final Pattern MATERIAL_CODE = Pattern.compile(
            "^\\s*\\('(\\w+)', '\\w+', '(?:[^']|'')*', '(?:[^']|'')*', '\\w+'\\)[,;]\\s*$", Pattern.MULTILINE);
    private static final Pattern ITEM = Pattern.compile(
            "^\\s*\\('(\\w+)', '(MATERIAL|WORK)', '((?:[^']|'')*)', '(\\w+)', (NULL|'\\w+'), (NULL|\\d+)\\)[,;]\\s*$",
            Pattern.MULTILINE);
    private static final Pattern RECIPE = Pattern.compile(
            "^\\s*\\(ARRAY\\[([^\\]]+)\\], (NULL|'\\w+'), '(\\w+)', ([\\d.]+), ([\\d.]+), (\\d+)\\)[,;]\\s*$",
            Pattern.MULTILINE);
    private static final Pattern PREP = Pattern.compile(
            "^\\s*\\('(FLOOR|WALLS|CEILING)', '(\\w+)', '(\\w+)', ([\\d.]+), ([\\d.]+), (\\d+)\\)[,;]\\s*$",
            Pattern.MULTILINE);
    private static final Pattern REGION =
            Pattern.compile("^\\s*\\('([^']+)', ([\\d.]+), ([\\d.]+)\\)[,;]\\s*$", Pattern.MULTILINE);
    private static final Pattern PARSER_PRICE =
            Pattern.compile("^\\s*\\('(\\w+)', ([\\d.]+), ([\\d.]+), ([\\d.]+), (\\d+), (\\d+), '", Pattern.MULTILINE);

    private static String v26;
    private static String v25;

    @BeforeAll
    static void load() throws IOException {
        v26 = read("db/migration/V26__design_estimate.sql");
        v25 = read("db/migration/V25__design_generation.sql");
    }

    private static String read(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private record SeedItem(String code, String kind, String unit, String parserCategory, Long manualPrice) {}

    private record SeedRecipe(
            List<String> materials,
            String roomType,
            String item,
            BigDecimal consumption,
            BigDecimal waste,
            int order) {}

    private static Map<String, SeedItem> items() {
        Map<String, SeedItem> result = new LinkedHashMap<>();
        Matcher m = ITEM.matcher(v26);
        while (m.find()) {
            result.put(
                    m.group(1),
                    new SeedItem(
                            m.group(1),
                            m.group(2),
                            m.group(4),
                            m.group(5).equals("NULL") ? null : m.group(5).replace("'", ""),
                            m.group(6).equals("NULL") ? null : Long.parseLong(m.group(6))));
        }
        return result;
    }

    private static List<SeedRecipe> recipes() {
        List<SeedRecipe> result = new ArrayList<>();
        Matcher m = RECIPE.matcher(v26);
        while (m.find()) {
            List<String> materials = new ArrayList<>();
            Matcher codes = Pattern.compile("'(\\w+)'").matcher(m.group(1));
            while (codes.find()) {
                materials.add(codes.group(1));
            }
            result.add(new SeedRecipe(
                    materials,
                    m.group(2).equals("NULL") ? null : m.group(2).replace("'", ""),
                    m.group(3),
                    new BigDecimal(m.group(4)),
                    new BigDecimal(m.group(5)),
                    Integer.parseInt(m.group(6))));
        }
        return result;
    }

    private static Set<String> catalogCodes() {
        Set<String> codes = new HashSet<>();
        Matcher m = Pattern.compile(
                        "^\\s*\\('((?:FLOOR|WALLS|CEILING|BASEBOARD|LIGHTING)_\\w+)', '(?:FLOOR|WALLS|CEILING|BASEBOARD|LIGHTING)', '",
                        Pattern.MULTILINE)
                .matcher(v25);
        while (m.find()) {
            codes.add(m.group(1));
        }
        return codes;
    }

    @Test
    void seedIsParsed() {
        assertEquals(4 + 70, items().size(), "4 parser items and 70 with a manual price");
        assertFalse(recipes().isEmpty());
        assertEquals(49, catalogCodes().size(), "the catalog of V25");
    }

    @Test
    void contentRule_everyCatalogMaterialHasARecipeWithAPricedItem() {
        Map<String, SeedItem> items = items();
        List<SeedRecipe> recipes = recipes();
        for (String code : catalogCodes()) {
            List<SeedRecipe> own = recipes.stream()
                    .filter(r -> r.materials().contains(code) && r.roomType() == null)
                    .toList();
            assertFalse(own.isEmpty(), code + " has no recipe for any room");
            assertTrue(
                    own.stream().anyMatch(r -> {
                        SeedItem item = items.get(r.item());
                        return item != null && (item.parserCategory() != null || item.manualPrice() != null);
                    }),
                    code + " has no priced item");
        }
    }

    @Test
    void recipes_referToKnownMaterialsAndItems_andOrderIsUniquePerMaterial() {
        Map<String, SeedItem> items = items();
        Set<String> catalog = catalogCodes();
        Map<String, Set<Integer>> orders = new HashMap<>();
        for (SeedRecipe r : recipes()) {
            assertTrue(items.containsKey(r.item()), "unknown item " + r.item());
            assertTrue(r.consumption().signum() > 0);
            assertTrue(r.waste().compareTo(BigDecimal.valueOf(50)) <= 0);
            for (String material : r.materials()) {
                assertTrue(catalog.contains(material), "unknown material " + material);
                assertTrue(
                        orders.computeIfAbsent(material, k -> new HashSet<>()).add(r.order()),
                        material + " order " + r.order());
            }
            if (r.roomType() != null) {
                assertDoesNotThrow(() -> DesignRoomType.valueOf(r.roomType()));
            }
        }
        Matcher prep = PREP.matcher(v26);
        int count = 0;
        while (prep.find()) {
            count++;
            assertTrue(items.containsKey(prep.group(3)), "unknown item " + prep.group(3));
            assertDoesNotThrow(() -> DesignMaterialCategory.valueOf(prep.group(1)));
            assertDoesNotThrow(() -> RoomCondition.valueOf(prep.group(2)));
        }
        assertEquals(10, count);
    }

    @Test
    void everyWorkHasAManualPrice_andKindFollowsTheCode() {
        for (SeedItem item : items().values()) {
            if (item.code().startsWith("WORK_")) {
                assertEquals("WORK", item.kind(), item.code());
                assertNotNull(item.manualPrice(), item.code() + " has no manual price");
                assertNull(item.parserCategory(), item.code());
            } else {
                assertEquals("MATERIAL", item.kind(), item.code());
            }
            assertTrue(Set.of("M2", "M", "PCS", "L", "KG").contains(item.unit()), item.code());
        }
    }

    @Test
    void parserItems_haveASeededPrice() {
        Set<String> seeded = new HashSet<>();
        Matcher m = PARSER_PRICE.matcher(v26);
        while (m.find()) {
            seeded.add(m.group(1));
            assertTrue(new BigDecimal(m.group(3)).compareTo(new BigDecimal(m.group(2))) <= 0);
            assertTrue(new BigDecimal(m.group(2)).compareTo(new BigDecimal(m.group(4))) <= 0);
        }
        assertEquals(Set.of("laminate", "paint", "porcelain_tile", "wallpaper"), seeded);
        for (SeedItem item : items().values()) {
            if (item.parserCategory() != null) {
                assertTrue(seeded.contains(item.parserCategory()), item.code());
                assertNull(item.manualPrice(), item.code() + ": the parser price is the only one");
            }
        }
    }

    @Test
    void everyCityOfThePwa_isInTheRegions_andTheCoefficientsAreInRange() throws IOException {
        Path cities = Path.of("..", "pwa", "src", "utils", "cities.ts");
        assumeTrue(Files.exists(cities), "the pwa sources are not next to the backend");
        Matcher list = Pattern.compile("CITIES\\s*=\\s*\\[([^\\]]+)\\]").matcher(Files.readString(cities));
        assertTrue(list.find());
        Matcher city = Pattern.compile("'([^']+)'").matcher(list.group(1));
        List<String> expected = new ArrayList<>();
        while (city.find()) {
            expected.add(city.group(1));
        }
        assertEquals(12, expected.size());

        Map<String, BigDecimal[]> regions = new HashMap<>();
        Matcher m = REGION.matcher(v26);
        while (m.find()) {
            regions.put(m.group(1), new BigDecimal[] {new BigDecimal(m.group(2)), new BigDecimal(m.group(3))});
        }
        assertTrue(
                regions.keySet().containsAll(expected),
                "missing: "
                        + expected.stream().filter(c -> !regions.containsKey(c)).toList());
        assertTrue(regions.containsKey("*"), "the row for the other cities");
        regions.forEach((name, coefs) -> {
            for (BigDecimal coef : coefs) {
                assertTrue(
                        coef.compareTo(new BigDecimal("0.50")) >= 0 && coef.compareTo(new BigDecimal("2.00")) <= 0,
                        name);
            }
        });
        assertEquals(0, new BigDecimal("1.00").compareTo(regions.get("Алматы")[0]));
    }

    @Test
    void qtyBasis_isSeededForEveryCategory_andForEveryLighting() {
        for (String basis : List.of("FLOOR_AREA", "WALL_AREA", "CEILING_AREA", "BASEBOARD_LENGTH")) {
            assertDoesNotThrow(() -> DesignQtyBasis.valueOf(basis));
            assertTrue(v26.contains("SET qty_basis = '" + basis + "' WHERE category"), basis);
        }
        for (String code : catalogCodes()) {
            if (code.startsWith("LIGHTING_")) {
                assertTrue(v26.contains("WHERE code = '" + code + "'"), code + " has no qty rule");
            }
        }
    }

    @Test
    void laminateExample_fromTheSeedValues() {
        Map<String, EstimateItem> items = new HashMap<>();
        items().values()
                .forEach(i -> items.put(
                        i.code(),
                        item(
                                i.code(),
                                EstimateItemKind.valueOf(i.kind()),
                                i.unit(),
                                i.parserCategory(),
                                i.manualPrice())));
        List<EstimateRecipe> recipes = new ArrayList<>();
        for (SeedRecipe r : recipes()) {
            for (String material : r.materials()) {
                recipes.add(recipe(
                        material,
                        r.roomType() == null ? null : DesignRoomType.valueOf(r.roomType()),
                        r.item(),
                        r.consumption().toPlainString(),
                        r.waste().intValue(),
                        r.order()));
            }
        }
        Map<String, EstimateParserPrice> prices =
                Map.of("laminate", parserPrice("laminate", "5330.01", "4390.00", "12020.02", 5, 101, COLLECTED));
        EstimateCalculator.Input in = new EstimateCalculator.Input(
                DesignRoomType.LIVING,
                livingGeometry(),
                defaultParams(RoomCondition.READY),
                List.of(laminate()),
                null,
                bd("0.6"),
                recipes,
                items,
                prices,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.TEN,
                BigDecimal.valueOf(15),
                NOW,
                Duration.ofDays(90));

        EstimateCalculator.Result r = EstimateCalculator.calculate(in);

        assertEquals(
                List.of(113_742L, 12_450L, 49_400L),
                r.lines().stream().map(EstimateCalculator.Line::total).toList());
        EstimateCalculator.CategorySummary floor =
                EstimateCalculator.summarize(r.lines(), livingGeometry()).get(0);
        assertEquals(6_386L, floor.materialsPerUnit());
        assertEquals(2_500L, floor.worksPerUnit());
        assertEquals(EstimateTier.STANDARD, in.params().tier());
    }
}
