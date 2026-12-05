import type { Metadata } from 'next';
import Link from 'next/link';
import { Card, PageHeader, Table } from '@/components/ui';
import { CookieSettingsButton } from '@/components/consent/CookieSettingsButton';

export const metadata: Metadata = { title: 'Cookie' };

interface Row {
    name: string;
    owner: string;
    purpose: string;
    ttl: string;
}

const NECESSARY: Row[] = [
    { name: 'access_token (cookie)', owner: 'StroyCheck KZ', purpose: 'Копия токена доступа: по ней сервер понимает, что вы вошли, и открывает закрытые страницы', ttl: '1 день' },
    { name: 'sc_consent (cookie)', owner: 'StroyCheck KZ', purpose: 'Запоминает ваш выбор по cookie, чтобы не показывать баннер при каждом визите', ttl: '12 месяцев' },
    { name: 'access_token, refresh_token (localStorage)', owner: 'StroyCheck KZ', purpose: 'Токены сессии: вы остаётесь в аккаунте между визитами', ttl: 'До выхода из аккаунта' },
    { name: 'user_profile (localStorage)', owner: 'StroyCheck KZ', purpose: 'Копия данных профиля для быстрой отрисовки интерфейса', ttl: 'До выхода из аккаунта' },
    { name: 'theme (localStorage)', owner: 'StroyCheck KZ', purpose: 'Тема оформления: светлая, тёмная или системная', ttl: 'Пока вы не очистите данные сайта' },
    { name: 'google_oauth (sessionStorage)', owner: 'StroyCheck KZ', purpose: 'Служебные значения защиты входа через Google (state, nonce, code_verifier) на время входа', ttl: 'До закрытия вкладки' },
];

const ANALYTICS: Row[] = [
    { name: '_ga', owner: 'Google LLC (Google Analytics)', purpose: 'Отличает один браузер от другого, чтобы считать посетителей без ваших персональных данных', ttl: 'До 2 лет' },
    { name: '_ga_<ID>', owner: 'Google LLC (Google Analytics)', purpose: 'Хранит состояние сеанса, чтобы считать визиты и просмотры страниц', ttl: 'До 2 лет' },
];

function CookieTable({ rows }: { rows: Row[] }) {
    return (
        <Table>
            <thead>
                <tr>
                    <th>Название</th>
                    <th>Кто ставит</th>
                    <th>Зачем</th>
                    <th>Срок</th>
                </tr>
            </thead>
            <tbody>
                {rows.map((r) => (
                    <tr key={r.name}>
                        <td><code>{r.name}</code></td>
                        <td>{r.owner}</td>
                        <td>{r.purpose}</td>
                        <td>{r.ttl}</td>
                    </tr>
                ))}
            </tbody>
        </Table>
    );
}

export default function CookiesPage() {
    return (
        <div className="container container-doc">
            <PageHeader title="Cookie" subtitle="Редакция 1.0 (бета) от 26.11.2026" />

            <Card title="Что такое cookie и зачем они нам">
                <p>
                    Cookie — небольшие файлы, которые сайт сохраняет в вашем браузере. Мы также используем похожие хранилища браузера
                    (localStorage и sessionStorage). Есть две категории: необходимые и аналитические. Рекламных и маркетинговых cookie на сайте нет.
                </p>
            </Card>

            <Card title="Необходимые">
                <p className="text-secondary">
                    Нужны для работы сайта и входа в аккаунт. Согласия не требуют, отключить их нельзя.
                </p>
                <CookieTable rows={NECESSARY} />
            </Card>

            <Card title="Аналитические">
                <p className="text-secondary">
                    Устанавливаются только после вашего согласия. По умолчанию выключены. Без согласия сайт не обращается к серверам Google Analytics.
                    Рекламные функции, персонализация и Google Signals отключены; адреса страниц отправляются без параметров и идентификаторов заказов.
                </p>
                <CookieTable rows={ANALYTICS} />
                <p className="text-secondary">
                    Данные обрабатывает Google LLC по своей <a href="https://policies.google.com/privacy" target="_blank" rel="noopener noreferrer">политике конфиденциальности</a>.
                    Подробнее о наших правилах — в <Link href="/privacy">политике конфиденциальности</Link> StroyCheck KZ.
                </p>
            </Card>

            <Card title="Как изменить выбор">
                <p className="text-secondary">
                    Выбор хранится 12 месяцев. Его можно изменить в любой момент: здесь, в футере сайта («Настройки cookie») или в разделе «Настройки».
                    Если вы отзовёте согласие, мы сразу перестанем отправлять события и удалим cookie Google Analytics (_ga, _ga_*) этого сайта.
                </p>
                <div>
                    <CookieSettingsButton />
                </div>
            </Card>
        </div>
    );
}
