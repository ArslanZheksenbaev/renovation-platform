'use client';

import { useEffect } from 'react';
import { AlertTriangle } from 'lucide-react';
import { Button } from '@/components/Button';
import { Card, Empty } from '@/components/ui';

export default function ErrorPage({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
    useEffect(() => {
        console.error('[App Error]', error);
    }, [error]);

    return (
        <div className="container container-narrow">
            <Card>
                <Empty
                    icon={<AlertTriangle size={26} />}
                    title="Что-то пошло не так"
                    text={<>Мы уже знаем об ошибке. Попробуйте ещё раз{error.digest ? <> — код ошибки <span className="mono">{error.digest}</span></> : ''}.</>}
                    action={
                        <div style={{ display: 'flex', gap: 8 }}>
                            <Button onClick={reset}>Попробовать снова</Button>
                            <Button variant="secondary" href="/">На главную</Button>
                        </div>
                    }
                />
            </Card>
        </div>
    );
}
