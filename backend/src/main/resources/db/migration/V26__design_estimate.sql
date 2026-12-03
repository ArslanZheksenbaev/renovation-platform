-- TZ-10: estimate by the generated design: items, recipes, regions, parser prices, estimates

ALTER TABLE design_materials
    ADD COLUMN qty_basis VARCHAR(20) NOT NULL DEFAULT 'FLOOR_AREA',
    ADD COLUMN qty_rate  NUMERIC(6,3) NOT NULL DEFAULT 1 CHECK (qty_rate > 0);

CREATE TABLE estimate_items (
    code            VARCHAR(64) PRIMARY KEY,
    kind            VARCHAR(10) NOT NULL,
    name_ru         VARCHAR(255) NOT NULL,
    unit            VARCHAR(10) NOT NULL,
    parser_category VARCHAR(32),
    manual_price    BIGINT CHECK (manual_price >= 0),
    active          BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- plain id, no FK: the directory is seed data and must survive the removal of a user (TRUNCATE users CASCADE in tests)
    updated_by      UUID
);

CREATE TABLE estimate_price_imports (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id         VARCHAR(64) NOT NULL UNIQUE,
    parser_version VARCHAR(20),
    collected_at   TIMESTAMPTZ NOT NULL,
    imported_at    TIMESTAMPTZ NOT NULL,
    imported_by    UUID,
    summary        JSONB NOT NULL,
    meta           JSONB
);

CREATE TABLE estimate_parser_prices (
    parser_category VARCHAR(32) PRIMARY KEY,
    median          NUMERIC(12,2) NOT NULL,
    min             NUMERIC(12,2) NOT NULL,
    max             NUMERIC(12,2) NOT NULL,
    n_sources       INT NOT NULL,
    n_products      INT NOT NULL,
    per_site_median JSONB NOT NULL,
    run_id          VARCHAR(64) NOT NULL,
    collected_at    TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL
);

CREATE TABLE estimate_recipes (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    material_code  VARCHAR(64) REFERENCES design_materials(code),
    category       VARCHAR(20),
    room_type      VARCHAR(20),
    room_condition VARCHAR(20),
    item_code      VARCHAR(64) NOT NULL REFERENCES estimate_items(code),
    consumption    NUMERIC(10,4) NOT NULL CHECK (consumption > 0),
    waste_pct      NUMERIC(5,2) NOT NULL DEFAULT 0 CHECK (waste_pct >= 0 AND waste_pct <= 50),
    sort_order     INT NOT NULL DEFAULT 0,
    CHECK ((material_code IS NULL) <> (category IS NULL))
);

CREATE TABLE estimate_regions (
    city           VARCHAR(100) PRIMARY KEY,
    materials_coef NUMERIC(4,2) NOT NULL DEFAULT 1 CHECK (materials_coef BETWEEN 0.5 AND 2),
    works_coef     NUMERIC(4,2) NOT NULL DEFAULT 1 CHECK (works_coef BETWEEN 0.5 AND 2)
);

CREATE TABLE design_estimates (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    generation_id       UUID NOT NULL UNIQUE REFERENCES design_generations(id) ON DELETE CASCADE,
    user_id             UUID NOT NULL REFERENCES users(id),
    tier                VARCHAR(10) NOT NULL,
    city                VARCHAR(100) NOT NULL,
    room_condition      VARCHAR(20) NOT NULL,
    doors               SMALLINT NOT NULL,
    windows             SMALLINT NOT NULL,
    apron_length_m      NUMERIC(5,2),
    excluded_categories JSONB NOT NULL DEFAULT '[]',
    include_works       BOOLEAN NOT NULL,
    include_reserve     BOOLEAN NOT NULL,
    reserve_pct         NUMERIC(5,2) NOT NULL,
    materials_coef      NUMERIC(4,2) NOT NULL,
    works_coef          NUMERIC(4,2) NOT NULL,
    materials_total     BIGINT NOT NULL,
    works_total         BIGINT NOT NULL,
    reserve_total       BIGINT NOT NULL,
    grand_total         BIGINT NOT NULL,
    incomplete          BOOLEAN NOT NULL DEFAULT FALSE,
    prices_collected_at TIMESTAMPTZ,
    calculated_at       TIMESTAMPTZ NOT NULL,
    version             BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE design_estimate_lines (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    estimate_id          UUID NOT NULL REFERENCES design_estimates(id) ON DELETE CASCADE,
    category             VARCHAR(20) NOT NULL,
    kind                 VARCHAR(10) NOT NULL,
    prep                 BOOLEAN NOT NULL DEFAULT FALSE,
    from_prompt          BOOLEAN NOT NULL DEFAULT FALSE,
    design_material_code VARCHAR(64),
    item_code            VARCHAR(64) NOT NULL,
    name_ru              VARCHAR(255) NOT NULL,
    unit                 VARCHAR(10) NOT NULL,
    quantity             NUMERIC(12,2) NOT NULL,
    unit_price           BIGINT,
    total                BIGINT,
    price_source         VARCHAR(10) NOT NULL,
    price_shops          INT,
    price_products       INT,
    price_min            BIGINT,
    price_max            BIGINT,
    sort_order           INT NOT NULL
);
CREATE INDEX idx_design_estimate_lines_estimate ON design_estimate_lines(estimate_id, sort_order);

-- ---- seed: qty_basis / qty_rate of the catalog (TZ-10, appendix A.1) ----
UPDATE design_materials SET qty_basis = 'FLOOR_AREA' WHERE category = 'FLOOR';
UPDATE design_materials SET qty_basis = 'WALL_AREA' WHERE category = 'WALLS';
UPDATE design_materials SET qty_basis = 'CEILING_AREA' WHERE category = 'CEILING';
UPDATE design_materials SET qty_basis = 'BASEBOARD_LENGTH' WHERE category = 'BASEBOARD';
UPDATE design_materials SET qty_basis = 'FLOOR_AREA', qty_rate = 0.25 WHERE code = 'LIGHTING_TRACK_BLACK';
UPDATE design_materials SET qty_basis = 'FLOOR_AREA', qty_rate = 0.5 WHERE code = 'LIGHTING_SPOTS_RECESSED';
UPDATE design_materials SET qty_basis = 'FLOOR_AREA', qty_rate = 0.15 WHERE code = 'LIGHTING_PENDANT_MINIMAL';
UPDATE design_materials SET qty_basis = 'FLOOR_AREA', qty_rate = 0.1 WHERE code = 'LIGHTING_PAPER_PENDANT';
UPDATE design_materials SET qty_basis = 'FLOOR_AREA', qty_rate = 0.15 WHERE code = 'LIGHTING_INDUSTRIAL';
UPDATE design_materials SET qty_basis = 'ROOM', qty_rate = 1 WHERE code = 'LIGHTING_CHANDELIER_CRYSTAL';
UPDATE design_materials SET qty_basis = 'ROOM', qty_rate = 1 WHERE code = 'LIGHTING_PLAFOND_FLAT';
UPDATE design_materials SET qty_basis = 'PERIMETER', qty_rate = 1 WHERE code = 'LIGHTING_LED_STRIP';

-- ---- seed: estimate items (TZ-10, appendix A.2; manual_price is KZT per unit, Almaty, a guideline) ----
INSERT INTO estimate_items (code, kind, name_ru, unit, parser_category, manual_price) VALUES
    ('MAT_LAMINATE', 'MATERIAL', 'Ламинат', 'M2', 'laminate', NULL),
    ('MAT_PORCELAIN', 'MATERIAL', 'Керамогранит', 'M2', 'porcelain_tile', NULL),
    ('MAT_WALLPAPER', 'MATERIAL', 'Обои флизелиновые', 'M2', 'wallpaper', NULL),
    ('MAT_PAINT', 'MATERIAL', 'Краска интерьерная, 2 слоя', 'M2', 'paint', NULL),
    ('MAT_PARQUET_OAK', 'MATERIAL', 'Паркетная доска, дуб', 'M2', NULL, 14000),
    ('MAT_PARQUET_HERRINGBONE', 'MATERIAL', 'Паркет «ёлочка», дуб', 'M2', NULL, 22000),
    ('MAT_VINYL', 'MATERIAL', 'Кварцвинил SPC', 'M2', NULL, 7500),
    ('MAT_MICROCEMENT', 'MATERIAL', 'Наливной пол / микроцемент, материалы', 'M2', NULL, 9000),
    ('MAT_UNDERLAY', 'MATERIAL', 'Подложка', 'M2', NULL, 600),
    ('MAT_PARQUET_GLUE', 'MATERIAL', 'Клей для паркета', 'KG', NULL, 2500),
    ('MAT_TILE_GLUE', 'MATERIAL', 'Плиточный клей', 'KG', NULL, 120),
    ('MAT_GROUT', 'MATERIAL', 'Затирка', 'KG', NULL, 1200),
    ('MAT_PRIMER', 'MATERIAL', 'Грунтовка глубокого проникновения', 'L', NULL, 400),
    ('MAT_PUTTY_FINISH', 'MATERIAL', 'Шпаклёвка финишная', 'KG', NULL, 250),
    ('MAT_DECOR_PLASTER', 'MATERIAL', 'Декоративная штукатурка', 'KG', NULL, 1800),
    ('MAT_VENETIAN', 'MATERIAL', 'Венецианская штукатурка', 'KG', NULL, 4500),
    ('MAT_WALL_TILE', 'MATERIAL', 'Плитка настенная керамическая', 'M2', NULL, 6500),
    ('MAT_BRICK_TILE', 'MATERIAL', 'Кирпичная плитка', 'M2', NULL, 9000),
    ('MAT_WALL_PANELS', 'MATERIAL', 'Стеновые панели и молдинги', 'M2', NULL, 8000),
    ('MAT_WOOD_SLATS', 'MATERIAL', 'Деревянные рейки', 'M2', NULL, 18000),
    ('MAT_WALLPAPER_GLUE', 'MATERIAL', 'Клей для обоев', 'M2', NULL, 150),
    ('MAT_WATERPROOFING', 'MATERIAL', 'Гидроизоляция обмазочная', 'KG', NULL, 1000),
    ('MAT_SCREED', 'MATERIAL', 'Смесь для стяжки', 'KG', NULL, 60),
    ('MAT_PLASTER_GYPSUM', 'MATERIAL', 'Штукатурка гипсовая', 'KG', NULL, 110),
    ('MAT_GKL', 'MATERIAL', 'ГКЛ, профиль, крепёж', 'M2', NULL, 4500),
    ('MAT_CEILING_SLATS', 'MATERIAL', 'Реечный потолок, материалы', 'M2', NULL, 12000),
    ('MAT_CONCRETE_LOOK', 'MATERIAL', 'Декоративное покрытие под бетон', 'M2', NULL, 5000),
    ('MAT_CORNICE', 'MATERIAL', 'Карниз потолочный полиуретановый', 'M', NULL, 2500),
    ('MAT_BASEBOARD_MDF', 'MATERIAL', 'Плинтус МДФ', 'M', NULL, 1800),
    ('MAT_BASEBOARD_ALU', 'MATERIAL', 'Плинтус скрытый алюминиевый', 'M', NULL, 6500),
    ('MAT_BASEBOARD_PU', 'MATERIAL', 'Плинтус полиуретановый высокий', 'M', NULL, 3500),
    ('MAT_BASEBOARD_BLACK', 'MATERIAL', 'Плинтус чёрный матовый', 'M', NULL, 2000),
    ('MAT_TRACK_SPOT', 'MATERIAL', 'Трековый светильник с долей шинопровода', 'PCS', NULL, 9000),
    ('MAT_SPOT_RECESSED', 'MATERIAL', 'Точечный встраиваемый светильник', 'PCS', NULL, 3500),
    ('MAT_CHANDELIER_CRYSTAL', 'MATERIAL', 'Хрустальная люстра', 'PCS', NULL, 120000),
    ('MAT_PENDANT', 'MATERIAL', 'Подвесной светильник', 'PCS', NULL, 15000),
    ('MAT_PAPER_PENDANT', 'MATERIAL', 'Бумажный подвесной светильник', 'PCS', NULL, 12000),
    ('MAT_INDUSTRIAL_PENDANT', 'MATERIAL', 'Индустриальный подвесной светильник', 'PCS', NULL, 14000),
    ('MAT_PLAFOND', 'MATERIAL', 'Плоский потолочный светильник', 'PCS', NULL, 15000),
    ('MAT_LED_STRIP', 'MATERIAL', 'LED-лента с профилем и блоком питания', 'M', NULL, 3000),
    ('WORK_LAMINATE', 'WORK', 'Укладка ламината', 'M2', NULL, 2500),
    ('WORK_PARQUET', 'WORK', 'Укладка паркетной доски', 'M2', NULL, 4500),
    ('WORK_HERRINGBONE', 'WORK', 'Укладка паркета «ёлочкой»', 'M2', NULL, 7000),
    ('WORK_VINYL', 'WORK', 'Укладка кварцвинила', 'M2', NULL, 2500),
    ('WORK_PORCELAIN_FLOOR', 'WORK', 'Укладка керамогранита на пол', 'M2', NULL, 7000),
    ('WORK_MICROCEMENT', 'WORK', 'Устройство наливного пола / микроцемента', 'M2', NULL, 9000),
    ('WORK_WALL_TILE', 'WORK', 'Облицовка стен плиткой', 'M2', NULL, 8000),
    ('WORK_PUTTY', 'WORK', 'Шпаклёвка под покраску или обои', 'M2', NULL, 2000),
    ('WORK_PAINT', 'WORK', 'Покраска стен в 2 слоя', 'M2', NULL, 1500),
    ('WORK_CEILING_PAINT', 'WORK', 'Покраска потолка в 2 слоя', 'M2', NULL, 2000),
    ('WORK_WALLPAPER', 'WORK', 'Поклейка обоев', 'M2', NULL, 2000),
    ('WORK_DECOR_PLASTER', 'WORK', 'Нанесение декоративной штукатурки', 'M2', NULL, 6000),
    ('WORK_VENETIAN', 'WORK', 'Нанесение венецианской штукатурки', 'M2', NULL, 9000),
    ('WORK_BRICK_TILE', 'WORK', 'Облицовка кирпичной плиткой', 'M2', NULL, 6000),
    ('WORK_PANELS', 'WORK', 'Монтаж стеновых панелей и молдингов', 'M2', NULL, 5000),
    ('WORK_SLATS', 'WORK', 'Монтаж реек', 'M2', NULL, 7000),
    ('WORK_STRETCH_CEILING', 'WORK', 'Натяжной потолок под ключ', 'M2', NULL, 6500),
    ('WORK_GKL_CEILING', 'WORK', 'Потолок из ГКЛ многоуровневый', 'M2', NULL, 9000),
    ('WORK_CEILING_SLATS', 'WORK', 'Монтаж реечного потолка', 'M2', NULL, 6000),
    ('WORK_CORNICE', 'WORK', 'Монтаж потолочного карниза', 'M', NULL, 1500),
    ('WORK_BASEBOARD', 'WORK', 'Монтаж плинтуса', 'M', NULL, 1000),
    ('WORK_BASEBOARD_HIDDEN', 'WORK', 'Монтаж скрытого плинтуса', 'M', NULL, 3500),
    ('WORK_SPOT_INSTALL', 'WORK', 'Монтаж точечного или трекового светильника', 'PCS', NULL, 3000),
    ('WORK_PENDANT_INSTALL', 'WORK', 'Монтаж подвесного или потолочного светильника', 'PCS', NULL, 5000),
    ('WORK_CHANDELIER_INSTALL', 'WORK', 'Монтаж люстры', 'PCS', NULL, 8000),
    ('WORK_LED_STRIP', 'WORK', 'Монтаж LED-ленты', 'M', NULL, 2000),
    ('WORK_WATERPROOFING', 'WORK', 'Гидроизоляция пола', 'M2', NULL, 2000),
    ('WORK_SCREED', 'WORK', 'Стяжка пола', 'M2', NULL, 3500),
    ('WORK_PLASTER_WALLS', 'WORK', 'Штукатурка стен по маякам', 'M2', NULL, 3500),
    ('WORK_PLASTER_LOCAL', 'WORK', 'Локальное выравнивание стен', 'M2', NULL, 1500),
    ('WORK_DEMOLISH_FLOOR', 'WORK', 'Демонтаж напольного покрытия', 'M2', NULL, 1500),
    ('WORK_DEMOLISH_WALLS', 'WORK', 'Демонтаж отделки стен', 'M2', NULL, 1200),
    ('WORK_DEMOLISH_CEILING', 'WORK', 'Демонтаж отделки потолка', 'M2', NULL, 1000),
    ('WORK_DEBRIS', 'WORK', 'Вывоз строительного мусора', 'M2', NULL, 500);

-- ---- seed: recipes of catalog materials (TZ-10, appendix A.3); one row per group of materials, unnest() expands it ----
INSERT INTO estimate_recipes (material_code, room_type, item_code, consumption, waste_pct, sort_order)
SELECT unnest(codes), room_type, item_code, consumption, waste_pct, sort_order
FROM (VALUES
    (ARRAY['FLOOR_LAMINATE_GREY', 'FLOOR_LAMINATE_WALNUT'], NULL, 'MAT_LAMINATE', 1, 8, 1),
    (ARRAY['FLOOR_LAMINATE_GREY', 'FLOOR_LAMINATE_WALNUT'], NULL, 'MAT_UNDERLAY', 1, 5, 2),
    (ARRAY['FLOOR_LAMINATE_GREY', 'FLOOR_LAMINATE_WALNUT'], NULL, 'WORK_LAMINATE', 1, 0, 3),
    (ARRAY['FLOOR_OAK_LIGHT', 'FLOOR_OAK_DARK'], NULL, 'MAT_PARQUET_OAK', 1, 7, 1),
    (ARRAY['FLOOR_OAK_LIGHT', 'FLOOR_OAK_DARK'], NULL, 'MAT_UNDERLAY', 1, 5, 2),
    (ARRAY['FLOOR_OAK_LIGHT', 'FLOOR_OAK_DARK'], NULL, 'WORK_PARQUET', 1, 0, 3),
    (ARRAY['FLOOR_OAK_HERRINGBONE'], NULL, 'MAT_PARQUET_HERRINGBONE', 1, 15, 1),
    (ARRAY['FLOOR_OAK_HERRINGBONE'], NULL, 'MAT_PARQUET_GLUE', 1.2, 0, 2),
    (ARRAY['FLOOR_OAK_HERRINGBONE'], NULL, 'MAT_PRIMER', 0.15, 0, 3),
    (ARRAY['FLOOR_OAK_HERRINGBONE'], NULL, 'WORK_HERRINGBONE', 1, 0, 4),
    (ARRAY['FLOOR_VINYL_OAK'], NULL, 'MAT_VINYL', 1, 7, 1),
    (ARRAY['FLOOR_VINYL_OAK'], NULL, 'WORK_VINYL', 1, 0, 2),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], NULL, 'MAT_PORCELAIN', 1, 10, 1),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], NULL, 'MAT_TILE_GLUE', 5, 0, 2),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], NULL, 'MAT_GROUT', 0.5, 0, 3),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], NULL, 'MAT_PRIMER', 0.15, 0, 4),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], NULL, 'WORK_PORCELAIN_FLOOR', 1, 0, 5),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], 'BATHROOM', 'MAT_WATERPROOFING', 1.5, 0, 6),
    (ARRAY['FLOOR_PORCELAIN_LIGHT', 'FLOOR_PORCELAIN_BLACK', 'FLOOR_PORCELAIN_WOOD', 'FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR_MARBLE_WHITE'], 'BATHROOM', 'WORK_WATERPROOFING', 1, 0, 7),
    (ARRAY['FLOOR_POURED_CONCRETE'], NULL, 'MAT_MICROCEMENT', 1, 5, 1),
    (ARRAY['FLOOR_POURED_CONCRETE'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['FLOOR_POURED_CONCRETE'], NULL, 'WORK_MICROCEMENT', 1, 0, 3),
    (ARRAY['WALLS_PAINT_WHITE', 'WALLS_PAINT_WARM_WHITE', 'WALLS_PAINT_LIGHT_GREY', 'WALLS_PAINT_BEIGE', 'WALLS_PAINT_GREEN', 'WALLS_PAINT_DARK_GREY'], NULL, 'MAT_PAINT', 1, 5, 1),
    (ARRAY['WALLS_PAINT_WHITE', 'WALLS_PAINT_WARM_WHITE', 'WALLS_PAINT_LIGHT_GREY', 'WALLS_PAINT_BEIGE', 'WALLS_PAINT_GREEN', 'WALLS_PAINT_DARK_GREY'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['WALLS_PAINT_WHITE', 'WALLS_PAINT_WARM_WHITE', 'WALLS_PAINT_LIGHT_GREY', 'WALLS_PAINT_BEIGE', 'WALLS_PAINT_GREEN', 'WALLS_PAINT_DARK_GREY'], NULL, 'MAT_PUTTY_FINISH', 1, 0, 3),
    (ARRAY['WALLS_PAINT_WHITE', 'WALLS_PAINT_WARM_WHITE', 'WALLS_PAINT_LIGHT_GREY', 'WALLS_PAINT_BEIGE', 'WALLS_PAINT_GREEN', 'WALLS_PAINT_DARK_GREY'], NULL, 'WORK_PUTTY', 1, 0, 4),
    (ARRAY['WALLS_PAINT_WHITE', 'WALLS_PAINT_WARM_WHITE', 'WALLS_PAINT_LIGHT_GREY', 'WALLS_PAINT_BEIGE', 'WALLS_PAINT_GREEN', 'WALLS_PAINT_DARK_GREY'], NULL, 'WORK_PAINT', 1, 0, 5),
    (ARRAY['WALLS_PLASTER_DECOR'], NULL, 'MAT_DECOR_PLASTER', 1.2, 5, 1),
    (ARRAY['WALLS_PLASTER_DECOR'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['WALLS_PLASTER_DECOR'], NULL, 'WORK_DECOR_PLASTER', 1, 0, 3),
    (ARRAY['WALLS_PLASTER_VENETIAN'], NULL, 'MAT_VENETIAN', 0.6, 5, 1),
    (ARRAY['WALLS_PLASTER_VENETIAN'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['WALLS_PLASTER_VENETIAN'], NULL, 'MAT_PUTTY_FINISH', 1, 0, 3),
    (ARRAY['WALLS_PLASTER_VENETIAN'], NULL, 'WORK_PUTTY', 1, 0, 4),
    (ARRAY['WALLS_PLASTER_VENETIAN'], NULL, 'WORK_VENETIAN', 1, 0, 5),
    (ARRAY['WALLS_WALLPAPER_NEUTRAL'], NULL, 'MAT_WALLPAPER', 1, 15, 1),
    (ARRAY['WALLS_WALLPAPER_NEUTRAL'], NULL, 'MAT_WALLPAPER_GLUE', 1, 0, 2),
    (ARRAY['WALLS_WALLPAPER_NEUTRAL'], NULL, 'MAT_PRIMER', 0.15, 0, 3),
    (ARRAY['WALLS_WALLPAPER_NEUTRAL'], NULL, 'MAT_PUTTY_FINISH', 1, 0, 4),
    (ARRAY['WALLS_WALLPAPER_NEUTRAL'], NULL, 'WORK_PUTTY', 1, 0, 5),
    (ARRAY['WALLS_WALLPAPER_NEUTRAL'], NULL, 'WORK_WALLPAPER', 1, 0, 6),
    (ARRAY['WALLS_BRICK_WHITE', 'WALLS_BRICK_RED'], NULL, 'MAT_BRICK_TILE', 1, 10, 1),
    (ARRAY['WALLS_BRICK_WHITE', 'WALLS_BRICK_RED'], NULL, 'MAT_TILE_GLUE', 4, 0, 2),
    (ARRAY['WALLS_BRICK_WHITE', 'WALLS_BRICK_RED'], NULL, 'MAT_PRIMER', 0.15, 0, 3),
    (ARRAY['WALLS_BRICK_WHITE', 'WALLS_BRICK_RED'], NULL, 'WORK_BRICK_TILE', 1, 0, 4),
    (ARRAY['WALLS_TILE_WHITE', 'WALLS_TILE_METRO'], NULL, 'MAT_WALL_TILE', 1, 10, 1),
    (ARRAY['WALLS_TILE_WHITE', 'WALLS_TILE_METRO'], NULL, 'MAT_TILE_GLUE', 4, 0, 2),
    (ARRAY['WALLS_TILE_WHITE', 'WALLS_TILE_METRO'], NULL, 'MAT_GROUT', 0.4, 0, 3),
    (ARRAY['WALLS_TILE_WHITE', 'WALLS_TILE_METRO'], NULL, 'MAT_PRIMER', 0.15, 0, 4),
    (ARRAY['WALLS_TILE_WHITE', 'WALLS_TILE_METRO'], NULL, 'WORK_WALL_TILE', 1, 0, 5),
    (ARRAY['WALLS_TILE_PORCELAIN_GREY', 'WALLS_TILE_PORCELAIN_BEIGE'], NULL, 'MAT_PORCELAIN', 1, 10, 1),
    (ARRAY['WALLS_TILE_PORCELAIN_GREY', 'WALLS_TILE_PORCELAIN_BEIGE'], NULL, 'MAT_TILE_GLUE', 5, 0, 2),
    (ARRAY['WALLS_TILE_PORCELAIN_GREY', 'WALLS_TILE_PORCELAIN_BEIGE'], NULL, 'MAT_GROUT', 0.4, 0, 3),
    (ARRAY['WALLS_TILE_PORCELAIN_GREY', 'WALLS_TILE_PORCELAIN_BEIGE'], NULL, 'MAT_PRIMER', 0.15, 0, 4),
    (ARRAY['WALLS_TILE_PORCELAIN_GREY', 'WALLS_TILE_PORCELAIN_BEIGE'], NULL, 'WORK_WALL_TILE', 1, 0, 5),
    (ARRAY['WALLS_PANELS_MOULDING'], NULL, 'MAT_WALL_PANELS', 1, 10, 1),
    (ARRAY['WALLS_PANELS_MOULDING'], NULL, 'WORK_PANELS', 1, 0, 2),
    (ARRAY['WALLS_WOOD_SLATS'], NULL, 'MAT_WOOD_SLATS', 1, 10, 1),
    (ARRAY['WALLS_WOOD_SLATS'], NULL, 'WORK_SLATS', 1, 0, 2),
    (ARRAY['CEILING_STRETCH_MATTE_WHITE'], NULL, 'WORK_STRETCH_CEILING', 1, 0, 1),
    (ARRAY['CEILING_PAINT_WHITE'], NULL, 'MAT_PAINT', 1, 5, 1),
    (ARRAY['CEILING_PAINT_WHITE'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['CEILING_PAINT_WHITE'], NULL, 'MAT_PUTTY_FINISH', 1, 0, 3),
    (ARRAY['CEILING_PAINT_WHITE'], NULL, 'WORK_PUTTY', 1, 0, 4),
    (ARRAY['CEILING_PAINT_WHITE'], NULL, 'WORK_CEILING_PAINT', 1, 0, 5),
    (ARRAY['CEILING_GKL_MULTILEVEL'], NULL, 'MAT_GKL', 1.3, 0, 1),
    (ARRAY['CEILING_GKL_MULTILEVEL'], NULL, 'MAT_PUTTY_FINISH', 1.3, 0, 2),
    (ARRAY['CEILING_GKL_MULTILEVEL'], NULL, 'MAT_PAINT', 1.3, 5, 3),
    (ARRAY['CEILING_GKL_MULTILEVEL'], NULL, 'WORK_GKL_CEILING', 1, 0, 4),
    (ARRAY['CEILING_GKL_MULTILEVEL'], NULL, 'WORK_CEILING_PAINT', 1.3, 0, 5),
    (ARRAY['CEILING_SLATS_WOOD'], NULL, 'MAT_CEILING_SLATS', 1, 10, 1),
    (ARRAY['CEILING_SLATS_WOOD'], NULL, 'WORK_CEILING_SLATS', 1, 0, 2),
    (ARRAY['CEILING_CONCRETE'], NULL, 'MAT_CONCRETE_LOOK', 1, 5, 1),
    (ARRAY['CEILING_CONCRETE'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['CEILING_CONCRETE'], NULL, 'WORK_DECOR_PLASTER', 1, 0, 3),
    (ARRAY['CEILING_STUCCO'], NULL, 'MAT_PAINT', 1, 5, 1),
    (ARRAY['CEILING_STUCCO'], NULL, 'MAT_PRIMER', 0.15, 0, 2),
    (ARRAY['CEILING_STUCCO'], NULL, 'MAT_PUTTY_FINISH', 1, 0, 3),
    (ARRAY['CEILING_STUCCO'], NULL, 'MAT_CORNICE', 0.9, 10, 4),
    (ARRAY['CEILING_STUCCO'], NULL, 'WORK_PUTTY', 1, 0, 5),
    (ARRAY['CEILING_STUCCO'], NULL, 'WORK_CEILING_PAINT', 1, 0, 6),
    (ARRAY['CEILING_STUCCO'], NULL, 'WORK_CORNICE', 0.9, 0, 7),
    (ARRAY['BASEBOARD_MDF_WHITE', 'BASEBOARD_MDF_OAK', 'BASEBOARD_MDF_DARK'], NULL, 'MAT_BASEBOARD_MDF', 1, 10, 1),
    (ARRAY['BASEBOARD_MDF_WHITE', 'BASEBOARD_MDF_OAK', 'BASEBOARD_MDF_DARK'], NULL, 'WORK_BASEBOARD', 1, 0, 2),
    (ARRAY['BASEBOARD_HIDDEN_ALU'], NULL, 'MAT_BASEBOARD_ALU', 1, 5, 1),
    (ARRAY['BASEBOARD_HIDDEN_ALU'], NULL, 'WORK_BASEBOARD_HIDDEN', 1, 0, 2),
    (ARRAY['BASEBOARD_POLYURETHANE'], NULL, 'MAT_BASEBOARD_PU', 1, 10, 1),
    (ARRAY['BASEBOARD_POLYURETHANE'], NULL, 'WORK_BASEBOARD', 1, 0, 2),
    (ARRAY['BASEBOARD_BLACK'], NULL, 'MAT_BASEBOARD_BLACK', 1, 10, 1),
    (ARRAY['BASEBOARD_BLACK'], NULL, 'WORK_BASEBOARD', 1, 0, 2),
    (ARRAY['LIGHTING_TRACK_BLACK'], NULL, 'MAT_TRACK_SPOT', 1, 0, 1),
    (ARRAY['LIGHTING_TRACK_BLACK'], NULL, 'WORK_SPOT_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_SPOTS_RECESSED'], NULL, 'MAT_SPOT_RECESSED', 1, 0, 1),
    (ARRAY['LIGHTING_SPOTS_RECESSED'], NULL, 'WORK_SPOT_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_CHANDELIER_CRYSTAL'], NULL, 'MAT_CHANDELIER_CRYSTAL', 1, 0, 1),
    (ARRAY['LIGHTING_CHANDELIER_CRYSTAL'], NULL, 'WORK_CHANDELIER_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_PENDANT_MINIMAL'], NULL, 'MAT_PENDANT', 1, 0, 1),
    (ARRAY['LIGHTING_PENDANT_MINIMAL'], NULL, 'WORK_PENDANT_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_PAPER_PENDANT'], NULL, 'MAT_PAPER_PENDANT', 1, 0, 1),
    (ARRAY['LIGHTING_PAPER_PENDANT'], NULL, 'WORK_PENDANT_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_INDUSTRIAL'], NULL, 'MAT_INDUSTRIAL_PENDANT', 1, 0, 1),
    (ARRAY['LIGHTING_INDUSTRIAL'], NULL, 'WORK_PENDANT_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_PLAFOND_FLAT'], NULL, 'MAT_PLAFOND', 1, 0, 1),
    (ARRAY['LIGHTING_PLAFOND_FLAT'], NULL, 'WORK_PENDANT_INSTALL', 1, 0, 2),
    (ARRAY['LIGHTING_LED_STRIP'], NULL, 'MAT_LED_STRIP', 1, 5, 1),
    (ARRAY['LIGHTING_LED_STRIP'], NULL, 'WORK_LED_STRIP', 1, 0, 2)
) AS recipes (codes, room_type, item_code, consumption, waste_pct, sort_order);

-- ---- seed: preparation rows by category and room condition (TZ-10, appendix A.3) ----
INSERT INTO estimate_recipes (category, room_condition, item_code, consumption, waste_pct, sort_order) VALUES
    ('FLOOR', 'NEW_BUILDING', 'MAT_SCREED', 20, 5, 1),
    ('FLOOR', 'NEW_BUILDING', 'WORK_SCREED', 1, 0, 2),
    ('FLOOR', 'SECONDARY', 'WORK_DEMOLISH_FLOOR', 1, 0, 1),
    ('FLOOR', 'SECONDARY', 'WORK_DEBRIS', 1, 0, 2),
    ('WALLS', 'NEW_BUILDING', 'MAT_PLASTER_GYPSUM', 10, 5, 1),
    ('WALLS', 'NEW_BUILDING', 'WORK_PLASTER_WALLS', 1, 0, 2),
    ('WALLS', 'SECONDARY', 'WORK_DEMOLISH_WALLS', 1, 0, 1),
    ('WALLS', 'SECONDARY', 'MAT_PLASTER_GYPSUM', 3, 5, 2),
    ('WALLS', 'SECONDARY', 'WORK_PLASTER_LOCAL', 1, 0, 3),
    ('CEILING', 'SECONDARY', 'WORK_DEMOLISH_CEILING', 1, 0, 1);

-- ---- seed: city coefficients, materials / works (TZ-10, appendix A.4); '*' = other cities ----
INSERT INTO estimate_regions (city, materials_coef, works_coef) VALUES
    ('Алматы', 1.00, 1.00),
    ('Астана', 1.00, 1.05),
    ('Шымкент', 1.02, 0.80),
    ('Караганда', 1.03, 0.80),
    ('Актобе', 1.05, 0.80),
    ('Тараз', 1.05, 0.70),
    ('Павлодар', 1.03, 0.80),
    ('Усть-Каменогорск', 1.05, 0.80),
    ('Семей', 1.05, 0.70),
    ('Атырау', 1.08, 0.95),
    ('Костанай', 1.05, 0.75),
    ('Кызылорда', 1.07, 0.70),
    ('*', 1.05, 0.80);

-- ---- seed: parser prices of the run 20261113T073409Z (TZ-10, p. 3 and 6) ----
INSERT INTO estimate_parser_prices (parser_category, median, min, max, n_sources, n_products, per_site_median, run_id, collected_at, updated_at) VALUES
    ('laminate', 5330.01, 4390.00, 12020.02, 5, 101, '{"12kz": 5330.01, "akvilon": 6850.0, "kz-tnp": 4390.0, "megastroy": 12020.02, "stroydecor": 4915.0}'::jsonb, '20261113T073409Z', '2026-11-13T07:34:09Z', '2026-11-13T07:34:09Z'),
    ('paint', 1536.25, 1455.56, 2318.06, 3, 29, '{"12kz": 1455.56, "akvilon": 1536.25, "megastroy": 2318.06}'::jsonb, '20261113T073409Z', '2026-11-13T07:34:09Z', '2026-11-13T07:34:09Z'),
    ('porcelain_tile', 8300.00, 6190.05, 10990.28, 3, 44, '{"12kz": 6190.05, "akvilon": 8300.0, "megastroy": 10990.28}'::jsonb, '20261113T073409Z', '2026-11-13T07:34:09Z', '2026-11-13T07:34:09Z'),
    ('wallpaper', 933.96, 277.39, 1194.03, 5, 85, '{"12kz": 1009.25, "akvilon": 933.96, "kz-tnp": 896.46, "megastroy": 1194.03, "stroydecor": 277.39}'::jsonb, '20261113T073409Z', '2026-11-13T07:34:09Z', '2026-11-13T07:34:09Z');

INSERT INTO estimate_price_imports (run_id, parser_version, collected_at, imported_at, imported_by, summary, meta) VALUES
    ('20261113T073409Z', '0.2.0', '2026-11-13T07:34:09Z', '2026-11-13T07:34:09Z', NULL,
     '{"laminate": {"median": 5330.01, "min": 4390.0, "max": 12020.02, "n_sources": 5, "n_products": 101, "per_site_median": {"12kz": 5330.01, "akvilon": 6850.0, "kz-tnp": 4390.0, "megastroy": 12020.02, "stroydecor": 4915.0}}, "paint": {"median": 1536.25, "min": 1455.56, "max": 2318.06, "n_sources": 3, "n_products": 29, "per_site_median": {"12kz": 1455.56, "akvilon": 1536.25, "megastroy": 2318.06}}, "porcelain_tile": {"median": 8300.0, "min": 6190.05, "max": 10990.28, "n_sources": 3, "n_products": 44, "per_site_median": {"12kz": 6190.05, "akvilon": 8300.0, "megastroy": 10990.28}}, "wallpaper": {"median": 933.96, "min": 277.39, "max": 1194.03, "n_sources": 5, "n_products": 85, "per_site_median": {"12kz": 1009.25, "akvilon": 933.96, "kz-tnp": 896.46, "megastroy": 1194.03, "stroydecor": 277.39}}}'::jsonb,
     NULL);
