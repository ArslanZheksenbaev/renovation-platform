package kz.stroycheck.design.service;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.design.dto.DesignMaterialDto;
import kz.stroycheck.design.dto.DesignStyleDto;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyle;
import kz.stroycheck.design.entity.DesignStyleMaterial;
import kz.stroycheck.design.repository.DesignMaterialRepository;
import kz.stroycheck.design.repository.DesignStyleMaterialRepository;
import kz.stroycheck.design.repository.DesignStyleRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Styles, the material catalog and the default materials of a style for a room type (TZ-9, p. 4.4). */
@Service
@RequiredArgsConstructor
public class DesignStyleService {

    private final DesignStyleRepository styleRepository;
    private final DesignMaterialRepository materialRepository;
    private final DesignStyleMaterialRepository styleMaterialRepository;

    /** Active styles by sort order; the materials are the defaults (room type NULL) for the style card. */
    @Transactional(readOnly = true)
    public List<DesignStyleDto> listActiveStyles() {
        List<DesignStyle> styles = styleRepository.findByActiveTrueOrderBySortOrderAsc();
        if (styles.isEmpty()) {
            return List.of();
        }
        Map<String, DesignMaterial> catalog = materialsByCode();
        Map<String, List<DesignStyleMaterial>> rows =
                styleMaterialRepository
                        .findByStyleCodeIn(
                                styles.stream().map(DesignStyle::getCode).toList())
                        .stream()
                        .collect(Collectors.groupingBy(DesignStyleMaterial::getStyleCode));
        return styles.stream()
                .map(style -> new DesignStyleDto(
                        style.getCode(),
                        style.getNameRu(),
                        style.getDescriptionRu(),
                        style.getPreviewImage(),
                        toDtos(pick(rows.getOrDefault(style.getCode(), List.of()), null), catalog)))
                .toList();
    }

    /** The active style or DESIGN_004. */
    @Transactional(readOnly = true)
    public DesignStyle requireActiveStyle(String code) {
        return styleRepository
                .findById(code == null ? "" : code)
                .filter(DesignStyle::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.DESIGN_STYLE_NOT_FOUND));
    }

    /** A style regardless of its activity (an old generation may use a retired style). */
    @Transactional(readOnly = true)
    public DesignStyle getStyle(String code) {
        return styleRepository
                .findById(code)
                .orElseThrow(() -> new IllegalStateException("Design style not found: " + code));
    }

    @Transactional(readOnly = true)
    public Map<String, String> styleNames() {
        return styleRepository.findAll().stream()
                .collect(Collectors.toMap(DesignStyle::getCode, DesignStyle::getNameRu));
    }

    /** Materials of the style for the room type: the room row if there is one, else the NULL row, per category. */
    @Transactional(readOnly = true)
    public Map<DesignMaterialCategory, DesignMaterial> resolveMaterials(String styleCode, DesignRoomType roomType) {
        Map<String, DesignMaterial> catalog = materialsByCode();
        Map<DesignMaterialCategory, DesignMaterial> result = new EnumMap<>(DesignMaterialCategory.class);
        pick(styleMaterialRepository.findByStyleCode(styleCode), roomType).forEach((category, code) -> {
            DesignMaterial material = catalog.get(code);
            if (material != null) {
                result.put(category, material);
            }
        });
        return result;
    }

    /**
     * Material code per category: a row of the room type wins, otherwise the row without room type.
     * {@code roomType == null} returns the defaults only.
     */
    static Map<DesignMaterialCategory, String> pick(List<DesignStyleMaterial> rows, DesignRoomType roomType) {
        Map<DesignMaterialCategory, String> result = new EnumMap<>(DesignMaterialCategory.class);
        for (DesignStyleMaterial row : rows) {
            if (row.getRoomType() == null) {
                result.putIfAbsent(row.getCategory(), row.getMaterialCode());
            }
        }
        if (roomType != null) {
            for (DesignStyleMaterial row : rows) {
                if (row.getRoomType() == roomType) {
                    result.put(row.getCategory(), row.getMaterialCode());
                }
            }
        }
        return result;
    }

    /** Active materials of the catalog by category, in a stable order (the LLM prefix must not change). */
    @Transactional(readOnly = true)
    public Map<DesignMaterialCategory, List<DesignMaterial>> activeCatalog() {
        Map<DesignMaterialCategory, List<DesignMaterial>> result = new EnumMap<>(DesignMaterialCategory.class);
        for (DesignMaterialCategory category : DesignMaterialCategory.values()) {
            result.put(category, List.of());
        }
        materialRepository.findByActiveTrue().stream()
                .sorted(java.util.Comparator.comparing(DesignMaterial::getCode))
                .forEach(m -> {
                    List<DesignMaterial> list = new java.util.ArrayList<>(result.get(m.getCategory()));
                    list.add(m);
                    result.put(m.getCategory(), list);
                });
        return result;
    }

    /** All materials (also inactive ones: old generations keep them) by code. */
    @Transactional(readOnly = true)
    public Map<String, DesignMaterial> materialsByCode() {
        return materialRepository.findAll().stream()
                .collect(Collectors.toMap(
                        DesignMaterial::getCode, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private List<DesignMaterialDto> toDtos(
            Map<DesignMaterialCategory, String> codes, Map<String, DesignMaterial> catalog) {
        return codes.entrySet().stream()
                .filter(e -> catalog.containsKey(e.getValue()))
                .map(e -> new DesignMaterialDto(
                        e.getKey(),
                        e.getKey().getNameRu(),
                        e.getValue(),
                        catalog.get(e.getValue()).getNameRu()))
                .toList();
    }
}
