'use client';

import React, { useMemo, useState } from 'react';
import { ChevronDown, Mail, MessageCircle, Phone, Search } from 'lucide-react';
import { Card, PageHeader, cx, layout } from '@/components/ui';
import styles from './support.module.css';

const FAQ: { topic: string; q: string; a: string }[] = [
    { topic: 'Заказы', q: 'Как создать заказ?', a: 'Нажмите «Создать заказ», опишите работы, разделите сумму на этапы со сроками и критериями приёмки, затем выберите бригаду. Пока заказ не отправлен бригаде, он хранится как черновик.' },
    { topic: 'Заказы', q: 'Бригаду не устраивает распределение суммы по этапам', a: 'Бригада может предложить свою разбивку сумм и сроков. Вы увидите её на странице заказа и сможете принять (заказ сразу станет активным) или оставить свою.' },
    { topic: 'Договор и подпись', q: 'Как подписать договор?', a: 'Обе стороны проверяют и правят договор, затем каждая нажимает «Согласовать эту версию». После этого формируется PDF, и каждая сторона подписывает его SMS-кодом, который приходит на номер аккаунта.' },
    { topic: 'Приёмка этапов', q: 'Что если я не успею проверить этап?', a: 'Если не ответить в течение 48 часов после сдачи, этап будет принят автоматически. Таймер виден на странице этапа.' },
    { topic: 'Оплата', q: 'Как проходит оплата?', a: 'Когда этап принят, на его странице появляются реквизиты бригады. Переведите сумму напрямую (Kaspi или банковский перевод) и нажмите «Оплатил». Бригада подтверждает получение. Платформа деньги не принимает и не хранит.' },
    { topic: 'Оплата', q: 'Бригада не подтверждает получение оплаты', a: 'Если бригада не ответит в течение 7 дней после вашей отметки «Оплатил», оплата будет считаться полученной автоматически. Если деньги не дошли, бригада нажимает «Не получили» — открывается спор.' },
    { topic: 'Споры', q: 'Как открыть спор?', a: 'На странице этапа нажмите «Открыть спор» и опишите претензию. 48 часов стороны договариваются в переписке, затем спор переходит к модератору, который выносит решение с обоснованием.' },
    { topic: 'Аккаунт', q: 'Как стать верифицированной бригадой?', a: 'В профиле откройте «Верификация документов» и загрузите удостоверение личности и документы ИП или ТОО. После проверки бригада получит галочку в каталоге.' },
    { topic: 'Аккаунт', q: 'Как сменить пароль или телефон?', a: 'Напишите нам на почту или в WhatsApp — мы проверим владельца аккаунта и поможем.' },
];

export default function SupportPage() {
    const [open, setOpen] = useState<number | null>(0);
    const [query, setQuery] = useState('');
    const items = useMemo(() => FAQ.map((f, i) => ({ ...f, i }))
        .filter((f) => !query || `${f.q} ${f.a}`.toLowerCase().includes(query.toLowerCase())), [query]);
    const topics = [...new Set(items.map((f) => f.topic))];

    return (
        <div className="container">
            <PageHeader title="Поддержка" subtitle="Чем мы можем помочь? Ответы на частые вопросы и контакты." />
            <div className={layout.sidebar}>
                <div className={layout.stackLg}>
                    <label className={styles.search}>
                        <Search size={18} />
                        <input type="search" placeholder="Поиск по вопросам" value={query} onChange={(e) => setQuery(e.target.value)} />
                    </label>
                    {topics.length === 0 && <p className="text-secondary">Ничего не нашли. Напишите нам — ответим.</p>}
                    {topics.map((t) => (
                        <Card key={t} title={t} compact>
                            {items.filter((f) => f.topic === t).map((f) => (
                                <div key={f.i} className={styles.faq}>
                                    <button type="button" className={styles.q} aria-expanded={open === f.i} onClick={() => setOpen(open === f.i ? null : f.i)}>
                                        {f.q}
                                        <ChevronDown size={18} className={cx(styles.chev, open === f.i && styles.chevOpen)} />
                                    </button>
                                    {open === f.i && <p className={styles.a}>{f.a}</p>}
                                </div>
                            ))}
                        </Card>
                    ))}
                </div>
                <aside className={layout.sticky}>
                    <Card title="Связаться с нами">
                        <a href="https://wa.me/77000000000" target="_blank" rel="noreferrer" className={styles.contact}><MessageCircle size={20} /> WhatsApp</a>
                        <a href="tel:+77000000000" className={styles.contact}><Phone size={20} /> <span className="mono">+7 700 000 00 00</span></a>
                        <a href="mailto:support@stroycheck.kz" className={styles.contact}><Mail size={20} /> support@stroycheck.kz</a>
                        <p className="text-secondary" style={{ fontSize: 13 }}>Отвечаем ежедневно с 9:00 до 21:00 (Алматы). В обращении укажите номер заказа.</p>
                    </Card>
                </aside>
            </div>
        </div>
    );
}
