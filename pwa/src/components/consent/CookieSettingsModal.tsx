'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { Modal } from '@/components/Modal';
import { Button } from '@/components/Button';
import { useConsentStore } from '@/lib/analytics/consent';
import styles from './consent.module.css';

/** Переключатель категории (role="switch") */
export function ConsentSwitch({ checked, onChange, disabled, label }: {
    checked: boolean;
    onChange?: (v: boolean) => void;
    disabled?: boolean;
    label: string;
}) {
    return (
        <button
            type="button"
            role="switch"
            aria-checked={checked}
            aria-label={label}
            disabled={disabled}
            className={`${styles.switch} ${checked ? styles.switchOn : ''}`}
            onClick={() => onChange?.(!checked)}
        >
            <span className={styles.knob} />
        </button>
    );
}

function SettingsForm() {
    const consent = useConsentStore((s) => s.consent);
    const save = useConsentStore((s) => s.save);
    const close = useConsentStore((s) => s.closeSettings);
    const [analytics, setAnalytics] = useState(consent?.analytics === true);

    return (
        <>
            <div className={styles.category}>
                <div>
                    <p className={styles.catTitle}>Необходимые</p>
                    <p className={styles.catText}>
                        Вход в аккаунт, тема оформления, запоминание вашего выбора. Без них сайт не работает, отключить их нельзя.
                    </p>
                </div>
                <ConsentSwitch checked disabled label="Необходимые cookie (всегда включены)" />
            </div>
            <div className={styles.category}>
                <div>
                    <p className={styles.catTitle}>Аналитика</p>
                    <p className={styles.catText}>
                        Google Analytics: обезличенная статистика посещений, чтобы понимать, что улучшать. Реклама и персонализация отключены.
                    </p>
                </div>
                <ConsentSwitch checked={analytics} onChange={setAnalytics} label="Аналитические cookie" />
            </div>
            <p className={styles.catText}>
                Подробности и список cookie — на странице <Link href="/cookies" onClick={close}>«Cookie»</Link>.
            </p>
            <div className={styles.modalActions}>
                <Button onClick={() => save(analytics)}>Сохранить</Button>
                <Button variant="secondary" onClick={close}>Отмена</Button>
            </div>
        </>
    );
}

/** Модалка настроек cookie: открывается из баннера, футера, настроек и страницы /cookies */
export function CookieSettingsModal() {
    const open = useConsentStore((s) => s.open);
    const close = useConsentStore((s) => s.closeSettings);
    return (
        <Modal isOpen={open} onClose={close} title="Настройки cookie" size="md">
            <SettingsForm />
        </Modal>
    );
}
