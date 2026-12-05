'use client';

import React, { useState } from 'react';
import { Check } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { Banner } from '@/components/ui';
import { formatPrice } from '@/utils/format';
import { DESIGN_LIMITS } from '@/types/design.types';
import styles from './design.module.css';

export function PlansModal({ isOpen, onClose, exhausted }: { isOpen: boolean; onClose: () => void; exhausted?: boolean }) {
    const [step, setStep] = useState<'plans' | 'how'>('plans');
    const close = () => {
        setStep('plans');
        onClose();
    };
    return (
        <Modal isOpen={isOpen} onClose={close} title={step === 'plans' ? 'Тарифы на генерацию дизайна' : 'Как подключить PRO'} size="md">
            {step === 'plans' ? (
                <div className={styles.stack}>
                    {exhausted && <Banner tone="warning">Лимит бесплатных генераций исчерпан. Подключите PRO, чтобы продолжить.</Banner>}
                    <div className={styles.plans}>
                        <div className={styles.plan}>
                            <span className={styles.planName}>FREE</span>
                            <span className={styles.planPrice}>0 ₸</span>
                            <ul className={styles.planList}>
                                <li><Check size={14} /> {DESIGN_LIMITS.freePerMonth} генерации в месяц</li>
                                <li><Check size={14} /> Базовая модель</li>
                                <li><Check size={14} /> Свои пожелания текстом</li>
                                <li><Check size={14} /> 1 генерация одновременно</li>
                            </ul>
                        </div>
                        <div className={`${styles.plan} ${styles.planPro}`}>
                            <span className={styles.planName}>PRO</span>
                            <span className={styles.planPrice}>{formatPrice(DESIGN_LIMITS.proPriceKzt)} / {DESIGN_LIMITS.proDays} дней</span>
                            <ul className={styles.planList}>
                                <li><Check size={14} /> {DESIGN_LIMITS.proGenerations} генераций за период</li>
                                <li><Check size={14} /> Модель высокого качества</li>
                                <li><Check size={14} /> Свои пожелания текстом</li>
                                <li><Check size={14} /> 2 генерации одновременно</li>
                            </ul>
                        </div>
                    </div>
                    <Button fullWidth onClick={() => setStep('how')}>Подключить PRO</Button>
                </div>
            ) : (
                <div className={styles.stack}>
                    <p>Онлайн-оплаты пока нет: PRO подключает поддержка вручную после оплаты.</p>
                    <ol className={styles.steps}>
                        <li>Напишите в поддержку и укажите email своего аккаунта.</li>
                        <li>Оплатите {formatPrice(DESIGN_LIMITS.proPriceKzt)} по реквизитам, которые пришлёт поддержка.</li>
                        <li>После оплаты мы активируем PRO на {DESIGN_LIMITS.proDays} дней, лимит обновится сразу.</li>
                    </ol>
                    <Button href="/support" fullWidth>Написать в поддержку</Button>
                    <Button variant="ghost" fullWidth onClick={() => setStep('plans')}>Назад к тарифам</Button>
                </div>
            )}
        </Modal>
    );
}
