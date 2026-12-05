'use client';

import React from 'react';
import styles from './Avatar.module.css';

interface AvatarProps {
    name?: string;
    src?: string;
    size?: 'sm' | 'md' | 'lg' | 'xl';
    /** extra className */
    className?: string;
}

const SIZE_MAP = { sm: 32, md: 40, lg: 64, xl: 96 };
const FONT_MAP = { sm: 12, md: 14, lg: 22, xl: 32 };

function getInitials(name: string | undefined): string {
    if (!name) return '?';
    return name
        .split(' ')
        .slice(0, 2)
        .map(n => n[0]?.toUpperCase() ?? '')
        .join('');
}

export function Avatar({ name, src, size = 'md', className }: AvatarProps) {
    const px = SIZE_MAP[size];
    const fs = FONT_MAP[size];

    if (src) {
        return (
            <div
                className={`${styles.avatar} ${className ?? ''}`}
                style={{ width: px, height: px }}
            >
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={src} alt={name ?? 'avatar'} className={styles.img} />
            </div>
        );
    }

    return (
        <div
            className={`${styles.avatar} ${styles.initials} ${className ?? ''}`}
            style={{ width: px, height: px, fontSize: fs }}
        >
            {getInitials(name)}
        </div>
    );
}
