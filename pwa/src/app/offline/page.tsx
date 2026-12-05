import type { Metadata } from 'next';
import { WifiOff } from 'lucide-react';
import { Button } from '@/components/Button';
import { Card, Empty } from '@/components/ui';

export const metadata: Metadata = { title: 'Нет соединения', description: 'Отсутствует подключение к интернету' };

export default function OfflinePage() {
    return (
        <div className="container container-narrow" style={{ minHeight: '100vh', justifyContent: 'center' }}>
            <Card>
                <Empty
                    icon={<WifiOff size={26} />}
                    title="Нет соединения"
                    text="Проверьте подключение к интернету и попробуйте снова. Открытые ранее заказы доступны из кэша, но изменения сохранятся только при подключении."
                    action={<Button href="/orders">Попробовать снова</Button>}
                />
            </Card>
        </div>
    );
}
