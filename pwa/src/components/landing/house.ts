import * as THREE from 'three';
import { mergeGeometries } from 'three/addons/utils/BufferGeometryUtils.js';
import {
    BASE_Y,
    PIPES,
    WALL_TOP,
    WALL_X,
    WIRES,
    buildBlocks,
    openingPlacements,
    type Segment,
} from './houseModel';
import type { Palette } from './scenePalette';

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));
const ease = (t: number) => t * t * (3 - 2 * t);
const ZERO = new THREE.Color(0, 0, 0);

const ROOF_RISE = 2.2;
const ROOF_RUN = 4.4;
const ROOF_Y = WALL_TOP - 0.2; // точка свеса на высоте стены минус толщина
const SLOPE_LEN = Math.hypot(ROOF_RUN, ROOF_RISE);
const SLOPE_ANGLE = Math.atan2(ROOF_RISE, ROOF_RUN);
const RAFTER_COUNT = 9;

export interface House {
    group: THREE.Group;
    /** p — общий прогресс стройки 0…1 */
    update: (p: number, pal: Palette) => void;
    dispose: () => void;
}

/** Собирает дом один раз; update только двигает/красит существующие объекты */
export function createHouse(): House {
    const group = new THREE.Group();
    const disposables: { dispose: () => void }[] = [];
    const track = <T extends { dispose: () => void }>(o: T): T => {
        disposables.push(o);
        return o;
    };

    const std = (params: THREE.MeshStandardMaterialParameters = {}) =>
        track(new THREE.MeshStandardMaterial({ roughness: 0.85, metalness: 0, ...params }));
    const slabMat = std();
    const floorMat = std();
    const wallMat = std();
    const roofMat = std();
    const rafterMat = std();
    const frameMat = std();
    const doorMat = std();
    const glassMat = std({ transparent: true, opacity: 0.6, roughness: 0.2 });
    const pipeMat = std({ roughness: 0.4 });
    const wireMat = std({ roughness: 0.4 });
    const skelMat = track(new THREE.LineBasicMaterial({ transparent: true, opacity: 0.6 }));

    const boxGeo = (w: number, h: number, d: number) => track(new THREE.BoxGeometry(w, h, d));
    const unitBox = boxGeo(1, 1, 1);

    // Фундамент и перекрытие
    const slab = new THREE.Mesh(boxGeo(10, 0.4, 8), slabMat);
    slab.castShadow = slab.receiveShadow = true;
    group.add(slab);

    const floor = new THREE.Mesh(boxGeo(9.9, 0.2, 7.9), floorMat);
    floor.position.y = 3.2;
    floor.castShadow = floor.receiveShadow = true;
    group.add(floor);

    // Стены из блоков
    const blocks = buildBlocks();
    const walls = new THREE.InstancedMesh(boxGeo(1, 0.5, 0.3), wallMat, blocks.length);
    const m4 = new THREE.Matrix4();
    const q = new THREE.Quaternion();
    const yAxis = new THREE.Vector3(0, 1, 0);
    blocks.forEach((b, i) => {
        q.setFromAxisAngle(yAxis, b.rotY);
        m4.compose(new THREE.Vector3(b.x, b.y, b.z), q, new THREE.Vector3(b.len * 0.97, 0.96, 1));
        walls.setMatrixAt(i, m4);
    });
    walls.instanceMatrix.needsUpdate = true;
    walls.frustumCulled = false;
    walls.castShadow = walls.receiveShadow = true;
    walls.count = 0;
    group.add(walls);

    // Фронтоны (треугольники торцевых стен) — тот же материал, что и стены
    const gableShape = new THREE.Shape();
    gableShape.moveTo(-4, 0);
    gableShape.lineTo(4, 0);
    gableShape.lineTo(0, 2);
    gableShape.closePath();
    const gableGeo = track(new THREE.ExtrudeGeometry(gableShape, { depth: 0.3, bevelEnabled: false }));
    gableGeo.rotateY(Math.PI / 2);
    gableGeo.translate(-0.15, 0, 0);
    const gables = [-WALL_X, WALL_X].map((x) => {
        const g = new THREE.Mesh(gableGeo, wallMat);
        g.position.set(x, WALL_TOP, 0);
        g.castShadow = g.receiveShadow = true;
        g.visible = false;
        group.add(g);
        return g;
    });

    // Кровля: стропила и скаты на «шарнирах» у карниза
    const skatGeo = boxGeo(11, 0.15, SLOPE_LEN);
    const rafterGeo = boxGeo(0.1, 0.18, SLOPE_LEN);
    const skats: THREE.Group[] = [];
    const rafters: THREE.Group[] = [];
    ([1, -1] as const).forEach((s) => {
        const pivot = (x: number) => {
            const g = new THREE.Group();
            g.position.set(x, ROOF_Y, s * ROOF_RUN);
            g.rotation.x = s * SLOPE_ANGLE;
            group.add(g);
            return g;
        };
        const skat = pivot(0);
        const skatMesh = new THREE.Mesh(skatGeo, roofMat);
        skatMesh.position.set(0, 0.075, (-s * SLOPE_LEN) / 2);
        skatMesh.castShadow = skatMesh.receiveShadow = true;
        skat.add(skatMesh);
        skat.visible = false;
        skats.push(skat);

        for (let i = 0; i < RAFTER_COUNT; i++) {
            const r = pivot(-4.8 + 1.2 * i);
            const rm = new THREE.Mesh(rafterGeo, rafterMat);
            rm.position.set(0, -0.09, (-s * SLOPE_LEN) / 2);
            rm.castShadow = true;
            r.add(rm);
            r.visible = false;
            rafters.push(r);
        }
    });

    // Инженерия: трубки с постепенным ростом через drawRange
    const tubes = (segs: Segment[], radius: number) => {
        const parts = segs.map(([a, b]) => {
            const va = new THREE.Vector3(...a);
            const vb = new THREE.Vector3(...b);
            const n = Math.max(4, Math.ceil(va.distanceTo(vb) / 0.5));
            const g = new THREE.TubeGeometry(new THREE.LineCurve3(va, vb), n, radius, 6, false);
            return g;
        });
        const merged = mergeGeometries(parts);
        parts.forEach((g) => g.dispose());
        return track(merged);
    };
    const pipesGeo = tubes(PIPES, 0.06);
    const wiresGeo = tubes(WIRES, 0.035);
    const pipes = new THREE.Mesh(pipesGeo, pipeMat);
    const wires = new THREE.Mesh(wiresGeo, wireMat);
    pipes.visible = wires.visible = false;
    pipes.frustumCulled = wires.frustumCulled = false;
    group.add(pipes, wires);
    const pipesIdx = pipesGeo.index?.count ?? 0;
    const wiresIdx = wiresGeo.index?.count ?? 0;

    // Окна и дверь
    const places = openingPlacements();
    const openings = places.map((o) => {
        const g = new THREE.Group();
        g.position.set(o.x, o.y, o.z);
        g.rotation.y = o.rotY;
        const ft = 0.1;
        const bar = (w: number, h: number, d: number, x: number, y: number, mat: THREE.Material) => {
            const m = new THREE.Mesh(unitBox, mat);
            m.scale.set(w, h, d);
            m.position.set(x, y, 0);
            g.add(m);
        };
        const depth = 0.36;
        bar(o.w, ft, depth, 0, o.h / 2 - ft / 2, frameMat);
        bar(o.w, ft, depth, 0, -o.h / 2 + ft / 2, frameMat);
        bar(ft, o.h, depth, -o.w / 2 + ft / 2, 0, frameMat);
        bar(ft, o.h, depth, o.w / 2 - ft / 2, 0, frameMat);
        if (o.door) {
            bar(o.w - 2 * ft, o.h - ft, 0.1, 0, -ft / 2, doorMat);
        } else {
            bar(o.w - 2 * ft, o.h - 2 * ft, 0.04, 0, 0, glassMat);
            bar(0.06, o.h - 2 * ft, 0.1, 0, 0, frameMat);
        }
        g.visible = false;
        group.add(g);
        return g;
    });

    // Каркас «ещё не построено»
    const edges = (geo: THREE.BufferGeometry, y = 0) => {
        const e = track(new THREE.EdgesGeometry(geo));
        const l = new THREE.LineSegments(e, skelMat);
        l.position.y = y;
        group.add(l);
        return l;
    };
    const skelSlab = edges(boxGeo(10, 0.4, 8));
    const skelShell = new THREE.Group();
    group.add(skelShell);
    [BASE_Y + 1.5, BASE_Y + 4.5].forEach((y) => {
        const l = new THREE.LineSegments(track(new THREE.EdgesGeometry(boxGeo(10, 3, 8))), skelMat);
        l.position.y = y;
        skelShell.add(l);
    });
    const roofShape = new THREE.Shape();
    roofShape.moveTo(-ROOF_RUN, 0);
    roofShape.lineTo(ROOF_RUN, 0);
    roofShape.lineTo(0, ROOF_RISE);
    roofShape.closePath();
    const roofGeo = track(new THREE.ExtrudeGeometry(roofShape, { depth: 11, bevelEnabled: false }));
    roofGeo.rotateY(Math.PI / 2);
    roofGeo.translate(-5.5, ROOF_Y, 0);
    const skelRoof = edges(roofGeo);

    const paint = (m: THREE.MeshStandardMaterial, fin: THREE.Color, building: boolean, pal: Palette) => {
        m.color.copy(fin);
        if (building) {
            m.color.lerp(pal.accent, 0.8);
            m.emissive.copy(pal.accent);
            m.emissiveIntensity = 0.35;
        } else {
            m.emissive.copy(ZERO);
            m.emissiveIntensity = 1;
        }
    };

    const facade = new THREE.Color();

    const update = (p: number, pal: Palette) => {
        // p * 5 - i: без ошибки округления, при p = 1 последний этап ровно 1
        const st = (i: number) => clamp01(p * 5 - i);
        const tF = st(0);
        const tW = st(1);
        const tR = st(2);
        const tE = st(3);
        const tD = st(4);

        skelMat.color.copy(pal.dark ? pal.textMuted : pal.border);

        // 1. Фундамент
        slab.visible = tF > 0;
        slab.position.y = -0.4 + 0.4 * ease(tF);
        paint(slabMat, pal.textMuted, tF > 0 && tF < 1, pal);
        skelSlab.visible = tF < 1;

        // 2. Коробка
        walls.count = Math.round(tW * blocks.length);
        walls.visible = walls.count > 0;
        const fProg = ease(clamp01((tD - 0.5) / 0.5));
        facade.copy(pal.surfaceMuted).lerp(pal.surface, fProg);
        paint(wallMat, facade, tW > 0 && tW < 1, pal);
        const fade = ease(clamp01(tE / 0.15)) * (1 - ease(clamp01((tE - 0.85) / 0.15)));
        const opacity = 1 - 0.75 * fade;
        wallMat.opacity = opacity;
        wallMat.transparent = opacity < 0.999;
        wallMat.depthWrite = opacity > 0.99;
        const fl = ease(clamp01((tW - 0.5) / 0.12));
        floor.visible = fl > 0;
        floor.scale.y = Math.max(fl, 1e-3);
        paint(floorMat, pal.textMuted, tW > 0.5 && tW < 1, pal);
        skelShell.visible = tW < 1;

        // 3. Кровля: стропила, затем скаты
        const u = clamp01(tR / 0.5);
        rafters.forEach((r, i) => {
            const k = i % RAFTER_COUNT;
            const s = ease(clamp01((u - k * 0.06) / 0.4));
            r.visible = s > 0;
            r.position.y = ROOF_Y + (1 - s) * 3.5;
        });
        const g = ease(clamp01((tR - 0.5) / 0.5));
        skats.forEach((s) => {
            s.visible = g > 0;
            s.scale.z = Math.max(g, 1e-3);
        });
        gables.forEach((m) => {
            m.visible = g > 0;
            m.scale.y = Math.max(g, 1e-3);
        });
        paint(roofMat, pal.primaryDark, g > 0 && g < 1, pal);
        paint(rafterMat, pal.textMuted, tR > 0 && tR < 1, pal);
        skelRoof.visible = tR < 1;

        // 4. Инженерия
        const eng = tE > 0 && tE < 1;
        pipes.visible = wires.visible = eng;
        pipeMat.color.copy(pal.primaryLight);
        pipeMat.emissive.copy(pal.primaryLight);
        pipeMat.emissiveIntensity = 1.3;
        wireMat.color.copy(pal.accentLight);
        wireMat.emissive.copy(pal.accentLight);
        wireMat.emissiveIntensity = 1.5;
        pipesGeo.setDrawRange(0, Math.floor((clamp01(tE / 0.5) * pipesIdx) / 3) * 3);
        wiresGeo.setDrawRange(0, Math.floor((clamp01((tE - 0.35) / 0.5) * wiresIdx) / 3) * 3);

        // 5. Отделка
        const n = openings.length;
        openings.forEach((o, k) => {
            const s = ease(clamp01((tD - (0.45 * k) / n) / 0.4));
            o.visible = s > 0;
            o.scale.setScalar(Math.max(s, 1e-3));
        });
        const finishing = tD > 0 && tD < 1;
        paint(frameMat, pal.primary, finishing, pal);
        paint(doorMat, pal.primary, finishing, pal);
        // тёплый свет в окнах: стекло становится плотнее и окрашивается в --accent-light, иначе свет теряется в прозрачности
        const lit = ease(clamp01((tD - 0.6) / 0.4));
        glassMat.color.copy(pal.surface).lerp(pal.primaryLight, 0.35).lerp(pal.accentLight, lit * 0.7);
        glassMat.emissive.copy(pal.accentLight);
        glassMat.emissiveIntensity = lit * 0.85;
        glassMat.opacity = 0.6 + 0.35 * lit;
    };

    return {
        group,
        update,
        dispose: () => disposables.forEach((d) => d.dispose()),
    };
}
