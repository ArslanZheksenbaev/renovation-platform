import type { Metadata } from 'next';
import { Hero } from '@/components/landing/Hero';
import { Pains } from '@/components/landing/Pains';
import { HowItWorks } from '@/components/landing/HowItWorks';
import { ProductShots } from '@/components/landing/ProductShots';
import { DesignEstimate } from '@/components/landing/DesignEstimate';
import { Trust } from '@/components/landing/Trust';
import { BrigadesPreview } from '@/components/landing/BrigadesPreview';
import { Audiences } from '@/components/landing/Audiences';
import { FinalCta } from '@/components/landing/FinalCta';
import { LandingLinks } from '@/components/landing/LandingLinks';
import { LandingRedirect } from '@/components/landing/LandingRedirect';
import { LandingEffects } from '@/components/landing/LandingEffects';
import { t } from '@/components/landing/landing.texts';
import styles from '@/components/landing/landing.module.css';

export const metadata: Metadata = {
    title: { absolute: t.meta.title },
    description: t.meta.description,
};

export default function LandingPage() {
    return (
        <LandingRedirect>
            <LandingEffects />
            <div className={styles.page}>
                <Hero />
                <Pains />
                <HowItWorks />
                <ProductShots />
                <DesignEstimate />
                <Trust />
                <BrigadesPreview />
                <Audiences />
                <FinalCta />
                <LandingLinks />
            </div>
        </LandingRedirect>
    );
}
