import { create } from 'zustand';
import type { Specialization } from '@/types/brigade.types';
import type { Order } from '@/types/order.types';

export type OrderDraftStep = 1 | 2 | 3 | 4;

export interface DraftCriterion {
    text: string;
    photoRequired: boolean;
}

export interface ParsedMilestone {
    title: string;
    description: string;
    /** Доля от общей суммы, % — подсказка при вводе суммы */
    estimatedPercent: number;
    amount: number;
    /** Срок этапа, YYYY-MM-DD */
    dueDate?: string;
    /** Критерии приёмки этапа (ТЗ-2): минимум один */
    criteria?: DraftCriterion[];
}

/** Как искать исполнителя: опубликовать заказ (отклики) или выбрать бригаду из каталога */
export type AssignMode = 'publish' | 'catalog';

export interface OrderDraft {
    title: string;
    description: string;
    address: string;
    city: string;
    totalAmount: number;
    /** 1–3 специализации: нужны для публикации в ленте */
    specializations: Specialization[];
    assignMode: AssignMode;
    milestones: ParsedMilestone[];
    selectedBrigadeId: string;
    selectedBrigadeName: string;
    /** Редактируемый черновик (DRAFT); пусто — новый заказ */
    editingOrderId: string;
    /** Заказ опубликован: можно менять только этапы (ТЗ-4, п. 5.4) */
    milestonesOnly: boolean;
    createdOrderId: string;
    currentStep: OrderDraftStep;
}

interface OrderDraftState extends OrderDraft {
    setStep: (step: OrderDraftStep) => void;
    nextStep: () => void;
    prevStep: () => void;
    setDetails: (data: Pick<OrderDraft, 'title' | 'address' | 'city' | 'totalAmount'> & { description?: string }) => void;
    setSpecializations: (specializations: Specialization[]) => void;
    setAssignMode: (mode: AssignMode) => void;
    setMilestones: (milestones: ParsedMilestone[]) => void;
    updateMilestone: (index: number, data: Partial<ParsedMilestone>) => void;
    addMilestone: () => void;
    removeMilestone: (index: number) => void;
    moveMilestone: (index: number, delta: -1 | 1) => void;
    /** Разбить сумму по процентам (типовая разбивка) */
    applySplit: (percents: number[], titles?: string[]) => void;
    selectBrigade: (id: string, name: string) => void;
    setCreatedOrderId: (id: string) => void;
    loadOrder: (order: Order) => void;
    reset: () => void;
}

/** Типовая разбивка ремонта: демонтаж / черновые / чистовые / финал */
export const TYPICAL_SPLIT = {
    titles: ['Демонтаж и подготовка', 'Черновые работы', 'Чистовая отделка', 'Финальные работы и уборка'],
    percents: [10, 40, 35, 15],
};

const emptyMilestone = (): ParsedMilestone => ({ title: '', description: '', estimatedPercent: 0, amount: 0, criteria: [] });

const initialState: OrderDraft = {
    title: '',
    description: '',
    address: '',
    city: '',
    totalAmount: 0,
    specializations: [],
    assignMode: 'publish',
    milestones: [],
    selectedBrigadeId: '',
    selectedBrigadeName: '',
    editingOrderId: '',
    milestonesOnly: false,
    createdOrderId: '',
    currentStep: 1,
};

/** Разбить сумму по процентам так, чтобы остаток от округления попал в последний этап */
function splitAmounts(total: number, percents: number[]): number[] {
    const amounts = percents.map((p) => Math.floor((total * p) / 100));
    const rest = total - amounts.reduce((s, a) => s + a, 0);
    if (amounts.length) amounts[amounts.length - 1] += rest;
    return amounts;
}

export const useOrderDraftStore = create<OrderDraftState>((set, get) => ({
    ...initialState,

    setStep: (step) => set({ currentStep: step }),
    nextStep: () => {
        const { currentStep } = get();
        if (currentStep < 4) set({ currentStep: (currentStep + 1) as OrderDraftStep });
    },
    prevStep: () => {
        const { currentStep } = get();
        if (currentStep > 1) set({ currentStep: (currentStep - 1) as OrderDraftStep });
    },

    setDetails: (data) => {
        const { milestones, totalAmount } = get();
        // Сумма заказа изменилась: пересчитываем этапы, заданные в процентах
        const changed = data.totalAmount !== totalAmount && milestones.some((m) => m.estimatedPercent > 0);
        set({
            ...data,
            milestones: changed
                ? milestones.map((m, i, arr) => ({
                    ...m,
                    amount: splitAmounts(data.totalAmount, arr.map((x) => x.estimatedPercent))[i],
                }))
                : milestones,
        });
    },

    setSpecializations: (specializations) => set({ specializations }),
    setAssignMode: (assignMode) => set({ assignMode }),

    setMilestones: (milestones) => set({ milestones }),

    updateMilestone: (index, data) => {
        const milestones = [...get().milestones];
        milestones[index] = { ...milestones[index], ...data };
        set({ milestones });
    },

    addMilestone: () => set({ milestones: [...get().milestones, emptyMilestone()] }),

    removeMilestone: (index) => set({ milestones: get().milestones.filter((_, i) => i !== index) }),

    moveMilestone: (index, delta) => {
        const milestones = [...get().milestones];
        const to = index + delta;
        if (to < 0 || to >= milestones.length) return;
        [milestones[index], milestones[to]] = [milestones[to], milestones[index]];
        set({ milestones });
    },

    applySplit: (percents, titles) => {
        const { totalAmount, milestones } = get();
        const amounts = splitAmounts(totalAmount, percents);
        set({
            milestones: percents.map((p, i) => ({
                ...(milestones[i] ?? emptyMilestone()),
                title: titles?.[i] ?? milestones[i]?.title ?? '',
                estimatedPercent: p,
                amount: amounts[i],
            })),
        });
    },

    selectBrigade: (id, name) => set(id ? { selectedBrigadeId: id, selectedBrigadeName: name, assignMode: 'catalog' } : { selectedBrigadeId: id, selectedBrigadeName: name }),

    setCreatedOrderId: (id) => set({ createdOrderId: id }),

    loadOrder: (order) =>
        set({
            ...initialState,
            editingOrderId: order.id,
            milestonesOnly: order.status === 'PUBLISHED',
            currentStep: order.status === 'PUBLISHED' ? 2 : 1,
            title: order.title,
            description: order.description ?? '',
            address: order.address,
            city: order.city,
            totalAmount: order.totalAmount,
            specializations: order.specializations ?? [],
            milestones: [...(order.milestones ?? [])]
                .sort((a, b) => a.sortOrder - b.sortOrder)
                .map((m) => ({
                    title: m.title,
                    description: m.description ?? '',
                    estimatedPercent: Number(m.percentOfTotal ?? 0),
                    amount: m.amount,
                    dueDate: m.dueDate ?? undefined,
                    criteria: (m.criteria ?? []).filter((c) => c.state === 'ACTIVE').map((c) => ({ text: c.text, photoRequired: c.photoRequired })),
                })),
        }),

    reset: () => set(initialState),
}));
