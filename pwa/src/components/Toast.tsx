'use client';

import React, { useEffect, useState, createContext, useContext, useCallback } from 'react';
import { AlertTriangle, CheckCircle2, Info, XCircle } from 'lucide-react';
import styles from './Toast.module.css';

// ─── Types ─────────────────────────────────────────────────────────────────────
export type ToastType = 'success' | 'error' | 'warning' | 'info';

interface Toast {
    id: string;
    message: string;
    type: ToastType;
    duration?: number;
}

interface ToastContextValue {
    toast: (message: string, type?: ToastType, duration?: number) => void;
    success: (message: string) => void;
    error: (message: string) => void;
    warning: (message: string) => void;
    info: (message: string) => void;
}

// ─── Context ───────────────────────────────────────────────────────────────────
const ToastContext = createContext<ToastContextValue | null>(null);

export function useToast(): ToastContextValue {
    const ctx = useContext(ToastContext);
    if (!ctx) throw new Error('useToast must be used inside <ToastProvider>');
    return ctx;
}

// ─── Single Toast item ────────────────────────────────────────────────────────
const ICONS: Record<ToastType, React.ReactNode> = {
    success: <CheckCircle2 size={18} />,
    error: <XCircle size={18} />,
    warning: <AlertTriangle size={18} />,
    info: <Info size={18} />,
};

function ToastItem({ toast, onRemove }: { toast: Toast; onRemove: (id: string) => void }) {
    const [visible, setVisible] = useState(false);

    useEffect(() => {
        // trigger enter animation
        requestAnimationFrame(() => setVisible(true));

        const duration = toast.duration ?? 3500;
        const timer = setTimeout(() => {
            setVisible(false);
            setTimeout(() => onRemove(toast.id), 300);
        }, duration);

        return () => clearTimeout(timer);
    }, [toast, onRemove]);

    return (
        <div
            className={`${styles.toast} ${styles[toast.type]} ${visible ? styles.toastVisible : ''}`}
            onClick={() => { setVisible(false); setTimeout(() => onRemove(toast.id), 300); }}
        >
            <span className={styles.toastIcon}>{ICONS[toast.type]}</span>
            <span className={styles.toastMessage}>{toast.message}</span>
        </div>
    );
}

// ─── Provider ─────────────────────────────────────────────────────────────────
export function ToastProvider({ children }: { children: React.ReactNode }) {
    const [toasts, setToasts] = useState<Toast[]>([]);

    const remove = useCallback((id: string) => {
        setToasts(prev => prev.filter(t => t.id !== id));
    }, []);

    const add = useCallback((message: string, type: ToastType = 'info', duration?: number) => {
        const id = Math.random().toString(36).slice(2);
        setToasts(prev => [...prev.slice(-4), { id, message, type, duration }]);
    }, []);

    const value: ToastContextValue = {
        toast: add,
        success: (m) => add(m, 'success'),
        error: (m) => add(m, 'error'),
        warning: (m) => add(m, 'warning'),
        info: (m) => add(m, 'info'),
    };

    return (
        <ToastContext.Provider value={value}>
            {children}
            <div className={styles.container}>
                {toasts.map(t => (
                    <ToastItem key={t.id} toast={t} onRemove={remove} />
                ))}
            </div>
        </ToastContext.Provider>
    );
}
