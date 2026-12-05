export type ChatRole = 'CUSTOMER' | 'BRIGADE';

export interface OrderChatCounterpart {
    userId: string;
    name: string;
    role: ChatRole;
}

/** GET /orders/{id}/chat. При available=false остальные поля null/0 */
export interface OrderChatSummary {
    available: boolean;
    canWrite: boolean;
    unreadCount: number;
    lastMessageAt: string | null;
    counterpart: OrderChatCounterpart | null;
}

export interface OrderMessageAttachment {
    id: string;
    /** Presigned-ссылка, живёт 1 час */
    url: string;
    contentType: string;
    sizeBytes: number;
}

export interface OrderMessage {
    id: string;
    senderId: string;
    senderName: string;
    senderRole: ChatRole;
    mine: boolean;
    text: string | null;
    attachments: OrderMessageAttachment[];
    createdAt: string;
}

export interface OrderMessagesPage {
    /** По возрастанию createdAt */
    items: OrderMessage[];
    hasMore: boolean;
}

export interface GetMessagesParams {
    before?: string;
    after?: string;
    size?: number;
}

export const CHAT_MAX_FILES = 5;
export const CHAT_MAX_FILE_BYTES = 10 * 1024 * 1024;
export const CHAT_MAX_TEXT = 4000;
export const CHAT_ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
