'use client';

import React from 'react';
import styles from './ErrorBoundary.module.css';

interface State { hasError: boolean; message: string; }

export class ErrorBoundary extends React.Component<
    { children: React.ReactNode; fallback?: React.ReactNode },
    State
> {
    state: State = { hasError: false, message: '' };

    static getDerivedStateFromError(error: Error): State {
        return { hasError: true, message: error.message };
    }

    componentDidCatch(error: Error, info: React.ErrorInfo) {
        console.error('[ErrorBoundary]', error, info);
    }

    render() {
        if (this.state.hasError) {
            if (this.props.fallback) return this.props.fallback;
            return (
                <div className={styles.container}>
                    <div className={styles.icon}>💥</div>
                    <h2 className={styles.title}>Что-то пошло не так</h2>
                    <p className={styles.message}>{this.state.message}</p>
                    <button
                        className={styles.retry}
                        onClick={() => this.setState({ hasError: false, message: '' })}
                    >
                        Попробовать снова
                    </button>
                </div>
            );
        }
        return this.props.children;
    }
}
