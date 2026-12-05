-- TZ-9: design generation from a room photo.

CREATE TABLE design_materials (
    code       VARCHAR(64) PRIMARY KEY,
    category   VARCHAR(20) NOT NULL,
    name_ru    VARCHAR(255) NOT NULL,
    prompt_en  VARCHAR(500) NOT NULL,
    unit       VARCHAR(10) NOT NULL,
    active     BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE design_styles (
    code           VARCHAR(32) PRIMARY KEY,
    name_ru        VARCHAR(100) NOT NULL,
    description_ru VARCHAR(500) NOT NULL,
    prompt_en      VARCHAR(500) NOT NULL,
    preview_image  VARCHAR(255),
    sort_order     INT NOT NULL DEFAULT 0,
    active         BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE design_style_materials (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    style_code    VARCHAR(32) NOT NULL REFERENCES design_styles(code),
    category      VARCHAR(20) NOT NULL,
    room_type     VARCHAR(20),
    material_code VARCHAR(64) NOT NULL REFERENCES design_materials(code)
);
CREATE UNIQUE INDEX uq_style_material ON design_style_materials(style_code, category, COALESCE(room_type, ''));

-- General table: the plan can unlock other paid features later (TZ-10). source ADMIN now, PAYMENT later.
CREATE TABLE user_subscriptions (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id),
    plan        VARCHAR(20) NOT NULL,
    starts_at   TIMESTAMPTZ NOT NULL,
    ends_at     TIMESTAMPTZ NOT NULL,
    source      VARCHAR(20) NOT NULL,
    granted_by  UUID REFERENCES users(id),
    comment     VARCHAR(500),
    revoked_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (ends_at > starts_at)
);
CREATE INDEX idx_user_subscriptions_user ON user_subscriptions(user_id, ends_at);

CREATE TABLE design_quota_usage (
    user_id    UUID NOT NULL REFERENCES users(id),
    period_key VARCHAR(64) NOT NULL,
    used       INT NOT NULL DEFAULT 0 CHECK (used >= 0),
    PRIMARY KEY (user_id, period_key)
);

CREATE TABLE design_generations (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id              UUID NOT NULL REFERENCES users(id),
    status               VARCHAR(20) NOT NULL,
    plan                 VARCHAR(20) NOT NULL,
    quota_period_key     VARCHAR(64) NOT NULL,
    quota_refunded       BOOLEAN NOT NULL DEFAULT FALSE,
    style_code           VARCHAR(32) NOT NULL REFERENCES design_styles(code),
    room_type            VARCHAR(20) NOT NULL,
    user_prompt          VARCHAR(500),
    room_length_m        NUMERIC(5,2) NOT NULL,
    room_width_m         NUMERIC(5,2) NOT NULL,
    room_height_m        NUMERIC(4,2) NOT NULL,
    source_key           VARCHAR(512),
    source_generation_id UUID REFERENCES design_generations(id) ON DELETE SET NULL,
    result_key           VARCHAR(512),
    result_content_type  VARCHAR(100),
    provider             VARCHAR(50),
    provider_model       VARCHAR(100),
    final_prompt         TEXT,
    not_in_catalog       JSONB NOT NULL DEFAULT '[]',
    error_code           VARCHAR(30),
    error_message        VARCHAR(500),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at           TIMESTAMPTZ,
    finished_at          TIMESTAMPTZ,
    version              BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_design_generations_user ON design_generations(user_id, created_at DESC);
CREATE INDEX idx_design_generations_status ON design_generations(status, created_at) WHERE status IN ('QUEUED', 'PROCESSING');

CREATE TABLE design_generation_materials (
    generation_id UUID NOT NULL REFERENCES design_generations(id) ON DELETE CASCADE,
    category      VARCHAR(20) NOT NULL,
    material_code VARCHAR(64) NOT NULL REFERENCES design_materials(code),
    source        VARCHAR(10) NOT NULL,
    PRIMARY KEY (generation_id, category)
);

-- ---- seed: material catalog (finishing only: no furniture or decor) ----
INSERT INTO design_materials (code, category, name_ru, prompt_en, unit) VALUES
    ('FLOOR_OAK_LIGHT', 'FLOOR', 'Паркетная доска, светлый дуб', 'light natural oak engineered wood plank floor, matte finish', 'M2'),
    ('FLOOR_OAK_DARK', 'FLOOR', 'Паркетная доска, тёмный дуб', 'dark smoked oak engineered wood plank floor, matte finish', 'M2'),
    ('FLOOR_OAK_HERRINGBONE', 'FLOOR', 'Паркет «ёлочка», натуральный дуб', 'natural oak herringbone parquet floor, satin finish', 'M2'),
    ('FLOOR_LAMINATE_GREY', 'FLOOR', 'Ламинат, серый дуб', 'grey oak laminate plank floor, matte finish', 'M2'),
    ('FLOOR_LAMINATE_WALNUT', 'FLOOR', 'Ламинат, орех', 'warm walnut laminate plank floor, matte finish', 'M2'),
    ('FLOOR_VINYL_OAK', 'FLOOR', 'Кварцвинил, натуральный дуб', 'natural oak look luxury vinyl plank floor', 'M2'),
    ('FLOOR_PORCELAIN_LIGHT', 'FLOOR', 'Керамогранит светло-серый матовый', 'large format light grey matte porcelain tile floor', 'M2'),
    ('FLOOR_PORCELAIN_BLACK', 'FLOOR', 'Керамогранит чёрный матовый', 'large format black matte porcelain tile floor', 'M2'),
    ('FLOOR_PORCELAIN_WOOD', 'FLOOR', 'Керамогранит под дерево', 'wood look porcelain tile floor in warm natural tone, matte finish', 'M2'),
    ('FLOOR_PORCELAIN_STONE_BEIGE', 'FLOOR', 'Керамогранит под камень, бежевый', 'beige natural stone look porcelain tile floor, matte finish', 'M2'),
    ('FLOOR_MARBLE_WHITE', 'FLOOR', 'Керамогранит под белый мрамор', 'polished white marble look porcelain tile floor with soft grey veining', 'M2'),
    ('FLOOR_POURED_CONCRETE', 'FLOOR', 'Наливной пол, эффект бетона', 'seamless poured microcement floor with concrete effect, matte finish', 'M2'),
    ('WALLS_PAINT_WHITE', 'WALLS', 'Краска матовая, белая', 'smooth matte white painted walls', 'M2'),
    ('WALLS_PAINT_WARM_WHITE', 'WALLS', 'Краска матовая, тёплый белый', 'smooth matte warm white painted walls', 'M2'),
    ('WALLS_PAINT_LIGHT_GREY', 'WALLS', 'Краска матовая, светло-серая', 'smooth matte light grey painted walls', 'M2'),
    ('WALLS_PAINT_BEIGE', 'WALLS', 'Краска матовая, бежевая', 'smooth matte soft beige painted walls', 'M2'),
    ('WALLS_PAINT_GREEN', 'WALLS', 'Краска матовая, оливково-зелёная', 'smooth matte muted olive green painted walls', 'M2'),
    ('WALLS_PAINT_DARK_GREY', 'WALLS', 'Краска матовая, графитовая', 'smooth matte graphite grey painted walls', 'M2'),
    ('WALLS_PLASTER_DECOR', 'WALLS', 'Декоративная штукатурка, эффект бетона', 'decorative plaster walls with subtle concrete effect', 'M2'),
    ('WALLS_PLASTER_VENETIAN', 'WALLS', 'Венецианская штукатурка', 'venetian plaster walls with soft satin sheen', 'M2'),
    ('WALLS_WALLPAPER_NEUTRAL', 'WALLS', 'Обои нейтральные гладкие', 'plain smooth neutral light wallpaper', 'M2'),
    ('WALLS_BRICK_WHITE', 'WALLS', 'Кирпичная плитка, белая', 'white painted brick tile wall', 'M2'),
    ('WALLS_BRICK_RED', 'WALLS', 'Кирпичная плитка, терракотовая', 'terracotta red brick tile wall', 'M2'),
    ('WALLS_TILE_WHITE', 'WALLS', 'Плитка настенная, белая', 'white ceramic wall tiles with thin grout lines', 'M2'),
    ('WALLS_TILE_METRO', 'WALLS', 'Плитка «кабанчик», белая', 'white metro subway ceramic tiles in running bond layout', 'M2'),
    ('WALLS_TILE_PORCELAIN_GREY', 'WALLS', 'Керамогранит серый матовый', 'grey matte porcelain wall tiles', 'M2'),
    ('WALLS_TILE_PORCELAIN_BEIGE', 'WALLS', 'Керамогранит бежевый матовый', 'beige matte porcelain wall tiles', 'M2'),
    ('WALLS_PANELS_MOULDING', 'WALLS', 'Стеновые панели с молдингами', 'white wall panels with classic mouldings', 'M2'),
    ('WALLS_WOOD_SLATS', 'WALLS', 'Деревянные рейки на стене', 'vertical natural wood slat wall panelling', 'M2'),
    ('CEILING_STRETCH_MATTE_WHITE', 'CEILING', 'Натяжной потолок, матовый белый', 'flat matte white stretch ceiling', 'M2'),
    ('CEILING_PAINT_WHITE', 'CEILING', 'Потолок, покраска в белый', 'smooth white painted ceiling', 'M2'),
    ('CEILING_GKL_MULTILEVEL', 'CEILING', 'Потолок из ГКЛ многоуровневый с подсветкой', 'white multi-level plasterboard ceiling with hidden LED cove lighting', 'M2'),
    ('CEILING_SLATS_WOOD', 'CEILING', 'Реечный потолок, дерево', 'natural wood slat ceiling', 'M2'),
    ('CEILING_CONCRETE', 'CEILING', 'Потолок под бетон', 'raw concrete look ceiling', 'M2'),
    ('CEILING_STUCCO', 'CEILING', 'Белый потолок с карнизом и лепниной', 'white ceiling with decorative cornice and plaster mouldings', 'M2'),
    ('BASEBOARD_MDF_WHITE', 'BASEBOARD', 'Плинтус МДФ, белый', 'white MDF baseboard', 'M'),
    ('BASEBOARD_MDF_OAK', 'BASEBOARD', 'Плинтус МДФ, дуб', 'oak colored MDF baseboard', 'M'),
    ('BASEBOARD_MDF_DARK', 'BASEBOARD', 'Плинтус МДФ, тёмный', 'dark brown MDF baseboard', 'M'),
    ('BASEBOARD_HIDDEN_ALU', 'BASEBOARD', 'Скрытый алюминиевый плинтус', 'flush hidden aluminium baseboard with shadow gap', 'M'),
    ('BASEBOARD_POLYURETHANE', 'BASEBOARD', 'Плинтус полиуретановый, белый, высокий', 'tall white polyurethane baseboard with profiled edge', 'M'),
    ('BASEBOARD_BLACK', 'BASEBOARD', 'Плинтус чёрный матовый', 'thin black matte baseboard', 'M'),
    ('LIGHTING_TRACK_BLACK', 'LIGHTING', 'Трековые светильники, чёрные', 'black track lighting spotlights on the ceiling', 'PCS'),
    ('LIGHTING_SPOTS_RECESSED', 'LIGHTING', 'Встроенные точечные светильники', 'recessed round ceiling spotlights', 'PCS'),
    ('LIGHTING_CHANDELIER_CRYSTAL', 'LIGHTING', 'Хрустальная люстра', 'classic crystal chandelier', 'PCS'),
    ('LIGHTING_PENDANT_MINIMAL', 'LIGHTING', 'Подвесные светильники, минимализм', 'simple minimalist pendant lamps', 'PCS'),
    ('LIGHTING_LED_STRIP', 'LIGHTING', 'LED-лента в нише', 'warm white LED strip lighting hidden in a ceiling niche', 'M'),
    ('LIGHTING_PAPER_PENDANT', 'LIGHTING', 'Бумажные подвесные светильники', 'round paper lantern pendant lamps', 'PCS'),
    ('LIGHTING_INDUSTRIAL', 'LIGHTING', 'Индустриальные светильники', 'black metal industrial pendant lamps', 'PCS'),
    ('LIGHTING_PLAFOND_FLAT', 'LIGHTING', 'Плоский потолочный светильник', 'flat round white ceiling light fixture', 'PCS');

-- ---- seed: styles ----
INSERT INTO design_styles (code, name_ru, description_ru, prompt_en, preview_image, sort_order) VALUES
    ('MODERN', 'Современный', 'Чистые линии, нейтральная палитра и один акцентный цвет. Практичные материалы и много света.', 'modern contemporary, clean-lined, neutral palette with a single accent color', '/design-styles/MODERN.jpg', 1),
    ('SCANDI', 'Скандинавский', 'Светлое дерево, белые стены, уют и функциональность. Много света и живых растений.', 'scandinavian, bright and airy, light wood, white walls, cozy textiles', '/design-styles/SCANDI.jpg', 2),
    ('LOFT', 'Лофт', 'Бетон, кирпич и металл. Открытые фактуры, высокие потолки и индустриальный свет.', 'industrial loft, raw concrete, brick and black metal accents', '/design-styles/LOFT.jpg', 3),
    ('MINIMAL', 'Минимализм', 'Ничего лишнего: простые формы, сдержанные цвета, скрытые детали и порядок.', 'minimalist, uncluttered, simple forms, restrained light palette', '/design-styles/MINIMAL.jpg', 4),
    ('NEOCLASSIC', 'Неоклассика', 'Классические пропорции, молдинги и лепнина в облегчённом современном исполнении.', 'neoclassical, elegant, symmetrical, with mouldings and refined details', '/design-styles/NEOCLASSIC.jpg', 5),
    ('JAPANDI', 'Джапанди', 'Японская сдержанность и скандинавский уют: натуральные материалы, тёплые тона, спокойствие.', 'japandi, calm, natural materials, warm earthy tones, light wood', '/design-styles/JAPANDI.jpg', 6);

-- ---- seed: style materials. room_type NULL = default for every room, BATHROOM/KITCHEN override floor and walls ----
INSERT INTO design_style_materials (style_code, category, room_type, material_code) VALUES
    ('MODERN', 'FLOOR', NULL, 'FLOOR_LAMINATE_GREY'),
    ('MODERN', 'WALLS', NULL, 'WALLS_PAINT_LIGHT_GREY'),
    ('MODERN', 'CEILING', NULL, 'CEILING_STRETCH_MATTE_WHITE'),
    ('MODERN', 'BASEBOARD', NULL, 'BASEBOARD_HIDDEN_ALU'),
    ('MODERN', 'LIGHTING', NULL, 'LIGHTING_TRACK_BLACK'),
    ('MODERN', 'FLOOR', 'BATHROOM', 'FLOOR_PORCELAIN_LIGHT'),
    ('MODERN', 'WALLS', 'BATHROOM', 'WALLS_TILE_PORCELAIN_GREY'),
    ('MODERN', 'FLOOR', 'KITCHEN', 'FLOOR_PORCELAIN_LIGHT'),
    ('MODERN', 'WALLS', 'KITCHEN', 'WALLS_TILE_PORCELAIN_GREY'),
    ('SCANDI', 'FLOOR', NULL, 'FLOOR_OAK_LIGHT'),
    ('SCANDI', 'WALLS', NULL, 'WALLS_PAINT_WHITE'),
    ('SCANDI', 'CEILING', NULL, 'CEILING_PAINT_WHITE'),
    ('SCANDI', 'BASEBOARD', NULL, 'BASEBOARD_MDF_WHITE'),
    ('SCANDI', 'LIGHTING', NULL, 'LIGHTING_PENDANT_MINIMAL'),
    ('SCANDI', 'FLOOR', 'BATHROOM', 'FLOOR_PORCELAIN_LIGHT'),
    ('SCANDI', 'WALLS', 'BATHROOM', 'WALLS_TILE_METRO'),
    ('SCANDI', 'FLOOR', 'KITCHEN', 'FLOOR_PORCELAIN_WOOD'),
    ('SCANDI', 'WALLS', 'KITCHEN', 'WALLS_TILE_METRO'),
    ('LOFT', 'FLOOR', NULL, 'FLOOR_POURED_CONCRETE'),
    ('LOFT', 'WALLS', NULL, 'WALLS_BRICK_RED'),
    ('LOFT', 'CEILING', NULL, 'CEILING_CONCRETE'),
    ('LOFT', 'BASEBOARD', NULL, 'BASEBOARD_BLACK'),
    ('LOFT', 'LIGHTING', NULL, 'LIGHTING_INDUSTRIAL'),
    ('LOFT', 'FLOOR', 'BATHROOM', 'FLOOR_PORCELAIN_BLACK'),
    ('LOFT', 'WALLS', 'BATHROOM', 'WALLS_TILE_PORCELAIN_GREY'),
    ('LOFT', 'FLOOR', 'KITCHEN', 'FLOOR_PORCELAIN_BLACK'),
    ('LOFT', 'WALLS', 'KITCHEN', 'WALLS_BRICK_WHITE'),
    ('MINIMAL', 'FLOOR', NULL, 'FLOOR_PORCELAIN_LIGHT'),
    ('MINIMAL', 'WALLS', NULL, 'WALLS_PAINT_WHITE'),
    ('MINIMAL', 'CEILING', NULL, 'CEILING_STRETCH_MATTE_WHITE'),
    ('MINIMAL', 'BASEBOARD', NULL, 'BASEBOARD_HIDDEN_ALU'),
    ('MINIMAL', 'LIGHTING', NULL, 'LIGHTING_SPOTS_RECESSED'),
    ('MINIMAL', 'FLOOR', 'BATHROOM', 'FLOOR_PORCELAIN_LIGHT'),
    ('MINIMAL', 'WALLS', 'BATHROOM', 'WALLS_TILE_PORCELAIN_GREY'),
    ('MINIMAL', 'FLOOR', 'KITCHEN', 'FLOOR_PORCELAIN_LIGHT'),
    ('MINIMAL', 'WALLS', 'KITCHEN', 'WALLS_TILE_PORCELAIN_GREY'),
    ('NEOCLASSIC', 'FLOOR', NULL, 'FLOOR_OAK_HERRINGBONE'),
    ('NEOCLASSIC', 'WALLS', NULL, 'WALLS_PANELS_MOULDING'),
    ('NEOCLASSIC', 'CEILING', NULL, 'CEILING_STUCCO'),
    ('NEOCLASSIC', 'BASEBOARD', NULL, 'BASEBOARD_POLYURETHANE'),
    ('NEOCLASSIC', 'LIGHTING', NULL, 'LIGHTING_CHANDELIER_CRYSTAL'),
    ('NEOCLASSIC', 'FLOOR', 'BATHROOM', 'FLOOR_MARBLE_WHITE'),
    ('NEOCLASSIC', 'WALLS', 'BATHROOM', 'WALLS_TILE_WHITE'),
    ('NEOCLASSIC', 'FLOOR', 'KITCHEN', 'FLOOR_PORCELAIN_STONE_BEIGE'),
    ('NEOCLASSIC', 'WALLS', 'KITCHEN', 'WALLS_TILE_WHITE'),
    ('JAPANDI', 'FLOOR', NULL, 'FLOOR_OAK_LIGHT'),
    ('JAPANDI', 'WALLS', NULL, 'WALLS_PAINT_BEIGE'),
    ('JAPANDI', 'CEILING', NULL, 'CEILING_PAINT_WHITE'),
    ('JAPANDI', 'BASEBOARD', NULL, 'BASEBOARD_MDF_OAK'),
    ('JAPANDI', 'LIGHTING', NULL, 'LIGHTING_PAPER_PENDANT'),
    ('JAPANDI', 'FLOOR', 'BATHROOM', 'FLOOR_PORCELAIN_STONE_BEIGE'),
    ('JAPANDI', 'WALLS', 'BATHROOM', 'WALLS_TILE_PORCELAIN_BEIGE'),
    ('JAPANDI', 'FLOOR', 'KITCHEN', 'FLOOR_PORCELAIN_WOOD'),
    ('JAPANDI', 'WALLS', 'KITCHEN', 'WALLS_TILE_PORCELAIN_BEIGE');
