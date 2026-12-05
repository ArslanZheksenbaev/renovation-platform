'use client';

import { useEffect, useRef, useState } from 'react';
import { Canvas, useFrame, useThree } from '@react-three/fiber';
import { Grid } from '@react-three/drei';
import * as THREE from 'three';
import type { MotionValue } from 'framer-motion';
import { createHouse } from './house';
import { readPalette, type Palette } from './scenePalette';

interface Props {
    progress: MotionValue<number>;
    /** Облёт камеры по прогрессу и параллакс от мыши (desktop без reduced-motion) */
    interactive: boolean;
}

const DEG = Math.PI / 180;
const LOOK_AT = new THREE.Vector3(0, 3.8, 0);

function Stage({ progress, interactive }: Props) {
    const invalidate = useThree((s) => s.invalidate);
    const [house] = useState(() => createHouse());
    const [pal] = useState<Palette>(() => readPalette());
    const [themeTick, setThemeTick] = useState(0);
    const mouse = useRef({ tx: 0, ty: 0, x: 0, y: 0 });

    useEffect(() => () => house.dispose(), [house]);

    // Смена темы: пересчитать палитру и перерисовать
    useEffect(() => {
        const mo = new MutationObserver(() => {
            readPalette(pal);
            setThemeTick((n) => n + 1);
            invalidate();
        });
        mo.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
        return () => mo.disconnect();
    }, [pal, invalidate]);

    // Перерисовка при изменении прогресса и движении мыши
    useEffect(() => {
        invalidate();
        const off = progress.on('change', () => invalidate());
        return off;
    }, [progress, invalidate]);

    useEffect(() => {
        if (!interactive) return;
        const m = mouse.current;
        const onMove = (e: PointerEvent) => {
            m.tx = (e.clientX / window.innerWidth - 0.5) * 2;
            m.ty = (e.clientY / window.innerHeight - 0.5) * 2;
            invalidate();
        };
        window.addEventListener('pointermove', onMove, { passive: true });
        return () => window.removeEventListener('pointermove', onMove);
    }, [interactive, invalidate]);

    useFrame((state) => {
        const p = progress.get();
        house.update(p, pal);

        const m = mouse.current;
        let az = 25 * DEG;
        let el = 22 * DEG;
        if (interactive) {
            m.x += (m.tx - m.x) * 0.08;
            m.y += (m.ty - m.y) * 0.08;
            if (Math.abs(m.tx - m.x) > 1e-3 || Math.abs(m.ty - m.y) > 1e-3) state.invalidate();
            az = (-35 + 70 * p) * DEG + m.x * 3 * DEG;
            el = (20 + 6 * p) * DEG + m.y * 3 * DEG;
        }
        const aspect = state.size.width / Math.max(1, state.size.height);
        // квадратный и узкий кадр (телефон) — камера дальше, чтобы кровля не упиралась в рамку
        const dist = (aspect < 1.15 ? 27 : 24) / Math.min(1, aspect);
        state.camera.position.set(
            LOOK_AT.x + dist * Math.sin(az) * Math.cos(el),
            LOOK_AT.y + dist * Math.sin(el),
            LOOK_AT.z + dist * Math.cos(az) * Math.cos(el),
        );
        state.camera.lookAt(LOOK_AT);
    });

    return (
        <>
            <ambientLight intensity={0.8} />
            <directionalLight
                position={[8, 14, 10]}
                intensity={2.2}
                castShadow
                shadow-mapSize={[1024, 1024]}
                shadow-camera-left={-14}
                shadow-camera-right={14}
                shadow-camera-top={14}
                shadow-camera-bottom={-14}
                shadow-camera-near={1}
                shadow-camera-far={50}
                shadow-bias={-0.0005}
            />
            <Grid
                key={themeTick}
                position={[0, 0.002, 0]}
                args={[24, 24]}
                cellSize={1}
                cellThickness={0.6}
                cellColor={pal.divider.clone()}
                sectionSize={4}
                sectionThickness={1}
                sectionColor={pal.border.clone()}
                fadeDistance={34}
                fadeStrength={1.5}
            />
            <mesh rotation={[-Math.PI / 2, 0, 0]} position={[0, 0.004, 0]} receiveShadow>
                <planeGeometry args={[24, 24]} />
                <shadowMaterial transparent opacity={0.2} />
            </mesh>
            <primitive object={house.group} />
        </>
    );
}

export default function HouseScene({ progress, interactive }: Props) {
    return (
        <Canvas
            dpr={[1, 1.75]}
            frameloop="demand"
            shadows="percentage"
            camera={{ fov: 35, near: 0.5, far: 120, position: [0, 9, 24] }}
            style={{ position: 'absolute', inset: 0, pointerEvents: 'none' }}
        >
            <Stage progress={progress} interactive={interactive} />
        </Canvas>
    );
}
