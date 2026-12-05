/** Чистые данные дома (единицы ≈ метры): стены из блоков, проёмы, трубы и проводка. Без three. */

export type WallId = 'front' | 'right' | 'back' | 'left';

export const BASE_Y = 0.2; // верх плиты фундамента
export const COURSE_H = 0.5;
export const COURSES_PER_FLOOR = 6; // 3 м на этаж
export const COURSES = COURSES_PER_FLOOR * 2;
export const WALL_Z = 3.85; // ось переднего/заднего фасада
export const WALL_X = 4.85; // ось боковых стен
export const WALL_T = 0.3;
export const WALL_TOP = BASE_Y + COURSES * COURSE_H; // 6.2

export const WALLS: Record<WallId, { count: number; len: number }> = {
    front: { count: 10, len: 1 },
    back: { count: 10, len: 1 },
    right: { count: 8, len: 0.925 },
    left: { count: 8, len: 0.925 },
};

export interface Opening {
    wall: WallId;
    floor: 0 | 1;
    i0: number; // индексы блоков в ряду (включительно)
    i1: number;
    c0: number; // ряды внутри этажа [c0, c1)
    c1: number;
    door?: boolean;
}

const win = (wall: WallId, floor: 0 | 1, i0: number): Opening => ({ wall, floor, i0, i1: i0 + 1, c0: 2, c1: 5 });

export const OPENINGS: Opening[] = [
    win('front', 0, 1),
    { wall: 'front', floor: 0, i0: 4, i1: 5, c0: 0, c1: 5, door: true },
    win('front', 0, 7),
    win('front', 1, 1),
    win('front', 1, 4),
    win('front', 1, 7),
    win('back', 0, 1),
    win('back', 0, 7),
    win('back', 1, 1),
    win('back', 1, 4),
    win('back', 1, 7),
    ...(['left', 'right'] as const).flatMap((w) => ([0, 1] as const).flatMap((f) => [win(w, f, 1), win(w, f, 5)])),
];

export interface Pose {
    x: number;
    y: number;
    z: number;
    rotY: number;
}

/** Положение точки на оси стены: u — смещение вдоль стены от её центра */
export function wallPose(wall: WallId, u: number, y: number): Pose {
    switch (wall) {
        case 'front':
            return { x: u, y, z: WALL_Z, rotY: 0 };
        case 'back':
            return { x: u, y, z: -WALL_Z, rotY: 0 };
        case 'right':
            return { x: WALL_X, y, z: u, rotY: Math.PI / 2 };
        default:
            return { x: -WALL_X, y, z: u, rotY: Math.PI / 2 };
    }
}

const blockU = (wall: WallId, i: number) => {
    const { count, len } = WALLS[wall];
    return (i - (count - 1) / 2) * len;
};

export interface BlockInst extends Pose {
    len: number;
}

function inOpening(wall: WallId, course: number, i: number): boolean {
    const floor = Math.floor(course / COURSES_PER_FLOOR);
    const rel = course % COURSES_PER_FLOOR;
    return OPENINGS.some(
        (o) => o.wall === wall && o.floor === floor && i >= o.i0 && i <= o.i1 && rel >= o.c0 && rel < o.c1,
    );
}

/** Блоки в порядке кладки: ряд за рядом снизу вверх, внутри ряда стена за стеной */
export function buildBlocks(): BlockInst[] {
    const out: BlockInst[] = [];
    const order: WallId[] = ['front', 'right', 'back', 'left'];
    for (let c = 0; c < COURSES; c++) {
        const y = BASE_Y + c * COURSE_H + COURSE_H / 2;
        for (const wall of order) {
            const { count, len } = WALLS[wall];
            for (let i = 0; i < count; i++) {
                if (inOpening(wall, c, i)) continue;
                out.push({ ...wallPose(wall, blockU(wall, i), y), len });
            }
        }
    }
    return out;
}

export interface OpeningPlacement extends Pose {
    w: number;
    h: number;
    door: boolean;
}

export function openingPlacements(): OpeningPlacement[] {
    return OPENINGS.map((o) => {
        const { len } = WALLS[o.wall];
        const u = (blockU(o.wall, o.i0) + blockU(o.wall, o.i1)) / 2;
        const rowMid = o.floor * COURSES_PER_FLOOR + (o.c0 + o.c1) / 2;
        return {
            ...wallPose(o.wall, u, BASE_Y + rowMid * COURSE_H),
            w: (o.i1 - o.i0 + 1) * len,
            h: (o.c1 - o.c0) * COURSE_H,
            door: !!o.door,
        };
    });
}

type V3 = [number, number, number];
export type Segment = [V3, V3];

/** Трубы: стояки и горизонтальные разводки внутри коробки */
export const PIPES: Segment[] = [
    [[-4, 0.4, -3.4], [-4, 5.9, -3.4]],
    [[3.5, 0.4, -3.4], [3.5, 5.9, -3.4]],
    [[-4, 0.7, -3.4], [3.5, 0.7, -3.4]],
    [[3.5, 0.7, -3.4], [3.5, 0.7, 3.4]],
    [[-4, 3.6, -3.4], [3.5, 3.6, -3.4]],
    [[3.5, 3.6, -3.4], [3.5, 3.6, 3.4]],
    [[-4, 3.6, -3.4], [-4, 3.6, 3.4]],
    [[-1, 0.4, -3.4], [-1, 0.7, 1.5]],
];

/** Проводка вдоль фасадов с отводами к окнам */
export const WIRES: Segment[] = [
    [[-4.5, 3.0, 3.55], [4.5, 3.0, 3.55]],
    [[-3, 3.0, 3.55], [-3, 2.6, 3.55]],
    [[0, 3.0, 3.55], [0, 2.6, 3.55]],
    [[3, 3.0, 3.55], [3, 2.6, 3.55]],
    [[-4.5, 6.0, 3.55], [4.5, 6.0, 3.55]],
    [[-3, 6.0, 3.55], [-3, 5.6, 3.55]],
    [[0, 6.0, 3.55], [0, 5.6, 3.55]],
    [[3, 6.0, 3.55], [3, 5.6, 3.55]],
    [[-4.5, 0.5, 3.55], [-4.5, 6.0, 3.55]],
    [[-4.5, 3.0, -3.55], [4.5, 3.0, -3.55]],
    [[-3, 3.0, -3.55], [-3, 2.6, -3.55]],
    [[3, 3.0, -3.55], [3, 2.6, -3.55]],
    [[-4.5, 6.0, -3.55], [4.5, 6.0, -3.55]],
    [[-3, 6.0, -3.55], [-3, 5.6, -3.55]],
    [[0, 6.0, -3.55], [0, 5.6, -3.55]],
    [[3, 6.0, -3.55], [3, 5.6, -3.55]],
    [[4.5, 3.0, -3.55], [4.5, 3.0, 3.55]],
    [[4.5, 6.0, -3.55], [4.5, 6.0, 3.55]],
];
