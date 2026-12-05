package kz.stroycheck.design.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyle;
import org.springframework.stereotype.Component;

/** Builds the final image prompt deterministically (TZ-9, p. 4.6). */
@Component
public class DesignPromptBuilder {

    /**
     * @param materials     final materials by category (style defaults with the user's replacements applied)
     * @param imagePromptEn what is not a finishing material (furniture, colors, decor, light); may be empty
     */
    public String build(
            DesignRoomType roomType,
            DesignStyle style,
            Map<DesignMaterialCategory, DesignMaterial> materials,
            String imagePromptEn) {
        List<String> lines = new ArrayList<>();
        lines.add("Redesign the " + roomType.getPromptName() + " in this photo in " + clean(style.getPromptEn())
                + " style.");
        lines.add("Keep the room geometry exactly as in the photo: walls, windows, doors, ceiling height,");
        lines.add("camera position and perspective must not change.");

        String surfaces = join(
                part("Floor", materials.get(DesignMaterialCategory.FLOOR)),
                part("Walls", materials.get(DesignMaterialCategory.WALLS)),
                part("Ceiling", materials.get(DesignMaterialCategory.CEILING)));
        if (!surfaces.isEmpty()) {
            lines.add(surfaces);
        }
        String details = join(
                part("Baseboards", materials.get(DesignMaterialCategory.BASEBOARD)),
                part("Lighting", materials.get(DesignMaterialCategory.LIGHTING)));
        if (!details.isEmpty()) {
            lines.add(details);
        }
        if (imagePromptEn != null && !imagePromptEn.isBlank()) {
            lines.add(imagePromptEn.replaceAll("\\s+", " ").trim());
        }
        lines.add("Photorealistic interior photograph, natural light, high detail.");
        return String.join("\n", lines);
    }

    private static String part(String label, DesignMaterial material) {
        return material == null ? null : label + ": " + clean(material.getPromptEn()) + ".";
    }

    private static String join(String... parts) {
        List<String> present = new ArrayList<>();
        for (String part : parts) {
            if (part != null) {
                present.add(part);
            }
        }
        return String.join(" ", present);
    }

    /** Removes the trailing period so that the template does not produce "..". */
    private static String clean(String text) {
        String trimmed = text.trim();
        while (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return trimmed;
    }
}
