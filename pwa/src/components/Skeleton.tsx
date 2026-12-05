import React from 'react';
import styles from './Skeleton.module.css';

interface SkeletonProps {
    width?: string | number;
    height?: string | number;
    borderRadius?: string | number;
    className?: string;
}

export function Skeleton({ width = '100%', height = 14, borderRadius, className }: SkeletonProps) {
    return (
        <div
            className={`${styles.skeleton} ${className ?? ''}`}
            style={{ width, height, borderRadius }}
        />
    );
}

export function OrderCardSkeleton() {
    return (
        <div className={styles.card}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <Skeleton width={80} height={24} borderRadius={999} />
                <Skeleton width={90} height={16} />
            </div>
            <Skeleton height={18} className={styles.lineMed} />
            <Skeleton height={14} className={styles.lineFull} />
            <div style={{ display: 'flex', gap: 12 }}>
                <Skeleton width={100} height={14} />
                <Skeleton width={120} height={14} />
            </div>
        </div>
    );
}

export function ProfileSkeleton() {
    return (
        <div className={styles.card} style={{ alignItems: 'center', padding: 24 }}>
            <Skeleton width={80} height={80} borderRadius={999} />
            <Skeleton width={140} height={20} />
            <Skeleton width={100} height={16} />
        </div>
    );
}
