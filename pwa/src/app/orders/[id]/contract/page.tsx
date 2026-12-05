'use client';

import React, { useEffect, useMemo, useState } from 'react';
import Link from 'next/link';
import { useParams } from 'next/navigation';
import { ArrowLeft, CheckCircle2, Download, FileText, Loader2, Pencil, RefreshCw, Send, ShieldCheck, Undo2 } from 'lucide-react';
import { useAuthStore } from '@/store/auth';
import {
    useApproveContract,
    useContractChanges,
    useContractPdfUrl,
    useContracts,
    useCreateContract,
    useReopenContract,
    useRequestSignature,
    useUpdateContract,
    useVerifySignature,
} from '@/hooks/useContracts';
import { useOrder } from '@/hooks/useOrders';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { Banner, Card, Empty, Input, OtpInput, PageLoader, StatusPill, Textarea, cx } from '@/components/ui';
import { formatDateShort, formatDateTime, formatPrice, maskPhone } from '@/utils/format';
import { sortedMilestones } from '@/utils/orderInsights';
import {
    CONTRACT_FIELD_LABELS,
    type Contract,
    type ContractChange,
    type ContractEditableFields,
    type ContractParty,
    type ContractStatus,
} from '@/types/contract.types';
import type { Order } from '@/types/order.types';
import styles from './contract.module.css';

const REOPENABLE: ContractStatus[] = ['READY_FOR_GENERATION', 'PENDING_SIGN', 'CUSTOMER_SIGNED', 'BRIGADE_SIGNED'];
const CUSTOMER_FIELDS: (keyof ContractEditableFields)[] = ['customerFullName', 'customerIin', 'customerAddress'];
const BRIGADE_FIELDS: (keyof ContractEditableFields)[] = ['brigadeFullName', 'brigadeIin', 'brigadeCompanyName'];
const TERM_FIELDS: (keyof ContractEditableFields)[] = [
    'workDescription', 'workAddress', 'workCity', 'startDate', 'endDate', 'warrantyMonths', 'penaltyPercent', 'specialConditions',
];
const PARTY_LABELS: Record<ContractParty, string> = { CUSTOMER: 'Заказчик', BRIGADE: 'Бригада', SYSTEM: 'Система' };

type Changed = Map<string, { oldValue: string | null; by: ContractParty }>;

/** Бэкенд перечисляет незаполненные поля через запятую после двоеточия: "...: customerIin, startDate" */
function missingFieldLabels(message?: string): string[] {
    const list = message?.split(':').slice(1).join(':') ?? '';
    return list
        .split(',')
        .map((f) => f.trim())
        .filter(Boolean)
        .map((f) => CONTRACT_FIELD_LABELS[f as keyof ContractEditableFields] ?? f);
}

const IIN_RE = /^\d{12}$/;

function errorMessage(error: unknown): string | undefined {
    if (!error) return undefined;
    const e = error as { response?: { data?: { code?: string; message?: string } }; message?: string };
    switch (e.response?.data?.code) {
        case 'CONTRACT_008':
            return 'Другая сторона уже изменила договор. Мы загрузили новую версию — проверьте изменения и повторите.';
        case 'CONTRACT_009':
            return 'Договор изменился после отправки кода. Запросите новый код.';
        case 'CONTRACT_011': {
            const labels = missingFieldLabels(e.response.data.message);
            return labels.length
                ? `Договор заполнен не полностью — укажите: ${labels.join(', ')}. Нажмите «Править».`
                : 'Договор заполнен не полностью. Нажмите «Править» и заполните недостающие поля.';
        }
        case 'SMS_002':
            return 'Неверный код. Проверьте SMS и попробуйте ещё раз.';
        case 'SMS_001':
            return 'Срок действия кода истёк. Запросите новый.';
        case 'SMS_003':
        case 'SMS_005':
            return 'Превышен лимит попыток. Попробуйте позже.';
    }
    return e.response?.data?.message ?? e.message;
}

function formatValue(field: keyof ContractEditableFields, value: unknown): string {
    if (value === null || value === undefined || value === '') return '—';
    if (field === 'startDate' || field === 'endDate') return formatDateShort(String(value));
    if (field === 'warrantyMonths') return `${value} мес.`;
    if (field === 'penaltyPercent') return `${String(value).replace('.', ',')} % / день (до 10 %)`;
    return String(value);
}

function asInput(contract: Contract, field: keyof ContractEditableFields): string {
    const v = contract[field as keyof Contract];
    return v === null || v === undefined ? '' : String(v);
}

/** Поля, которые другая сторона изменила после моего последнего согласования: подсвечиваются со старым значением */
function changedForMe(changes: ContractChange[] | undefined, me: ContractParty | null): Changed {
    const result: Changed = new Map();
    if (!changes || !me) return result;
    let lastApproval = -1;
    changes.forEach((c, i) => {
        if (c.action === 'APPROVED' && c.authorRole === me) lastApproval = i;
    });
    changes.slice(lastApproval + 1).forEach((c) => {
        if (c.action !== 'EDITED' || c.authorRole === me) return;
        c.changes?.forEach((f) => {
            if (!result.has(f.field)) result.set(f.field, { oldValue: f.oldValue, by: c.authorRole });
        });
    });
    return result;
}

// ─── SMS signing ────────────────────────────────────────────────────────────
function SignModal({ orderId, contract, phone, phoneVerified, onClose }: { orderId: string; contract: Contract; phone?: string; phoneVerified: boolean; onClose: () => void }) {
    const [otp, setOtp] = useState('');
    const [sent, setSent] = useState(false);
    const [countdown, setCountdown] = useState(0);
    const request = useRequestSignature(orderId, contract.id);
    const verify = useVerifySignature(orderId, contract.id);

    useEffect(() => {
        if (countdown <= 0) return;
        const id = setTimeout(() => setCountdown((c) => c - 1), 1000);
        return () => clearTimeout(id);
    }, [countdown]);

    const send = () => request.mutate(undefined, { onSuccess: () => { setSent(true); setCountdown(60); setOtp(''); } });
    const sign = () => otp.length === 6 && verify.mutate(otp, { onSuccess: onClose });
    const err = errorMessage(request.error) ?? errorMessage(verify.error);

    return (
        <Modal isOpen onClose={onClose} title="Подписание договора по SMS" persistent={verify.isPending}>
            <p className="text-secondary">
                Код придёт на номер аккаунта{' '}
                <span className={cx('mono', styles.strong)}>{phone ? maskPhone(phone) : ''}</span>. Подпись SMS-кодом
                приравнивается к собственноручной согласно оферте. Вы подписываете ревизию {contract.revision}
                {contract.pdfSha256 && <> (SHA-256 <span className="mono">{contract.pdfSha256.slice(0, 8)}…</span>)</>}.
            </p>
            {!phoneVerified && (
                <p className="text-secondary">
                    Не ваш номер? <Link href="/profile/phone">Сменить</Link>
                </p>
            )}
            {sent ? (
                <div className={styles.otp}>
                    <OtpInput value={otp} onChange={setOtp} error={!!verify.error} autoFocus disabled={verify.isPending} />
                    <button type="button" className={styles.linkBtn} onClick={send} disabled={countdown > 0 || request.isPending}>
                        {countdown > 0 ? `Отправить код повторно через ${countdown} с` : 'Отправить код повторно'}
                    </button>
                </div>
            ) : null}
            {err && <Banner tone="danger">{err}</Banner>}
            {sent ? (
                <Button fullWidth size="lg" onClick={sign} disabled={otp.length < 6} isLoading={verify.isPending} loadingText="Проверяем код…">
                    Подтвердить и подписать
                </Button>
            ) : (
                <Button fullWidth size="lg" onClick={send} isLoading={request.isPending} loadingText="Отправляем SMS…" icon={<Send size={18} />}>
                    Получить SMS-код
                </Button>
            )}
        </Modal>
    );
}

// ─── Edit ───────────────────────────────────────────────────────────────────
function EditModal({ orderId, contract, party, onClose }: { orderId: string; contract: Contract; party: 'CUSTOMER' | 'BRIGADE'; onClose: () => void }) {
    const fields = [...(party === 'CUSTOMER' ? CUSTOMER_FIELDS : BRIGADE_FIELDS), ...TERM_FIELDS];
    const initial = useMemo(
        () => Object.fromEntries(fields.map((f) => [f, asInput(contract, f)])) as Record<string, string>,
        // eslint-disable-next-line react-hooks/exhaustive-deps
        [contract.id, contract.revision],
    );
    const [form, setForm] = useState<Record<string, string>>(initial);
    const [comment, setComment] = useState('');
    const update = useUpdateContract(orderId, contract.id);
    const set = (k: string) => (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setForm((f) => ({ ...f, [k]: e.target.value }));

    const submit = (e: React.FormEvent) => {
        e.preventDefault();
        const changes: Record<string, string | number> = {};
        for (const f of fields) {
            if (form[f] === initial[f]) continue;
            changes[f] = f === 'warrantyMonths' || f === 'penaltyPercent' ? Number(form[f].replace(',', '.')) : form[f];
        }
        if (Object.keys(changes).length === 0) return onClose();
        update.mutate({ baseRevision: contract.revision, comment: comment.trim() || undefined, ...changes }, { onSuccess: onClose });
    };

    const input = (f: keyof ContractEditableFields, props: React.InputHTMLAttributes<HTMLInputElement> = {}) => (
        <Input key={f} label={CONTRACT_FIELD_LABELS[f]} value={form[f] ?? ''} onChange={set(f)} {...props} />
    );

    return (
        <Modal isOpen onClose={onClose} title={`Правка договора · ревизия ${contract.revision}`} size="lg">
            <form className={styles.form} onSubmit={submit}>
                {update.error && <Banner tone="danger">{errorMessage(update.error)}</Banner>}
                <h3 className={styles.formSection}>{party === 'CUSTOMER' ? 'Ваши данные (заказчик)' : 'Ваши данные (бригада)'}</h3>
                <div className={styles.formGrid}>
                    {party === 'CUSTOMER' ? (
                        <>
                            {input('customerFullName', { placeholder: 'Нурланова Айгерим Ерлановна' })}
                            {input('customerIin', { maxLength: 12, inputMode: 'numeric', placeholder: '12 цифр', className: styles.mono })}
                            <div className={styles.full}>{input('customerAddress', { placeholder: 'г. Алматы, ул. Абая 1' })}</div>
                        </>
                    ) : (
                        <>
                            {input('brigadeFullName')}
                            {input('brigadeIin', { maxLength: 12, inputMode: 'numeric', placeholder: '12 цифр' })}
                            <div className={styles.full}>{input('brigadeCompanyName', { placeholder: 'ИП Сагинтаев Е. (необязательно)' })}</div>
                        </>
                    )}
                </div>
                <h3 className={styles.formSection}>Условия (правят обе стороны)</h3>
                <Textarea label={CONTRACT_FIELD_LABELS.workDescription} rows={3} value={form.workDescription ?? ''} onChange={set('workDescription')} />
                <div className={styles.formGrid}>
                    {input('workCity')}
                    {input('workAddress')}
                    {input('startDate', { type: 'date' })}
                    {input('endDate', { type: 'date' })}
                    {input('warrantyMonths', { type: 'number', min: 1, max: 120, inputMode: 'numeric' })}
                    {input('penaltyPercent', { type: 'number', min: 0, max: 5, step: 0.01, inputMode: 'decimal' })}
                </div>
                <Textarea label={CONTRACT_FIELD_LABELS.specialConditions} rows={3} value={form.specialConditions ?? ''} onChange={set('specialConditions')} />
                <Input label="Сумма договора" value={formatPrice(contract.totalAmount)} readOnly hint="Сумма берётся из этапов заказа и не редактируется" />
                <Textarea
                    label="Комментарий к правке (необязательно)"
                    rows={2}
                    maxLength={1000}
                    value={comment}
                    onChange={(e) => setComment(e.target.value)}
                    placeholder="Например: сдвинули срок из-за поставки плитки"
                />
                <Banner tone="info">После сохранения согласия обеих сторон сбросятся: другая сторона увидит правки и согласует новую ревизию.</Banner>
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={onClose} disabled={update.isPending}>Отмена</Button>
                    <Button type="submit" isLoading={update.isPending} loadingText="Сохраняем…">Сохранить правки</Button>
                </div>
            </form>
        </Modal>
    );
}

function ReopenModal({ orderId, contract, onClose }: { orderId: string; contract: Contract; onClose: () => void }) {
    const [reason, setReason] = useState('');
    const reopen = useReopenContract(orderId, contract.id);
    return (
        <Modal isOpen onClose={onClose} title="Вернуть договор на доработку">
            <Banner tone="warning">Подписи и согласия будут сброшены, ревизия увеличится. Отправленные SMS-коды станут недействительными.</Banner>
            {reopen.error && <Banner tone="danger">{errorMessage(reopen.error)}</Banner>}
            <Textarea
                label="Что нужно исправить"
                required
                rows={3}
                maxLength={1000}
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                placeholder="Например: в PDF неверный адрес объекта"
                hint={`${reason.length} / 1000`}
            />
            <div className={styles.modalActions}>
                <Button variant="secondary" onClick={onClose} disabled={reopen.isPending}>Отмена</Button>
                <Button variant="danger" disabled={!reason.trim()} isLoading={reopen.isPending} onClick={() => reopen.mutate(reason.trim(), { onSuccess: onClose })}>
                    Вернуть на доработку
                </Button>
            </div>
        </Modal>
    );
}

// ─── Document ───────────────────────────────────────────────────────────────
function Tile({ contract, field, changed, label }: { contract: Contract; field: keyof ContractEditableFields; changed: Changed; label?: string }) {
    const change = changed.get(field);
    return (
        <div className={cx(styles.tile, change && styles.tileChanged)}>
            <span className={styles.tileLabel}>{label ?? CONTRACT_FIELD_LABELS[field]}</span>
            <span className={styles.tileValue}>{formatValue(field, contract[field as keyof Contract])}</span>
            {change && (
                <span className={styles.tileNote}>Изменил(а): {PARTY_LABELS[change.by].toLowerCase()} · было: {formatValue(field, change.oldValue)}</span>
            )}
        </div>
    );
}

function Line({ contract, field, changed, mono }: { contract: Contract; field: keyof ContractEditableFields; changed: Changed; mono?: boolean }) {
    const change = changed.get(field);
    return (
        <span className={cx(styles.line, change && styles.lineChanged, mono && 'mono')} title={change ? `Было: ${formatValue(field, change.oldValue)}` : undefined}>
            {CONTRACT_FIELD_LABELS[field]}: {formatValue(field, contract[field as keyof Contract])}
            {change && <span className={styles.lineNote}> · изменено, было: {formatValue(field, change.oldValue)}</span>}
        </span>
    );
}

function PdfButton({ orderId, contract }: { orderId: string; contract: Contract }) {
    const version = `${contract.pdfRevision ?? ''}-${contract.signedPdfAvailable}`;
    const { data: url, isLoading, refetch } = useContractPdfUrl(orderId, contract.id, version);
    if (isLoading) return <Button variant="secondary" isLoading loadingText="PDF…">PDF</Button>;
    if (!url) return <Button variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={16} />}>Обновить ссылку</Button>;
    return (
        <Button variant="secondary" icon={<Download size={16} />} onClick={() => window.open(url, '_blank', 'noopener,noreferrer')}>
            {contract.signedPdfAvailable ? 'Скачать подписанный PDF' : 'Скачать PDF'}
        </Button>
    );
}

const ACTION_TITLE: Record<ContractChange['action'], string> = {
    CREATED: 'Создан',
    EDITED: 'Правка',
    APPROVED: 'Согласовано',
    REOPENED: 'Возврат на доработку',
    SIGNED: 'Подписано SMS-кодом',
};

const ACTION_TONE: Record<ContractChange['action'], string> = {
    CREATED: styles.hPrimary,
    EDITED: styles.hWarning,
    APPROVED: styles.hSuccess,
    REOPENED: styles.hDanger,
    SIGNED: styles.hSuccess,
};

function History({ changes, contract, order }: { changes?: ContractChange[]; contract: Contract; order?: Order }) {
    const name = (role: ContractParty) => role === 'CUSTOMER' ? (contract.customerFullName ?? order?.customerName) : role === 'BRIGADE' ? (contract.brigadeCompanyName || contract.brigadeFullName || order?.brigadeName) : 'Система';
    return (
        <Card as="aside" title="История договора" className={styles.history}>
            {!changes?.length ? (
                <p className="text-secondary">Записей пока нет.</p>
            ) : (
                <ol className={styles.timeline}>
                    {[...changes].reverse().map((c) => (
                        <li key={c.id}>
                            <span className={cx(styles.hTitle, ACTION_TONE[c.action])}>
                                {ACTION_TITLE[c.action]} (рев. {c.revision})
                            </span>
                            <p className={styles.hText}>
                                {name(c.authorRole)} ({PARTY_LABELS[c.authorRole]})
                                {c.changes?.map((f) => (
                                    <span key={f.field} className={styles.hDiff}>
                                        {CONTRACT_FIELD_LABELS[f.field] ?? f.field}: <s>{formatValue(f.field, f.oldValue)}</s> → <b>{formatValue(f.field, f.newValue)}</b>
                                    </span>
                                ))}
                                {c.comment && <span className={styles.hComment}>«{c.comment}»</span>}
                            </p>
                            <span className={styles.hTime}>{formatDateTime(c.createdAt)}</span>
                        </li>
                    ))}
                </ol>
            )}
        </Card>
    );
}

function ContractView({ contract, orderId, order }: { contract: Contract; orderId: string; order?: Order }) {
    const { user } = useAuthStore();
    const party: 'CUSTOMER' | 'BRIGADE' | null = user?.role === 'CUSTOMER' ? 'CUSTOMER' : user?.role === 'BRIGADE' ? 'BRIGADE' : null;
    const [modal, setModal] = useState<'edit' | 'reopen' | 'sign' | null>(null);
    const approve = useApproveContract(orderId, contract.id);
    const { data: changes } = useContractChanges(orderId, contract.id);

    const negotiating = contract.status === 'PENDING_FILLING';
    const signedAll = contract.status === 'FULLY_SIGNED';
    const myApproved = party === 'CUSTOMER' ? contract.customerApproved : party === 'BRIGADE' ? contract.brigadeApproved : false;
    const otherApproved = party === 'CUSTOMER' ? contract.brigadeApproved : party === 'BRIGADE' ? contract.customerApproved : false;
    const mySigned = party === 'CUSTOMER' ? !!contract.customerSignedAt : party === 'BRIGADE' ? !!contract.brigadeSignedAt : true;
    const canSign = !!party && !mySigned && ['PENDING_SIGN', 'CUSTOMER_SIGNED', 'BRIGADE_SIGNED'].includes(contract.status);
    const canReopen = !!party && REOPENABLE.includes(contract.status);
    const hasPdf = !!contract.pdfRevision && !['PENDING_FILLING', 'READY_FOR_GENERATION'].includes(contract.status);
    const changed = useMemo(() => (negotiating ? changedForMe(changes, party) : new Map()) as Changed, [changes, party, negotiating]);
    const milestones = sortedMilestones(order);
    // Без своих ФИО/ИИН бэкенд не даст согласовать — подсказываем заранее, а не ошибкой после клика
    const myMissing = !negotiating || !party || myApproved
        ? []
        : party === 'CUSTOMER'
            ? [!contract.customerFullName?.trim() && 'customerFullName', !IIN_RE.test(contract.customerIin ?? '') && 'customerIin']
            : [!contract.brigadeFullName?.trim() && 'brigadeFullName', !IIN_RE.test(contract.brigadeIin ?? '') && 'brigadeIin'];
    const myMissingLabels = myMissing.filter((f): f is keyof ContractEditableFields => !!f).map((f) => CONTRACT_FIELD_LABELS[f]);

    const partyTile = (role: 'CUSTOMER' | 'BRIGADE') => {
        const approved = role === 'CUSTOMER' ? contract.customerApproved : contract.brigadeApproved;
        const signedAt = role === 'CUSTOMER' ? contract.customerSignedAt : contract.brigadeSignedAt;
        const name = role === 'CUSTOMER' ? (contract.customerFullName ?? order?.customerName) : (contract.brigadeCompanyName || contract.brigadeFullName || order?.brigadeName);
        const ok = !!signedAt || approved;
        return (
            <div className={cx(styles.party, ok ? styles.partyOk : styles.partyWait)}>
                <div>
                    <span className={styles.partyRole}>{PARTY_LABELS[role]}</span>
                    <p className={styles.strong}>{name ?? '—'}</p>
                </div>
                <span className={styles.partyStatus}>
                    {signedAt ? `Подписано ${formatDateTime(signedAt)}` : approved ? `Согласовано (рев. ${contract.revision})` : 'Ждёт согласования'}
                </span>
            </div>
        );
    };

    return (
        <div className={styles.layout}>
            <section className={styles.document}>
                <div className={styles.docHead}>
                    <div>
                        <h1 className={styles.docTitle}>Договор подряда № {contract.number}</h1>
                        <p className="text-secondary">
                            Ревизия {contract.revision}{contract.workCity ? ` · г. ${contract.workCity}` : ''} · создан {formatDateShort(contract.createdAt)}
                        </p>
                    </div>
                    <div className={styles.docHeadSide}>
                        <StatusPill kind="contract" status={contract.status} />
                        {contract.pdfSha256 && (
                            <span className={styles.sha} title={contract.pdfSha256}>
                                SHA-256: {contract.pdfSha256.slice(0, 6)}…{contract.pdfSha256.slice(-4)}
                            </span>
                        )}
                    </div>
                </div>

                <div className={styles.parties}>
                    {partyTile('CUSTOMER')}
                    {partyTile('BRIGADE')}
                </div>

                {negotiating && party && (
                    <Banner tone={changed.size > 0 ? 'warning' : 'info'}>
                        {myApproved
                            ? otherApproved
                                ? 'Обе стороны согласовали договор — формируем PDF для подписи.'
                                : 'Вы согласовали эту ревизию. Ждём другую сторону: она может согласовать или предложить правки.'
                            : changed.size > 0
                                ? 'Другая сторона изменила договор — изменённые поля подсвечены. Проверьте их, затем согласуйте или поправьте.'
                                : 'Проверьте договор. Если всё верно — согласуйте эту версию, если нет — внесите правки.'}
                    </Banner>
                )}
                {contract.status === 'READY_FOR_GENERATION' && (
                    <Banner tone="info" icon={<Loader2 size={18} className={styles.spin} />}>Формируем PDF договора — страница обновится автоматически.</Banner>
                )}
                {signedAll && (
                    <Banner tone="success" title="Договор подписан обеими сторонами">
                        Изменить его можно только дополнительным соглашением. Подписанная копия попадёт в пакет документов.
                    </Banner>
                )}
                {myMissingLabels.length > 0 && !approve.error && (
                    <Banner tone="warning">Перед согласованием укажите: {myMissingLabels.join(', ')}. Нажмите «Править».</Banner>
                )}
                {approve.error && <Banner tone="danger">{errorMessage(approve.error)}</Banner>}

                {/* 1. Parties */}
                <div className={styles.section}>
                    <h2 className={styles.sectionTitle}>1. Стороны договора</h2>
                    <div className={styles.box}>
                        <div className={styles.boxCol}>
                            <span className={styles.strong}>Заказчик: {contract.customerFullName ?? '—'}</span>
                            <Line contract={contract} field="customerIin" changed={changed} mono />
                            <span className="mono text-secondary">Тел.: {contract.customerPhone ? maskPhone(contract.customerPhone) : '—'}</span>
                            <Line contract={contract} field="customerAddress" changed={changed} />
                        </div>
                        <div className={styles.boxCol}>
                            <span className={styles.strong}>
                                Бригада: {contract.brigadeFullName ?? '—'}{contract.brigadeCompanyName ? ` (${contract.brigadeCompanyName})` : ''}
                            </span>
                            <Line contract={contract} field="brigadeIin" changed={changed} mono />
                            <span className="mono text-secondary">Тел.: {contract.brigadePhone ? maskPhone(contract.brigadePhone) : '—'}</span>
                        </div>
                    </div>
                </div>

                {/* 2. Subject */}
                <div className={styles.section}>
                    <h2 className={styles.sectionTitle}>2. Предмет договора</h2>
                    <p className={cx(styles.para, changed.has('workDescription') && styles.lineChanged)}>
                        {contract.workDescription ?? '—'}
                    </p>
                    <p className={styles.para}>
                        Адрес объекта: <span className={cx(changed.has('workAddress') && styles.lineChanged)}>{[contract.workCity, contract.workAddress].filter(Boolean).join(', ') || '—'}</span>.
                        Общая сумма: <strong className="tabular">{formatPrice(contract.totalAmount)}</strong> (формируется из суммы этапов заказа).
                    </p>
                </div>

                {/* 3. Terms */}
                <div className={styles.section}>
                    <h2 className={styles.sectionTitle}>3. Сроки, гарантия и неустойка</h2>
                    <div className={styles.tiles}>
                        <Tile contract={contract} field="startDate" changed={changed} label="Начало работ" />
                        <Tile contract={contract} field="endDate" changed={changed} label="Окончание работ" />
                        <Tile contract={contract} field="warrantyMonths" changed={changed} label="Гарантийный срок" />
                        <Tile contract={contract} field="penaltyPercent" changed={changed} label="Неустойка" />
                    </div>
                </div>

                {/* 4. Milestones */}
                {milestones.length > 0 && (
                    <div className={styles.section}>
                        <h2 className={styles.sectionTitle}>4. Этапы и критерии приёмки</h2>
                        <ol className={styles.stages}>
                            {milestones.map((m, i) => {
                                const criteria = (m.criteria ?? []).filter((c) => c.state === 'ACTIVE');
                                return (
                                    <li key={m.id} className={styles.stage}>
                                        <div className={styles.stageHead}>
                                            <span className={styles.strong}>{i + 1}. {m.title}</span>
                                            <span className={cx(styles.strong, 'tabular')}>{formatPrice(m.amount)}</span>
                                        </div>
                                        {m.dueDate && <span className="text-secondary">Срок: до {formatDateShort(m.dueDate)}</span>}
                                        {criteria.length > 0 && (
                                            <ul className={styles.criteria}>
                                                {criteria.map((c) => <li key={c.id}>{c.text}{c.photoRequired ? ' (с фото)' : ''}</li>)}
                                            </ul>
                                        )}
                                    </li>
                                );
                            })}
                        </ol>
                    </div>
                )}

                {/* 5. Special conditions */}
                <div className={styles.section}>
                    <h2 className={styles.sectionTitle}>{milestones.length > 0 ? '5' : '4'}. Особые условия</h2>
                    <p className={cx(styles.para, changed.has('specialConditions') && styles.lineChanged)}>
                        {contract.specialConditions || 'Особых условий нет.'}
                    </p>
                </div>

                {/* Actions */}
                {(party || hasPdf) && (
                    <div className={styles.footer}>
                        <div>
                            {canReopen && (
                                <Button variant="danger" onClick={() => setModal('reopen')} icon={<Undo2 size={16} />}>Вернуть на доработку</Button>
                            )}
                        </div>
                        <div className={styles.footerRight}>
                            {hasPdf && <PdfButton orderId={orderId} contract={contract} />}
                            {negotiating && party && (
                                <Button variant="secondary" onClick={() => setModal('edit')} icon={<Pencil size={16} />}>Править</Button>
                            )}
                            {negotiating && party && !myApproved && (
                                <Button
                                    onClick={() => approve.mutate(contract.revision)}
                                    isLoading={approve.isPending}
                                    disabled={myMissingLabels.length > 0}
                                    icon={<CheckCircle2 size={16} />}
                                >
                                    Согласовать эту версию
                                </Button>
                            )}
                            {canSign && (
                                <Button onClick={() => setModal('sign')} icon={<ShieldCheck size={16} />}>Подписать SMS-кодом</Button>
                            )}
                        </div>
                    </div>
                )}
            </section>

            <History changes={changes} contract={contract} order={order} />

            {modal === 'edit' && party && <EditModal orderId={orderId} contract={contract} party={party} onClose={() => setModal(null)} />}
            {modal === 'reopen' && <ReopenModal orderId={orderId} contract={contract} onClose={() => setModal(null)} />}
            {modal === 'sign' && <SignModal orderId={orderId} contract={contract} phone={user?.phone} phoneVerified={user?.isPhoneVerified === true} onClose={() => setModal(null)} />}
        </div>
    );
}

function NoContract({ orderId, order }: { orderId: string; order?: Order }) {
    const { user } = useAuthStore();
    const create = useCreateContract(orderId);
    const isCustomer = user?.role === 'CUSTOMER';
    const canCreate = isCustomer && order?.status === 'ACTIVE';
    return (
        <Card>
            <Empty
                icon={<FileText size={26} />}
                title="Договор ещё не создан"
                text={canCreate
                    ? 'Договор заполнится данными заказа и ваших аккаунтов. Вы с бригадой проверите и поправите его, а когда обе стороны согласуют одну ревизию, сформируется PDF для подписи SMS-кодом.'
                    : isCustomer
                        ? 'Договор можно создать после того, как бригада примет заказ.'
                        : 'Заказчик ещё не создал договор. Мы пришлём уведомление.'}
                action={canCreate && (
                    <Button onClick={() => create.mutate()} isLoading={create.isPending} loadingText="Создаём…" icon={<FileText size={16} />}>
                        Создать договор
                    </Button>
                )}
            />
            {create.error && <Banner tone="danger">{errorMessage(create.error)}</Banner>}
        </Card>
    );
}

export default function ContractPage() {
    const params = useParams();
    const orderId = params.id as string;
    const { data: contracts, isLoading, isError, refetch } = useContracts(orderId);
    const { data: order } = useOrder(orderId);
    const contract = contracts?.[0] ?? null;

    return (
        <div className="container">
            <Link href={`/orders/${orderId}`} className={styles.back}>
                <ArrowLeft size={16} /> {order?.title ?? 'К заказу'}
            </Link>
            {isLoading ? (
                <PageLoader />
            ) : isError ? (
                <Banner tone="danger" title="Не удалось загрузить договор"
                    action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}>
                    Проверьте соединение и попробуйте ещё раз.
                </Banner>
            ) : contract ? (
                <ContractView contract={contract} orderId={orderId} order={order} />
            ) : (
                <NoContract orderId={orderId} order={order} />
            )}
        </div>
    );
}
