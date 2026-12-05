'use client';

import React, { useId, useRef, useState } from 'react';
import Link from 'next/link';
import { AlertCircle, AlertTriangle, Check, CheckCircle2, ChevronRight, Copy, Eye, EyeOff, Info } from 'lucide-react';
import { statusMeta, type BadgeTone, type StatusKind } from '@/utils/statuses';
import styles from './ui.module.css';

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');

// ─── Badge ──────────────────────────────────────────────────────────────────
export function Badge({
    tone = 'neutral',
    size = 'md',
    icon,
    children,
    className,
}: {
    tone?: BadgeTone;
    size?: 'sm' | 'md';
    icon?: React.ReactNode;
    children: React.ReactNode;
    className?: string;
}) {
    return (
        <span className={cx(styles.badge, size === 'sm' && styles.badgeSm, styles[`tone-${tone}`], className)}>
            {icon}
            {children}
        </span>
    );
}

/** Бейдж статуса с едиными цветами (utils/statuses) */
export function StatusPill({ kind, status, size }: { kind: StatusKind; status: string | null | undefined; size?: 'sm' | 'md' }) {
    const meta = statusMeta(kind, status);
    return <Badge tone={meta.tone} size={size}>{meta.label}</Badge>;
}

// ─── Card ───────────────────────────────────────────────────────────────────
export function Card({
    title,
    subtitle,
    icon,
    actions,
    compact,
    flush,
    interactive,
    className,
    children,
    as: Tag = 'section',
}: {
    title?: React.ReactNode;
    subtitle?: React.ReactNode;
    icon?: React.ReactNode;
    actions?: React.ReactNode;
    compact?: boolean;
    flush?: boolean;
    interactive?: boolean;
    className?: string;
    children?: React.ReactNode;
    as?: 'section' | 'article' | 'div' | 'aside';
}) {
    return (
        <Tag className={cx(styles.card, compact && styles.cardCompact, flush && styles.cardFlush, interactive && styles.cardInteractive, className)}>
            {(title || actions) && (
                <div className={styles.cardHeader}>
                    <div>
                        {title && <h2 className={styles.cardTitle}>{icon}{title}</h2>}
                        {subtitle && <p className={styles.cardSubtitle}>{subtitle}</p>}
                    </div>
                    {actions}
                </div>
            )}
            {children}
        </Tag>
    );
}

// ─── Page header ────────────────────────────────────────────────────────────
export interface Crumb {
    label: string;
    href?: string;
}

export function PageHeader({
    title,
    subtitle,
    crumbs,
    meta,
    actions,
}: {
    title: React.ReactNode;
    subtitle?: React.ReactNode;
    crumbs?: Crumb[];
    meta?: React.ReactNode;
    actions?: React.ReactNode;
}) {
    return (
        <div className={styles.pageHeader}>
            <div className={styles.pageHeaderText}>
                {crumbs && crumbs.length > 0 && (
                    <nav className={styles.breadcrumbs} aria-label="Навигация">
                        {crumbs.map((c, i) => (
                            <React.Fragment key={i}>
                                {i > 0 && <ChevronRight size={14} />}
                                {c.href ? <Link href={c.href}>{c.label}</Link> : <span>{c.label}</span>}
                            </React.Fragment>
                        ))}
                    </nav>
                )}
                {meta && <div className={styles.pageMeta}>{meta}</div>}
                {title && <h1 className={styles.pageTitle}>{title}</h1>}
                {subtitle && <p className={styles.pageSubtitle}>{subtitle}</p>}
            </div>
            {actions && <div className={styles.pageActions}>{actions}</div>}
        </div>
    );
}

// ─── KPI ────────────────────────────────────────────────────────────────────
export function KpiGrid({ children }: { children: React.ReactNode }) {
    return <section className={styles.kpiGrid}>{children}</section>;
}

export function Kpi({ label, value, hint, tone }: { label: string; value: React.ReactNode; hint?: string; tone?: 'info' | 'warning' | 'danger' | 'success' }) {
    return (
        <div className={styles.kpi}>
            <span className={styles.kpiLabel}>{label}</span>
            <span className={cx(styles.kpiValue, tone && styles[`tone-${tone}`])}>{value}</span>
            {hint && <span className={styles.kpiHint}>{hint}</span>}
        </div>
    );
}

// ─── Progress ───────────────────────────────────────────────────────────────
export function Progress({
    label,
    value,
    color = 'success',
    showValue = true,
}: {
    label?: React.ReactNode;
    value: number;
    color?: 'success' | 'primary' | 'accent' | 'warning' | 'danger';
    showValue?: boolean;
}) {
    const v = Math.max(0, Math.min(100, Math.round(value)));
    return (
        <div className={styles.progress}>
            {(label || showValue) && (
                <div className={styles.progressHead}>
                    <span className={styles.progressLabel}>{label}</span>
                    {showValue && <span className={styles.progressValue}>{v}%</span>}
                </div>
            )}
            <div className={styles.progressTrack} role="progressbar" aria-valuenow={v} aria-valuemin={0} aria-valuemax={100}>
                <div className={cx(styles.progressFill, styles[`fill-${color}`])} style={{ width: `${v}%` }} />
            </div>
        </div>
    );
}

// ─── Banner ─────────────────────────────────────────────────────────────────
const BANNER_ICONS = {
    info: <Info size={18} />,
    warning: <AlertTriangle size={18} />,
    danger: <AlertCircle size={18} />,
    success: <CheckCircle2 size={18} />,
    neutral: <Info size={18} />,
};

export function Banner({
    tone = 'info',
    title,
    icon,
    action,
    children,
    className,
}: {
    tone?: 'info' | 'warning' | 'danger' | 'success' | 'neutral';
    title?: React.ReactNode;
    icon?: React.ReactNode;
    action?: React.ReactNode;
    children?: React.ReactNode;
    className?: string;
}) {
    return (
        <div className={cx(styles.banner, styles[`banner-${tone}`], className)} role={tone === 'danger' ? 'alert' : 'status'}>
            {icon ?? BANNER_ICONS[tone]}
            <div className={styles.bannerBody}>
                {title && <span className={styles.bannerTitle}>{title}</span>}
                {children && <span>{children}</span>}
            </div>
            {action && <div className={styles.bannerAction}>{action}</div>}
        </div>
    );
}

// ─── Copy / hash ────────────────────────────────────────────────────────────
export function CopyButton({ value, label = 'Копировать' }: { value: string; label?: string }) {
    const [copied, setCopied] = useState(false);
    return (
        <button
            type="button"
            className={cx(styles.copyButton, copied && styles.copied)}
            onClick={async () => {
                try {
                    await navigator.clipboard.writeText(value);
                    setCopied(true);
                    setTimeout(() => setCopied(false), 1800);
                } catch {
                    // Буфер обмена недоступен (http, нет разрешения)
                }
            }}
        >
            {copied ? <Check size={14} /> : <Copy size={14} />}
            {copied ? 'Скопировано' : label}
        </button>
    );
}

/** Блок SHA-256 / номера документа моноширинным шрифтом с кнопкой копирования */
export function HashBlock({ label, value }: { label: string; value: string | null | undefined }) {
    if (!value) return null;
    return (
        <div className={styles.hash}>
            <div className={styles.hashText}>
                <span className={styles.hashLabel}>{label}</span>
                <code className={styles.hashValue} title={value}>{value}</code>
            </div>
            <CopyButton value={value} />
        </div>
    );
}

// ─── Form fields ────────────────────────────────────────────────────────────
interface FieldShellProps {
    label?: React.ReactNode;
    hint?: React.ReactNode;
    error?: string;
    required?: boolean;
    children: (id: string, describedBy?: string) => React.ReactNode;
    className?: string;
}

export function FieldShell({ label, hint, error, required, children, className }: FieldShellProps) {
    const id = useId();
    const describedBy = error || hint ? `${id}-desc` : undefined;
    return (
        <div className={cx(styles.field, className)}>
            {label && (
                <label htmlFor={id} className={styles.label}>
                    {label}{required && <span className={styles.required}>*</span>}
                </label>
            )}
            {children(id, describedBy)}
            {error ? (
                <span id={describedBy} className={styles.error}>{error}</span>
            ) : hint ? (
                <span id={describedBy} className={styles.hint}>{hint}</span>
            ) : null}
        </div>
    );
}

type InputProps = React.InputHTMLAttributes<HTMLInputElement> & {
    label?: React.ReactNode;
    hint?: React.ReactNode;
    error?: string;
    mono?: boolean;
    addon?: React.ReactNode;
};

export const Input = React.forwardRef<HTMLInputElement, InputProps>(function Input(
    { label, hint, error, mono, addon, className, required, ...rest },
    ref,
) {
    return (
        <FieldShell label={label} hint={hint} error={error} required={required} className={className}>
            {(id, describedBy) => {
                const control = (
                    <input
                        ref={ref}
                        id={id}
                        aria-invalid={!!error}
                        aria-describedby={describedBy}
                        required={required}
                        className={cx(styles.control, mono && styles.controlMono, error && styles.controlError)}
                        {...rest}
                    />
                );
                return addon ? <div className={styles.controlWrap}>{control}<span className={styles.controlAddon}>{addon}</span></div> : control;
            }}
        </FieldShell>
    );
});

export const PasswordInput = React.forwardRef<HTMLInputElement, Omit<InputProps, 'type' | 'addon'>>(function PasswordInput(props, ref) {
    const [visible, setVisible] = useState(false);
    const { label, hint, error, className, required, ...rest } = props;
    return (
        <FieldShell label={label} hint={hint} error={error} required={required} className={className}>
            {(id, describedBy) => (
                <div className={styles.controlWrap}>
                    <input
                        ref={ref}
                        id={id}
                        type={visible ? 'text' : 'password'}
                        aria-invalid={!!error}
                        aria-describedby={describedBy}
                        required={required}
                        className={cx(styles.control, error && styles.controlError)}
                        {...rest}
                    />
                    <button
                        type="button"
                        className={styles.controlAddon}
                        aria-label={visible ? 'Скрыть пароль' : 'Показать пароль'}
                        onClick={() => setVisible((v) => !v)}
                    >
                        {visible ? <EyeOff size={18} /> : <Eye size={18} />}
                    </button>
                </div>
            )}
        </FieldShell>
    );
});

type TextareaProps = React.TextareaHTMLAttributes<HTMLTextAreaElement> & { label?: React.ReactNode; hint?: React.ReactNode; error?: string };

export const Textarea = React.forwardRef<HTMLTextAreaElement, TextareaProps>(function Textarea(
    { label, hint, error, className, required, ...rest },
    ref,
) {
    return (
        <FieldShell label={label} hint={hint} error={error} required={required} className={className}>
            {(id, describedBy) => (
                <textarea
                    ref={ref}
                    id={id}
                    aria-invalid={!!error}
                    aria-describedby={describedBy}
                    required={required}
                    className={cx(styles.control, error && styles.controlError)}
                    {...rest}
                />
            )}
        </FieldShell>
    );
});

type SelectProps = React.SelectHTMLAttributes<HTMLSelectElement> & { label?: React.ReactNode; hint?: React.ReactNode; error?: string };

export const Select = React.forwardRef<HTMLSelectElement, SelectProps>(function Select(
    { label, hint, error, className, required, children, ...rest },
    ref,
) {
    return (
        <FieldShell label={label} hint={hint} error={error} required={required} className={className}>
            {(id, describedBy) => (
                <select
                    ref={ref}
                    id={id}
                    aria-invalid={!!error}
                    aria-describedby={describedBy}
                    required={required}
                    className={cx(styles.control, error && styles.controlError)}
                    {...rest}
                >
                    {children}
                </select>
            )}
        </FieldShell>
    );
});

export const Checkbox = React.forwardRef<HTMLInputElement, React.InputHTMLAttributes<HTMLInputElement> & { label: React.ReactNode; error?: string }>(
    function Checkbox({ label, error, className, ...rest }, ref) {
        return (
            <div className={cx(styles.field, className)}>
                <label className={styles.checkbox}>
                    <input ref={ref} type="checkbox" aria-invalid={!!error} {...rest} />
                    <span>{label}</span>
                </label>
                {error && <span className={styles.error}>{error}</span>}
            </div>
        );
    },
);

// ─── OTP (6 cells) ──────────────────────────────────────────────────────────
export function OtpInput({
    value,
    onChange,
    length = 6,
    error,
    autoFocus,
    disabled,
}: {
    value: string;
    onChange: (v: string) => void;
    length?: number;
    error?: boolean;
    autoFocus?: boolean;
    disabled?: boolean;
}) {
    const refs = useRef<(HTMLInputElement | null)[]>([]);
    const digits = Array.from({ length }, (_, i) => value[i] ?? '');

    const setAt = (i: number, d: string) => {
        const next = digits.slice();
        next[i] = d;
        onChange(next.join('').slice(0, length));
    };

    return (
        <div className={cx(styles.otp, error && styles.otpError)} role="group" aria-label="Код из SMS">
            {digits.map((d, i) => (
                <input
                    key={i}
                    ref={(el) => { refs.current[i] = el; }}
                    className={cx(styles.otpCell, d && styles.otpFilled)}
                    inputMode="numeric"
                    autoComplete={i === 0 ? 'one-time-code' : 'off'}
                    maxLength={1}
                    value={d}
                    placeholder="•"
                    disabled={disabled}
                    autoFocus={autoFocus && i === 0}
                    aria-label={`Цифра ${i + 1}`}
                    onChange={(e) => {
                        const v = e.target.value.replace(/\D/g, '');
                        if (!v) return setAt(i, '');
                        if (v.length > 1) {
                            // Вставка всего кода в одну ячейку
                            onChange((value.slice(0, i) + v).slice(0, length));
                            refs.current[Math.min(length - 1, i + v.length)]?.focus();
                            return;
                        }
                        setAt(i, v);
                        refs.current[i + 1]?.focus();
                    }}
                    onKeyDown={(e) => {
                        if (e.key === 'Backspace' && !digits[i] && i > 0) refs.current[i - 1]?.focus();
                    }}
                    onPaste={(e) => {
                        const v = e.clipboardData.getData('text').replace(/\D/g, '').slice(0, length);
                        if (v) {
                            e.preventDefault();
                            onChange(v);
                            refs.current[Math.min(length - 1, v.length)]?.focus();
                        }
                    }}
                />
            ))}
        </div>
    );
}

// ─── Chips / tabs ───────────────────────────────────────────────────────────
export function Chips<T extends string>({
    options,
    value,
    onChange,
}: {
    options: { value: T; label: React.ReactNode }[];
    value: T;
    onChange: (v: T) => void;
}) {
    return (
        <div className={styles.chips} role="tablist">
            {options.map((o) => (
                <button
                    key={o.value}
                    type="button"
                    role="tab"
                    aria-selected={value === o.value}
                    className={cx(styles.chip, value === o.value && styles.chipActive)}
                    onClick={() => onChange(o.value)}
                >
                    {o.label}
                </button>
            ))}
        </div>
    );
}

export function Tabs<T extends string>({
    options,
    value,
    onChange,
}: {
    options: { value: T; label: React.ReactNode; href?: string }[];
    value: T;
    onChange?: (v: T) => void;
}) {
    return (
        <div className={styles.tabs} role="tablist">
            {options.map((o) =>
                o.href ? (
                    <Link key={o.value} href={o.href} role="tab" aria-selected={value === o.value} className={cx(styles.tab, value === o.value && styles.tabActive)}>
                        {o.label}
                    </Link>
                ) : (
                    <button
                        key={o.value}
                        type="button"
                        role="tab"
                        aria-selected={value === o.value}
                        className={cx(styles.tab, value === o.value && styles.tabActive)}
                        onClick={() => onChange?.(o.value)}
                    >
                        {o.label}
                    </button>
                ),
            )}
        </div>
    );
}

// ─── Definition list ────────────────────────────────────────────────────────
export function DefinitionList({ items }: { items: { term: React.ReactNode; value: React.ReactNode }[] }) {
    return (
        <dl className={styles.dl}>
            {items.map((it, i) => (
                <React.Fragment key={i}>
                    <dt>{it.term}</dt>
                    <dd>{it.value ?? '—'}</dd>
                </React.Fragment>
            ))}
        </dl>
    );
}

// ─── Stepper ────────────────────────────────────────────────────────────────
export function Stepper({ steps, current }: { steps: string[]; current: number }) {
    return (
        <ol className={styles.stepper}>
            {steps.map((s, i) => (
                <li key={s} className={cx(styles.step, i < current && styles.stepDone, i === current && styles.stepCurrent)}>
                    <span className={styles.stepDot}>{i < current ? <Check size={14} /> : i + 1}</span>
                    <span className={styles.stepLabel}>{s}</span>
                </li>
            ))}
        </ol>
    );
}

// ─── Empty state / loaders ──────────────────────────────────────────────────
export function Empty({
    icon,
    title,
    text,
    action,
}: {
    icon?: React.ReactNode;
    title: string;
    text?: React.ReactNode;
    action?: React.ReactNode;
}) {
    return (
        <div className={styles.empty}>
            {icon && <span className={styles.emptyIcon}>{icon}</span>}
            <span className={styles.emptyTitle}>{title}</span>
            {text && <p className={styles.emptyText}>{text}</p>}
            {action && <div className={styles.emptyAction}>{action}</div>}
        </div>
    );
}

export function Spinner() {
    return <span className={styles.spinner} role="status" aria-label="Загрузка" />;
}

export function PageLoader() {
    return (
        <div className={styles.pageLoader}>
            <Spinner />
        </div>
    );
}

// ─── Table ──────────────────────────────────────────────────────────────────
export function Table({ children, clickable }: { children: React.ReactNode; clickable?: boolean }) {
    return (
        <div className={styles.tableWrap}>
            <table className={cx(styles.table, clickable && styles.tableClickable)}>{children}</table>
        </div>
    );
}

// ─── Layout helpers ─────────────────────────────────────────────────────────
export const layout = {
    grid2: styles.grid2,
    grid3: styles.grid3,
    sidebar: styles.layoutSidebar,
    stack: styles.stack,
    stackLg: styles.stackLg,
    sticky: styles.sticky,
    num: styles.num,
};

export { cx };
