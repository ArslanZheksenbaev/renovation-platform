package kz.stroycheck.design.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DesignStyleServiceTest {

    @Mock
    private DesignStyleRepository styleRepository;

    @Mock
    private DesignMaterialRepository materialRepository;

    @Mock
    private DesignStyleMaterialRepository styleMaterialRepository;

    @InjectMocks
    private DesignStyleService service;

    private static DesignMaterial material(String code, DesignMaterialCategory category, boolean active) {
        return DesignMaterial.builder()
                .code(code)
                .category(category)
                .nameRu("name " + code)
                .promptEn("prompt " + code)
                .unit("M2")
                .active(active)
                .build();
    }

    private static DesignStyleMaterial row(
            String style, DesignMaterialCategory category, DesignRoomType room, String code) {
        return DesignStyleMaterial.builder()
                .styleCode(style)
                .category(category)
                .roomType(room)
                .materialCode(code)
                .build();
    }

    private List<DesignStyleMaterial> scandiRows() {
        return List.of(
                row("SCANDI", DesignMaterialCategory.FLOOR, null, "FLOOR_OAK"),
                row("SCANDI", DesignMaterialCategory.WALLS, null, "WALLS_PAINT"),
                row("SCANDI", DesignMaterialCategory.FLOOR, DesignRoomType.BATHROOM, "FLOOR_TILE"),
                row("SCANDI", DesignMaterialCategory.WALLS, DesignRoomType.BATHROOM, "WALLS_TILE"));
    }

    private void stubCatalog() {
        when(materialRepository.findAll())
                .thenReturn(List.of(
                        material("FLOOR_OAK", DesignMaterialCategory.FLOOR, true),
                        material("WALLS_PAINT", DesignMaterialCategory.WALLS, true),
                        material("FLOOR_TILE", DesignMaterialCategory.FLOOR, true),
                        material("WALLS_TILE", DesignMaterialCategory.WALLS, true)));
    }

    @Test
    void roomWithOverride_usesTheOverride() {
        stubCatalog();
        when(styleMaterialRepository.findByStyleCode("SCANDI")).thenReturn(scandiRows());

        Map<DesignMaterialCategory, DesignMaterial> result =
                service.resolveMaterials("SCANDI", DesignRoomType.BATHROOM);

        assertEquals("FLOOR_TILE", result.get(DesignMaterialCategory.FLOOR).getCode());
        assertEquals("WALLS_TILE", result.get(DesignMaterialCategory.WALLS).getCode());
    }

    @Test
    void roomWithoutOverride_fallsBackToTheDefaultRow() {
        stubCatalog();
        when(styleMaterialRepository.findByStyleCode("SCANDI")).thenReturn(scandiRows());

        Map<DesignMaterialCategory, DesignMaterial> result = service.resolveMaterials("SCANDI", DesignRoomType.LIVING);

        assertEquals("FLOOR_OAK", result.get(DesignMaterialCategory.FLOOR).getCode());
        assertEquals("WALLS_PAINT", result.get(DesignMaterialCategory.WALLS).getCode());
    }

    @Test
    void overrideOnOneCategory_keepsTheDefaultOfTheOthers() {
        stubCatalog();
        when(styleMaterialRepository.findByStyleCode("SCANDI"))
                .thenReturn(List.of(
                        row("SCANDI", DesignMaterialCategory.FLOOR, null, "FLOOR_OAK"),
                        row("SCANDI", DesignMaterialCategory.WALLS, null, "WALLS_PAINT"),
                        row("SCANDI", DesignMaterialCategory.FLOOR, DesignRoomType.KITCHEN, "FLOOR_TILE")));

        Map<DesignMaterialCategory, DesignMaterial> result = service.resolveMaterials("SCANDI", DesignRoomType.KITCHEN);

        assertEquals("FLOOR_TILE", result.get(DesignMaterialCategory.FLOOR).getCode());
        assertEquals("WALLS_PAINT", result.get(DesignMaterialCategory.WALLS).getCode());
    }

    @Test
    void pick_withoutRoomTypeReturnsOnlyDefaults() {
        Map<DesignMaterialCategory, String> defaults = DesignStyleService.pick(scandiRows(), null);

        assertEquals("FLOOR_OAK", defaults.get(DesignMaterialCategory.FLOOR));
        assertEquals("WALLS_PAINT", defaults.get(DesignMaterialCategory.WALLS));
    }

    @Test
    void inactiveStyle_isDesign004() {
        when(styleRepository.findById("OLD"))
                .thenReturn(Optional.of(DesignStyle.builder()
                        .code("OLD")
                        .nameRu("Old")
                        .descriptionRu("d")
                        .promptEn("p")
                        .active(false)
                        .build()));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.requireActiveStyle("OLD"));

        assertEquals(ErrorCode.DESIGN_STYLE_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void unknownOrNullStyle_isDesign004() {
        when(styleRepository.findById("NOPE")).thenReturn(Optional.empty());
        when(styleRepository.findById("")).thenReturn(Optional.empty());

        assertEquals(
                ErrorCode.DESIGN_STYLE_NOT_FOUND,
                assertThrows(BusinessException.class, () -> service.requireActiveStyle("NOPE"))
                        .getErrorCode());
        assertEquals(
                ErrorCode.DESIGN_STYLE_NOT_FOUND,
                assertThrows(BusinessException.class, () -> service.requireActiveStyle(null))
                        .getErrorCode());
    }

    @Test
    void listActiveStyles_cardsShowTheDefaultMaterialsOnly() {
        stubCatalog();
        DesignStyle style = DesignStyle.builder()
                .code("SCANDI")
                .nameRu("Скандинавский")
                .descriptionRu("d")
                .promptEn("p")
                .previewImage("/design-styles/SCANDI.jpg")
                .build();
        when(styleRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(List.of(style));
        when(styleMaterialRepository.findByStyleCodeIn(List.of("SCANDI"))).thenReturn(scandiRows());

        List<DesignStyleDto> styles = service.listActiveStyles();

        assertEquals(1, styles.size());
        assertEquals("/design-styles/SCANDI.jpg", styles.get(0).previewImage());
        assertEquals(2, styles.get(0).materials().size());
        assertEquals("FLOOR_OAK", styles.get(0).materials().get(0).code());
        assertEquals("Пол", styles.get(0).materials().get(0).categoryName());
    }

    @Test
    void activeCatalog_onlyActiveMaterialsSortedByCode() {
        when(materialRepository.findByActiveTrue())
                .thenReturn(List.of(
                        material("FLOOR_B", DesignMaterialCategory.FLOOR, true),
                        material("FLOOR_A", DesignMaterialCategory.FLOOR, true)));

        Map<DesignMaterialCategory, List<DesignMaterial>> catalog = service.activeCatalog();

        assertEquals("FLOOR_A", catalog.get(DesignMaterialCategory.FLOOR).get(0).getCode());
        assertTrue(catalog.get(DesignMaterialCategory.WALLS).isEmpty());
    }
}
