import React from 'react';
import { HardHat, Home } from 'lucide-react';
import type { UserRole } from '@/types/auth';
import { authStyles as s } from './AuthLayout';

export const ROLES: { role: UserRole; title: string; text: string; icon: React.ReactNode }[] = [
    {
        role: 'CUSTOMER',
        title: 'Я заказчик — хочу заказать работы',
        text: 'Создавайте заказы по этапам, подписывайте договор и принимайте работы по фото.',
        icon: <Home size={22} />,
    },
    {
        role: 'BRIGADE',
        title: 'Мы бригада — ищем заказы',
        text: 'Заполните профиль, пройдите верификацию и сдавайте этапы с фиксацией каждого шага.',
        icon: <HardHat size={22} />,
    },
];

/** Карточки выбора роли (заказчик / бригада) */
export function RoleCards({ value, onChange }: { value: UserRole; onChange: (r: UserRole) => void }) {
    return (
        <>
            {ROLES.map((r) => (
                <button
                    key={r.role}
                    type="button"
                    className={`${s.roleCard} ${value === r.role ? s.roleCardOn : ''}`}
                    aria-pressed={value === r.role}
                    onClick={() => onChange(r.role)}
                >
                    <span className={s.roleIcon}>{r.icon}</span>
                    <span>
                        <span className={s.roleTitle}>{r.title}</span>
                        <br />
                        <span className={s.roleText}>{r.text}</span>
                    </span>
                </button>
            ))}
        </>
    );
}
