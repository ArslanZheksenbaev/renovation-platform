'use client';

import React, { Suspense, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { KeyRound, LogOut, MailCheck, Trash2 } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { Badge, Banner, Card, PageHeader, layout } from '@/components/ui';
import { authApi } from '@/api/auth.api';
import { useAuthProviders } from '@/hooks/useAuthProviders';
import { apiErrorCode, googleErrorText, startGoogleAuth } from '@/lib/googleAuth';
import { useAuthStore } from '@/store/auth';
import { formatDate } from '@/utils/format';
import type { GoogleStatus } from '@/types/auth';
import styles from './security.module.css';

const googleStatusKey = ['auth', 'google', 'status'] as const;

function GoogleIcon() {
    return (
        <svg width="20" height="20" viewBox="0 0 48 48" aria-hidden>
            <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
            <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
            <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
            <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
        </svg>
    );
}

/** Блок «Вход через Google»: привязка и отвязка */
function GoogleCard() {
    const params = useSearchParams();
    const queryClient = useQueryClient();
    const { data: providers } = useAuthProviders();
    const enabled = providers?.google.enabled === true;
    const { data: status, isLoading } = useQuery({ queryKey: googleStatusKey, queryFn: authApi.googleStatus, enabled });
    const [confirmUnlink, setConfirmUnlink] = useState(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');

    if (!enabled) return null;

    const result = params.get('google');
    const resultCode = params.get('code') ?? undefined;

    const link = async () => {
        if (!providers) return;
        setBusy(true);
        setError('');
        try {
            await startGoogleAuth({
                mode: 'link',
                from: '/profile/security',
                clientId: providers.google.clientId,
                providerMode: providers.google.mode,
            });
        } catch {
            setError('Не удалось начать привязку. Попробуйте ещё раз.');
            setBusy(false);
        }
    };

    const unlink = async () => {
        setBusy(true);
        setError('');
        try {
            const next = await authApi.googleUnlink();
            queryClient.setQueryData<GoogleStatus>(googleStatusKey, next);
            setConfirmUnlink(false);
        } catch (err) {
            const { code, status: http } = apiErrorCode(err);
            setError(googleErrorText(code, http));
        } finally {
            setBusy(false);
        }
    };

    return (
        <Card title="Вход через Google" icon={<GoogleIcon />}>
            {result === 'linked' && <Banner tone="success">Google-аккаунт привязан.</Banner>}
            {result === 'error' && <Banner tone="danger">{googleErrorText(resultCode)}</Banner>}
            {error && <Banner tone="danger">{error}</Banner>}

            {isLoading || !status ? (
                <p className="text-secondary">Загружаем…</p>
            ) : status.linked ? (
                <>
                    <div className={styles.row}>
                        <p>
                            <span className={styles.value}>Google: {status.email}</span>
                            {status.linkedAt && <span className="text-secondary">, привязан {formatDate(status.linkedAt)}</span>}
                        </p>
                        {!confirmUnlink && (
                            <Button
                                variant="secondary"
                                onClick={() => setConfirmUnlink(true)}
                                disabled={!status.hasPassword}
                                title={status.hasPassword ? undefined : 'Это единственный способ входа'}
                            >
                                Отвязать
                            </Button>
                        )}
                    </div>
                    {!status.hasPassword && <p className="text-secondary">Это единственный способ входа.</p>}
                    {confirmUnlink && (
                        <Banner
                            tone="warning"
                            title="Отвязать Google?"
                            action={
                                <div className={styles.actions}>
                                    <Button size="sm" variant="secondary" onClick={() => setConfirmUnlink(false)} disabled={busy}>Отмена</Button>
                                    <Button size="sm" variant="danger" onClick={unlink} isLoading={busy}>Отвязать</Button>
                                </div>
                            }
                        >
                            Входить через Google больше не получится, только по паролю.
                        </Banner>
                    )}
                </>
            ) : (
                <div className={styles.row}>
                    <p className="text-secondary">Привяжите Google-аккаунт, чтобы входить в один клик.</p>
                    <Button variant="secondary" onClick={link} isLoading={busy}>Привязать Google</Button>
                </div>
            )}
        </Card>
    );
}

/** Безопасность аккаунта: email, выход на всех устройствах, смена пароля и удаление — через поддержку */
export default function SecurityPage() {
    const router = useRouter();
    const { user, logout } = useAuthStore();
    const [confirmLogout, setConfirmLogout] = useState(false);
    const [busy, setBusy] = useState(false);

    const logoutEverywhere = async () => {
        setBusy(true);
        try {
            // /auth/logout отзывает все refresh-токены пользователя
            await authApi.logout();
        } catch {
            // локально выходим в любом случае
        }
        logout();
        router.push('/login');
    };

    return (
        <div className="container container-narrow">
            <PageHeader crumbs={[{ label: 'Профиль', href: '/profile' }, { label: 'Безопасность' }]} title="Безопасность" />

            <Card title="Email" icon={<MailCheck size={20} />}>
                <div className={styles.row}>
                    <div>
                        <p className={styles.value}>{user?.email}</p>
                        <p className="text-secondary">На email приходят коды подтверждения и важные уведомления.</p>
                    </div>
                    {user?.isEmailVerified
                        ? <Badge tone="success">Подтверждён</Badge>
                        : <Button size="sm" href="/profile/verify">Подтвердить</Button>}
                </div>
            </Card>

            {user && user.role !== 'ADMIN' && (
                <Suspense>
                    <GoogleCard />
                </Suspense>
            )}

            <Card title="Пароль" icon={<KeyRound size={20} />}>
                <p className="text-secondary">
                    Смена пароля в веб-версии пока недоступна. Если вы забыли пароль или хотите сменить его, напишите
                    в поддержку — мы проверим владельца аккаунта и поможем.
                </p>
                <div><Button variant="secondary" href="/support">Написать в поддержку</Button></div>
            </Card>

            <Card title="Сеансы" icon={<LogOut size={20} />}>
                <div className={styles.row}>
                    <p className="text-secondary">
                        Выход на всех устройствах отзывает все сохранённые входы, включая этот. Понадобится войти заново.
                    </p>
                    <Button variant="secondary" onClick={() => setConfirmLogout(true)}>Выйти на всех устройствах</Button>
                </div>
            </Card>

            <Card title="Удаление аккаунта" icon={<Trash2 size={20} />} className={styles.danger}>
                <Banner tone="warning">
                    Удалить аккаунт можно после завершения всех активных заказов. Договоры, акты и журнал по
                    завершённым заказам хранятся по требованиям закона.
                </Banner>
                <div className={layout.stack}>
                    <div><Button variant="danger" href="/support">Запросить удаление через поддержку</Button></div>
                </div>
            </Card>

            <Modal isOpen={confirmLogout} onClose={() => setConfirmLogout(false)} title="Выйти на всех устройствах?" size="sm">
                <p className="text-secondary">Все сохранённые входы будут завершены, включая текущий.</p>
                <div className={styles.actions}>
                    <Button variant="secondary" onClick={() => setConfirmLogout(false)} disabled={busy}>Отмена</Button>
                    <Button onClick={logoutEverywhere} isLoading={busy}>Выйти везде</Button>
                </div>
            </Modal>
        </div>
    );
}
