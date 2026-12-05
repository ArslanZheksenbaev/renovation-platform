'use client';

import React from 'react';
import { motion } from 'framer-motion';
import { useReducedMotion } from './useBuildProgress';

type Tag = 'div' | 'article' | 'li' | 'section';

interface RevealProps {
    as?: Tag;
    /** Порядковый номер для stagger */
    index?: number;
    /** Шаг stagger, с */
    step?: number;
    y?: number;
    className?: string;
    children: React.ReactNode;
}

const TAGS = { div: motion.div, article: motion.article, li: motion.li, section: motion.section } as const;

/** Появление при входе во вьюпорт: только opacity + transform, размеры не меняются. При reduced-motion элемент сразу виден. */
export function Reveal({ as = 'div', index = 0, step = 0.1, y = 20, className, children }: RevealProps) {
    const reduced = useReducedMotion();
    const Tag = TAGS[as];
    return (
        <Tag
            className={className}
            initial={{ opacity: 0, y }}
            animate={reduced ? { opacity: 1, y: 0, transition: { duration: 0 } } : undefined}
            whileInView={reduced ? undefined : { opacity: 1, y: 0 }}
            viewport={{ once: true, amount: 0.3 }}
            transition={{ duration: 0.5, ease: 'easeOut', delay: index * step }}
        >
            {children}
        </Tag>
    );
}
