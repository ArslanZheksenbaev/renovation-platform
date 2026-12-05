import React from 'react';
import Image from 'next/image';
import styles from './landing.module.css';

/** Кадр готового 3D-дома: заглушка сцены (светлая/тёмная тема переключаются через CSS) */
export function HousePoster({ eager = false }: { eager?: boolean }) {
    const sizes = '(min-width: 1024px) 40vw, 100vw';
    return (
        <>
            <Image
                src="/landing/house-poster.jpg"
                alt=""
                width={983}
                height={780}
                sizes={sizes}
                className={`${styles.poster} ${styles.posterLight}`}
                {...(eager ? { fetchPriority: 'high' as const, loading: 'eager' as const } : { loading: 'lazy' as const })}
            />
            <Image
                src="/landing/house-poster-dark.jpg"
                alt=""
                width={983}
                height={780}
                sizes={sizes}
                loading="lazy"
                className={`${styles.poster} ${styles.posterDark}`}
            />
        </>
    );
}

