import React from 'react';
import { Banner, PageHeader } from '@/components/ui';
import styles from './LegalDocument.module.css';

export interface LegalSection {
    id: string;
    title: string;
    paragraphs: React.ReactNode[];
}

/** Юридический документ: оглавление слева (sticky), версия и дата редакции */
export function LegalDocument({ title, version, date, intro, sections }: {
    title: string;
    version: string;
    date: string;
    intro?: React.ReactNode;
    sections: LegalSection[];
}) {
    return (
        <div className="container container-doc">
            <PageHeader title={title} subtitle={`Редакция ${version} от ${date}`} />
            <Banner tone="info">Текст в редакции для бета-версии и проходит проверку юристом. Об изменениях мы сообщим заранее.</Banner>
            <div className={styles.layout}>
                <nav className={styles.toc} aria-label="Оглавление">
                    <span className={styles.tocTitle}>Содержание</span>
                    {sections.map((s, i) => <a key={s.id} href={`#${s.id}`}>{i + 1}. {s.title}</a>)}
                </nav>
                <article className={styles.doc}>
                    {intro && <p className={styles.intro}>{intro}</p>}
                    {sections.map((s, i) => (
                        <section key={s.id} id={s.id} className={styles.section}>
                            <h2>{i + 1}. {s.title}</h2>
                            {s.paragraphs.map((p, j) => <p key={j}><span className={styles.num}>{i + 1}.{j + 1}.</span> {p}</p>)}
                        </section>
                    ))}
                </article>
            </div>
        </div>
    );
}
