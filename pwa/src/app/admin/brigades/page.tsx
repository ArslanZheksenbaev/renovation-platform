'use client';

import React, { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { BadgeCheck, FileText, Users } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { Badge, Banner, Card, Empty, PageHeader, PageLoader, Table } from '@/components/ui';
import { adminApi } from '@/api/admin.api';
import { formatDateShort, formatPhone } from '@/utils/format';
import { SPECIALIZATION_LABELS, type BrigadeProfile } from '@/types/brigade.types';
import styles from '../admin.module.css';

export default function AdminBrigadesPage() {
    const queryClient = useQueryClient();
    const { data, isLoading, isError } = useQuery({ queryKey: ['admin', 'brigades', 'pending'], queryFn: () => adminApi.getPendingBrigades(0, 100) });
    const [selected, setSelected] = useState<BrigadeProfile | null>(null);
    const [verifying, setVerifying] = useState(false);
    const [message, setMessage] = useState<{ tone: 'success' | 'danger'; text: string } | null>(null);
    const items = data?.items ?? [];

    const verify = async () => {
        if (!selected) return;
        setVerifying(true);
        try {
            await adminApi.verifyBrigade(selected.id);
            setMessage({ tone: 'success', text: `Бригада «${selected.user.fullName}» верифицирована.` });
            setSelected(null);
            queryClient.invalidateQueries({ queryKey: ['admin', 'brigades'] });
        } catch {
            setMessage({ tone: 'danger', text: 'Не удалось верифицировать бригаду.' });
        } finally {
            setVerifying(false);
        }
    };

    return (
        <div className="container">
            <PageHeader title="Верификация бригад" subtitle="Проверьте документы и подтвердите бригаду — она получит галочку в каталоге." />
            {message && <Banner tone={message.tone}>{message.text}</Banner>}
            {isLoading ? <PageLoader /> : isError ? (
                <Banner tone="danger">Не удалось загрузить очередь.</Banner>
            ) : items.length === 0 ? (
                <Card><Empty icon={<Users size={26} />} title="Очередь пуста" text="Все бригады проверены." /></Card>
            ) : (
                <Card flush>
                    <Table clickable>
                        <thead>
                            <tr><th>Бригада</th><th>Город</th><th>Специализации</th><th>Документы</th><th>Подана</th><th /></tr>
                        </thead>
                        <tbody>
                            {items.map((b) => (
                                <tr key={b.id} onClick={() => setSelected(b)}>
                                    <td><b>{b.user.fullName}</b><br /><span className="text-secondary">{b.user.email}</span></td>
                                    <td>{b.user.city ?? '—'}</td>
                                    <td>{b.specializations.slice(0, 3).map((s) => SPECIALIZATION_LABELS[s]).join(', ') || '—'}</td>
                                    <td className="tabular">{b.verificationDocUrls.length}</td>
                                    <td className="tabular">{b.createdAt ? formatDateShort(b.createdAt) : '—'}</td>
                                    <td><Button size="sm" variant="secondary">Проверить</Button></td>
                                </tr>
                            ))}
                        </tbody>
                    </Table>
                </Card>
            )}

            <Modal isOpen={!!selected} onClose={() => setSelected(null)} title="Проверка бригады" size="lg">
                {selected && (
                    <>
                        <dl className={styles.list}>
                            <div className={styles.item}><span className="text-secondary">Бригада</span><b>{selected.user.fullName}</b></div>
                            <div className={styles.item}><span className="text-secondary">Телефон</span><span className="mono">{selected.user.phone ? formatPhone(selected.user.phone) : '—'}</span></div>
                            <div className={styles.item}><span className="text-secondary">Город</span><span>{selected.user.city ?? '—'}</span></div>
                            <div className={styles.item}><span className="text-secondary">Опыт</span><span>{selected.experienceYears != null ? `${selected.experienceYears} лет` : '—'}</span></div>
                        </dl>
                        <div>{selected.specializations.map((s) => <Badge key={s} size="sm">{SPECIALIZATION_LABELS[s]}</Badge>)}</div>
                        {selected.description && <p className="text-secondary">{selected.description}</p>}
                        <b>Документы ({selected.verificationDocUrls.length})</b>
                        {selected.verificationDocUrls.length === 0 ? (
                            <Banner tone="warning">Документы не загружены — верифицировать бригаду пока рано.</Banner>
                        ) : (
                            <div className={styles.docs}>
                                {selected.verificationDocUrls.map((url, i) => (
                                    <a key={url} href={url} target="_blank" rel="noopener noreferrer" className={styles.doc}>
                                        {/\.pdf($|\?)/i.test(url)
                                            ? <><FileText size={28} />Документ {i + 1} (PDF)</>
                                            // eslint-disable-next-line @next/next/no-img-element
                                            : <img src={url} alt={`Документ ${i + 1}`} />}
                                    </a>
                                ))}
                            </div>
                        )}
                        <div className={styles.actions}>
                            <Button variant="secondary" onClick={() => setSelected(null)} disabled={verifying}>Закрыть</Button>
                            <Button onClick={verify} isLoading={verifying} disabled={!selected.verificationDocUrls.length} icon={<BadgeCheck size={16} />}>
                                Верифицировать
                            </Button>
                        </div>
                    </>
                )}
            </Modal>
        </div>
    );
}
