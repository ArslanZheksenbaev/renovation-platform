'use client';

import React from 'react';
import Link from 'next/link';
import styles from './Button.module.css';

export type ButtonVariant = 'primary' | 'accent' | 'secondary' | 'outline' | 'ghost' | 'danger';

interface ButtonProps {
    children: React.ReactNode;
    onClick?: (e: React.MouseEvent<HTMLButtonElement>) => void;
    /** outline — синоним secondary (белая кнопка с рамкой), оставлен для совместимости */
    variant?: ButtonVariant;
    size?: 'sm' | 'md' | 'lg';
    fullWidth?: boolean;
    disabled?: boolean;
    isLoading?: boolean;
    /** Текст на время загрузки; по умолчанию «Загрузка…» */
    loadingText?: string;
    type?: 'button' | 'submit';
    /** Ссылка: кнопка рендерится как <Link> */
    href?: string;
    icon?: React.ReactNode;
    className?: string;
    style?: React.CSSProperties;
    title?: string;
    'aria-label'?: string;
}

export function Button({
    children,
    onClick,
    variant = 'primary',
    size = 'md',
    fullWidth = false,
    disabled = false,
    isLoading = false,
    loadingText = 'Загрузка…',
    type = 'button',
    href,
    icon,
    className = '',
    style,
    title,
    'aria-label': ariaLabel,
}: ButtonProps) {
    const cls = [
        styles.button,
        styles[variant === 'outline' ? 'secondary' : variant],
        styles[size],
        fullWidth ? styles.fullWidth : '',
        className,
    ].join(' ');

    const content = isLoading ? (
        <>
            <span className={styles.spinner} aria-hidden />
            <span>{loadingText}</span>
        </>
    ) : (
        <>
            {icon}
            {children}
        </>
    );

    if (href && !disabled) {
        return (
            <Link href={href} className={cls} style={style} title={title} aria-label={ariaLabel}>
                {content}
            </Link>
        );
    }

    return (
        <button
            type={type}
            className={cls}
            onClick={onClick}
            disabled={disabled || isLoading}
            aria-busy={isLoading || undefined}
            style={style}
            title={title}
            aria-label={ariaLabel}
        >
            {content}
        </button>
    );
}

export default Button;
