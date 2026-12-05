import { z } from 'zod';

// Телефон в казахстанском формате
const kzPhone = z
    .string()
    .regex(/^\+7\d{10}$/, 'Введите номер в формате +7XXXXXXXXXX');

// ─── Auth ─────────────────────────────────────────────────────────────────────
export const loginSchema = z.object({
    email: z.string().email('Введите корректный email'),
    password: z.string().min(6, 'Минимум 6 символов'),
});
export type LoginFormData = z.infer<typeof loginSchema>;

export const registerSchema = z.object({
    fullName: z.string().min(2, 'Введите имя и фамилию').max(100),
    email: z.string().email('Введите корректный email'),
    phone: kzPhone,
    password: z.string().min(6, 'Минимум 6 символов'),
    role: z.enum(['CUSTOMER', 'BRIGADE']),
});
export type RegisterFormData = z.infer<typeof registerSchema>;

// ─── Order ────────────────────────────────────────────────────────────────────
export const createOrderSchema = z.object({
    title: z.string().min(5, 'Минимум 5 символов').max(500),
    description: z.string().max(2000).optional(),
    address: z.string().min(5, 'Введите адрес').max(500),
    city: z.string().min(2, 'Введите город').max(100),
    totalAmount: z
        .number()
        .positive('Сумма должна быть больше 0')
        .int('Сумма в целых числах (тенге)'),
});
export type CreateOrderFormData = z.infer<typeof createOrderSchema>;

// ─── Milestone ────────────────────────────────────────────────────────────────
export const milestoneSchema = z.object({
    title: z.string().min(3, 'Минимум 3 символа').max(500),
    description: z.string().max(1000).optional(),
    amount: z.number().positive('Сумма должна быть больше 0').int(),
    percentOfTotal: z.number().min(0).max(100).optional(),
    sortOrder: z.number().int(),
    dueDate: z.string().optional(),
});

export const disputeSchema = z.object({
    description: z.string().min(10, 'Опишите проблему подробнее').max(2000),
});
export type DisputeFormData = z.infer<typeof disputeSchema>;

export const reviewSchema = z.object({
    rating: z.number().min(1).max(5),
    comment: z.string().max(500).optional(),
});
export type ReviewFormData = z.infer<typeof reviewSchema>;
