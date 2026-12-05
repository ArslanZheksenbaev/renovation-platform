import type { Metadata } from 'next';
import { SearchX } from 'lucide-react';
import { Button } from '@/components/Button';
import { Card, Empty } from '@/components/ui';

export const metadata: Metadata = { title: 'Страница не найдена' };

export default function NotFound() {
    return (
        <div className="container container-narrow">
            <Card>
                <Empty
                    icon={<SearchX size={26} />}
                    title="Страница не найдена"
                    text="Возможно, ссылка устарела или заказ удалён. Проверьте адрес или вернитесь на главную."
                    action={<Button href="/">На главную</Button>}
                />
            </Card>
        </div>
    );
}
