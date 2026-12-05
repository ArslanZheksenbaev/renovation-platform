import type { Metadata, Viewport } from "next";
import "./globals.css";
import { Providers } from "@/components/Providers";
import { AppShell } from "@/components/shell/AppShell";
import { AnalyticsProvider } from "@/components/consent/AnalyticsProvider";
import { CookieBanner } from "@/components/consent/CookieBanner";
import { THEME_BOOTSTRAP_SCRIPT } from "@/store/theme";

export const metadata: Metadata = {
  title: {
    default: "StroyCheck KZ — ремонт и стройка по этапам",
    template: "%s — StroyCheck KZ",
  },
  description:
    "Маркетплейс строительных бригад Казахстана: договор с SMS-подписью, приёмка этапов по критериям, фотоотчёт и пакет документов.",
  manifest: "/manifest.json",
  appleWebApp: {
    capable: true,
    statusBarStyle: "default",
    title: "StroyCheck",
  },
};

export const viewport: Viewport = {
  themeColor: "#1E3A5F",
  width: "device-width",
  initialScale: 1,
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="ru" data-theme="light" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: THEME_BOOTSTRAP_SCRIPT }} />
      </head>
      <body>
        <Providers>
          <AppShell>{children}</AppShell>
          <AnalyticsProvider />
          <CookieBanner />
        </Providers>
      </body>
    </html>
  );
}
