'use client';

import React from 'react';
import { focusInitial, trapFocus } from '@/lib/focusTrap';
import styles from './Modal.module.css';

interface ModalProps {
    isOpen: boolean;
    onClose: () => void;
    title?: string;
    children: React.ReactNode;
    /** Prevent close on backdrop click */
    persistent?: boolean;
    /** sm 420px (подтверждения), md 560px (формы), lg 760px (документы) */
    size?: 'sm' | 'md' | 'lg';
}

export function Modal({ isOpen, onClose, title, children, persistent, size = 'md' }: ModalProps) {
    const sheetRef = React.useRef<HTMLDivElement>(null);
    React.useEffect(() => {
        if (!isOpen) return;
        const onKey = (e: KeyboardEvent) => {
            if (e.key === 'Escape' && !persistent) onClose();
            else if (e.key === 'Tab') trapFocus(e, sheetRef.current);
        };
        document.addEventListener('keydown', onKey);
        const prev = document.body.style.overflow;
        document.body.style.overflow = 'hidden';
        const restoreFocus = focusInitial(sheetRef.current);
        return () => {
            restoreFocus();
            document.removeEventListener('keydown', onKey);
            document.body.style.overflow = prev;
        };
    }, [isOpen, persistent, onClose]);

    if (!isOpen) return null;

    return (
        <div
            className={styles.overlay}
            onClick={persistent ? undefined : onClose}
        >
            <div
                className={`${styles.sheet} ${styles[size]}`}
                ref={sheetRef}
                tabIndex={-1}
                role="dialog"
                aria-modal="true"
                aria-label={title}
                onClick={e => e.stopPropagation()}
            >
                {title && (
                    <div className={styles.header}>
                        <h3 className={styles.title}>{title}</h3>
                        {!persistent && (
                            <button className={styles.closeBtn} onClick={onClose} aria-label="Закрыть">✕</button>
                        )}
                    </div>
                )}
                <div className={styles.body}>{children}</div>
            </div>
        </div>
    );
}

// ─── Confirm Modal ─────────────────────────────────────────────────────────────
interface ConfirmModalProps {
    isOpen: boolean;
    onClose: () => void;
    onConfirm: () => void;
    title: string;
    message: string;
    confirmLabel?: string;
    cancelLabel?: string;
    destructive?: boolean;
    isLoading?: boolean;
}

export function ConfirmModal({
    isOpen, onClose, onConfirm,
    title, message,
    confirmLabel = 'Подтвердить',
    cancelLabel = 'Отмена',
    destructive = false,
    isLoading = false,
}: ConfirmModalProps) {
    return (
        <Modal isOpen={isOpen} onClose={onClose} title={title} size="sm">
            <p className={styles.confirmMessage}>{message}</p>
            <div className={styles.confirmActions}>
                <button
                    className={`${styles.confirmBtn} ${destructive ? styles.confirmBtnDanger : styles.confirmBtnPrimary}`}
                    onClick={onConfirm}
                    disabled={isLoading}
                >
                    {isLoading ? '...' : confirmLabel}
                </button>
                <button className={styles.cancelBtn} onClick={onClose} disabled={isLoading}>
                    {cancelLabel}
                </button>
            </div>
        </Modal>
    );
}
