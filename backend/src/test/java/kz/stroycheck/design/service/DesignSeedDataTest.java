package kz.stroycheck.design.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignRoomType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Checks the seed of V25 without a database: the rules of TZ-9, p. 4.4 hold for the SQL file itself. */
class DesignSeedDataTest {

    private static String sql;

    private static final Set<String> STYLES = Set.of("MODERN", "SCANDI", "LOFT", "MINIMAL", "NEOCLASSIC", "JAPANDI");
    private static final Pattern MATERIAL = Pattern.compile(
            "^\\s*\\('(\\w+)', '(\\w+)', '((?:[^']|'')*)', '((?:[^']|'')*)', '(\\w+)'\\)[,;]\\s*$", Pattern.MULTILINE);
    private static final Pattern STYLE_MATERIAL =
            Pattern.compile("^\\s*\\('(\\w+)', '(\\w+)', (NULL|'\\w+'), '(\\w+)'\\)[,;]\\s*$", Pattern.MULTILINE);
    private static final Pattern STYLE = Pattern.compile(
            "^\\s*\\('(\\w+)', '(?:[^']|'')*', '((?:[^']|'')*)', '((?:[^']|'')*)', '([^']*)', (\\d+)\\)[,;]\\s*$",
            Pattern.MULTILINE);

    @BeforeAll
    static void load() throws IOException {
        try (InputStream in = new ClassPathResource("db/migration/V25__design_generation.sql").getInputStream()) {
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Map<String, String[]> materials() {
        Map<String, String[]> result = new HashMap<>();
        Matcher m = MATERIAL.matcher(sql);
        while (m.find()) {
            result.put(m.group(1), new String[] {m.group(2), m.group(3), m.group(4), m.group(5)});
        }
        return result;
    }

    @Test
    void catalog_hasRoughlyFortyToSixtyMaterials_ofKnownCategoriesAndUnits() {
        Map<String, String[]> materials = materials();

        assertTrue(materials.size() >= 40 && materials.size() <= 60, "materials: " + materials.size());
        Set<String> categories = new HashSet<>();
        for (DesignMaterialCategory c : DesignMaterialCategory.values()) {
            categories.add(c.name());
        }
        materials.forEach((code, v) -> {
            assertTrue(categories.contains(v[0]), code + ": category " + v[0]);
            assertTrue(Set.of("M2", "M", "PCS").contains(v[3]), code + ": unit " + v[3]);
            assertFalse(v[1].isBlank(), code + ": name_ru");
            assertTrue(v[2].length() > 10 && v[2].length() <= 500, code + ": prompt_en length");
            assertTrue(code.startsWith(v[0] + "_"), code + " must start with its category");
        });
        for (String category : categories) {
            assertTrue(
                    materials.values().stream()
                                    .filter(v -> v[0].equals(category))
                                    .count()
                            >= 5,
                    "too few materials in " + category);
        }
    }

    @Test
    void sixStylesWithPreviewImagesBySortOrder() {
        Matcher m = STYLE.matcher(sql);
        Set<String> codes = new HashSet<>();
        Set<String> orders = new HashSet<>();
        while (m.find()) {
            codes.add(m.group(1));
            assertEquals("/design-styles/" + m.group(1) + ".jpg", m.group(4));
            assertTrue(m.group(2).length() <= 500 && m.group(3).length() <= 500);
            orders.add(m.group(5));
        }
        assertEquals(STYLES, codes);
        assertEquals(6, orders.size());
    }

    @Test
    void everyStyle_hasADefaultRowForEveryCategory() {
        Map<String, Set<String>> defaults = new HashMap<>();
        Matcher m = STYLE_MATERIAL.matcher(sql);
        while (m.find()) {
            if (m.group(3).equals("NULL")) {
                defaults.computeIfAbsent(m.group(1), k -> new HashSet<>()).add(m.group(2));
            }
        }
        assertEquals(STYLES, defaults.keySet());
        Set<String> all = new HashSet<>();
        for (DesignMaterialCategory c : DesignMaterialCategory.values()) {
            all.add(c.name());
        }
        STYLES.forEach(style -> assertEquals(all, defaults.get(style), style + " lacks default categories"));
    }

    @Test
    void styleMaterials_referenceExistingMaterialsOfTheSameCategory_andKnownRooms() {
        Map<String, String[]> materials = materials();
        Set<String> rooms = new HashSet<>();
        for (DesignRoomType r : DesignRoomType.values()) {
            rooms.add("'" + r.name() + "'");
        }
        Set<String> uniqueness = new HashSet<>();
        Matcher m = STYLE_MATERIAL.matcher(sql);
        int rows = 0;
        while (m.find()) {
            rows++;
            String material = m.group(4);
            assertTrue(materials.containsKey(material), "unknown material " + material);
            assertEquals(m.group(2), materials.get(material)[0], material + " is in another category");
            assertTrue(m.group(3).equals("NULL") || rooms.contains(m.group(3)), "room " + m.group(3));
            assertTrue(uniqueness.add(m.group(1) + m.group(2) + m.group(3)), "duplicate row " + m.group());
        }
        assertTrue(rows >= 6 * 5);
    }

    @Test
    void bathroomAndKitchen_haveTileOrPorcelainOnFloorAndWalls() {
        Map<String, String[]> materials = materials();
        Matcher m = STYLE_MATERIAL.matcher(sql);
        int checked = 0;
        while (m.find()) {
            String room = m.group(3);
            if (room.equals("'BATHROOM'") || room.equals("'KITCHEN'")) {
                String prompt = materials.get(m.group(4))[2].toLowerCase();
                assertTrue(
                        prompt.contains("tile") || prompt.contains("porcelain"),
                        m.group(1) + " " + room + " " + m.group(2) + ": " + prompt);
                checked++;
            }
        }
        assertEquals(6 * 4, checked, "every style overrides floor and walls of bathroom and kitchen");
    }
}
