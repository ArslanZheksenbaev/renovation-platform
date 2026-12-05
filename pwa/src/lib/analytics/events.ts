/** Корзины сумм в тенге: точные суммы в аналитику не уходят */
export type AmountBucket = '<500k' | '500k-2m' | '2m-5m' | '>5m';

export function amountBucket(amount: number): AmountBucket {
    if (amount < 500_000) return '<500k';
    if (amount < 2_000_000) return '500k-2m';
    if (amount <= 5_000_000) return '2m-5m';
    return '>5m';
}

export type AuthMethod = 'email' | 'google';
export type AnalyticsRole = 'customer' | 'brigade' | 'admin';

/** UserRole бэкенда → значение параметра */
export function roleParam(role: 'CUSTOMER' | 'BRIGADE' | 'ADMIN'): AnalyticsRole {
    return role === 'BRIGADE' ? 'brigade' : role === 'ADMIN' ? 'admin' : 'customer';
}

/** Все события воронки (ТЗ-5, п. 6). Произвольные имена и параметры tsc не пропустит. */
export type AnalyticsEvent =
    | { name: 'page_view'; page_path: string; page_title: string }
    | { name: 'sign_up_start'; method: AuthMethod; role: AnalyticsRole }
    | { name: 'sign_up'; method: AuthMethod; role: AnalyticsRole }
    | { name: 'login'; method: AuthMethod }
    | { name: 'google_link'; source: 'profile' | 'auto' }
    | { name: 'email_verified' }
    | { name: 'phone_verify'; source: 'profile' | 'onboarding' | 'contract' }
    | { name: 'phone_change' }
    | { name: 'order_create'; amount_bucket: AmountBucket; milestones_count: number }
    | { name: 'order_publish'; specializations_count: number }
    | { name: 'order_assign' }
    | { name: 'response_submit'; kind: 'agree' | 'own_split' }
    | { name: 'response_select'; responses_count: number }
    | { name: 'contract_sign'; party: 'customer' | 'brigade' }
    | { name: 'milestone_submit'; photos_count: number }
    | { name: 'milestone_accept' }
    | { name: 'payment_confirm'; amount_bucket: AmountBucket }
    | { name: 'dispute_open'; type: 'MILESTONE' | 'PAYMENT' }
    | { name: 'brigade_verify_request' };

/** События, которые отправляет `track` (page_view уходит только через `pageView`) */
export type TrackableEvent = Exclude<AnalyticsEvent, { name: 'page_view' }>;
