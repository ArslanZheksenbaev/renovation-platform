'use client';

import React from 'react';
import { Download, FolderArchive, Loader2 } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner } from '@/components/ui';
import { useContracts } from '@/hooks/useContracts';
import { useDownloadPackage, useOpenAct, useOrderActs } from '@/hooks/useDocuments';
import { formatDateShort } from '@/utils/format';
import type { AcceptanceMethod } from '@/types/document.types';
import styles from './OrderDocuments.module.css';

const METHOD_SHORT: Record<AcceptanceMethod, string> = {
    MANUAL: 'Вручную',
    AUTO: 'Автоматически (48 ч)',
    DISPUTE: 'Решением по спору',
};

function packageError(err: unknown): string | null {
    if (!err) return null;
    const e = err as { response?: { status?: number; data?: { code?: string; message?: string } }; message?: string };
    if (e.response?.status === 429 || e.response?.data?.code === 'DOCUMENT_003') return 'Пакет можно скачивать не больше 5 раз в час. Попробуйте позже.';
    if (e.response?.data?.code === 'CONTRACT_007') return 'Подписанная копия договора ещё формируется. Попробуйте через минуту.';
    return e.response?.data?.message || e.message || 'Не удалось получить документ.';
}

/**
 * Документы заказа (ТЗ-3, разделы 6–7): акты принятых этапов и ZIP-пакет
 * (подписанный договор, акты, чеки, журнал, фото, манифест SHA-256).
 */
export function OrderDocuments({ orderId }: { orderId: string }) {
    const { data: contracts } = useContracts(orderId);
    const signed = contracts?.some((c) => c.status === 'FULLY_SIGNED' && c.signedPdfAvailable) ?? false;
    const { data: acts, isLoading } = useOrderActs(orderId, signed);
    const openAct = useOpenAct(orderId);
    const download = useDownloadPackage(orderId);
    const error = packageError(openAct.error ?? download.error);

    return (
        <section className={styles.box}>
            <div className={styles.text}>
                <h2 className={styles.title}>Документы и акты по заказу</h2>
                <p className={styles.hint}>
                    {signed
                        ? 'Состав ZIP-пакета: подписанный договор, акты выполненных этапов, чеки оплат, неизменяемый журнал, фотоотчёты и манифест SHA-256.'
                        : 'Пакет документов и акты станут доступны после того, как обе стороны подпишут договор.'}
                </p>
                {signed && (
                    <div className={styles.acts}>
                        {isLoading && <span className={styles.hint}><Loader2 size={14} className={styles.spin} /> Загрузка актов…</span>}
                        {!isLoading && !acts?.length && (
                            <span className={styles.hint}>Акт формируется автоматически после приёмки каждого этапа.</span>
                        )}
                        {acts?.map((act) => (
                            <button
                                key={act.id}
                                type="button"
                                className={styles.act}
                                onClick={() => openAct.open(act.milestoneId)}
                                disabled={openAct.isPending}
                                title={`${act.milestoneTitle ?? ''} · SHA-256 ${act.sha256}`}
                            >
                                Акт {act.number} · {METHOD_SHORT[act.acceptanceMethod]} · {formatDateShort(act.generatedAt)}
                                <Download size={14} />
                            </button>
                        ))}
                    </div>
                )}
                {error && <Banner tone="danger">{error}</Banner>}
            </div>
            <Button
                size="lg"
                onClick={() => download.mutate()}
                disabled={!signed}
                isLoading={download.isPending}
                loadingText="Собираем архив…"
                icon={<FolderArchive size={20} />}
                className={styles.zip}
            >
                Скачать пакет документов (ZIP)
            </Button>
        </section>
    );
}
