import type { MetadataRoute } from 'next'

export default function manifest(): MetadataRoute.Manifest {
    return {
        name: 'StroyCheck KZ',
        short_name: 'StroyCheck',
        description: 'Система контроля качества и управления строительными проектами в Казахстане',
        start_url: '/',
        display: 'standalone',
        orientation: 'portrait',
        background_color: '#F4F6F9',
        theme_color: '#1E3A5F',
        lang: 'ru',
        categories: ['business', 'productivity'],
        icons: [
            {
                src: '/icon-192.png',
                sizes: '192x192',
                type: 'image/png',
            },
            {
                src: '/icon-512.png',
                sizes: '512x512',
                type: 'image/png',
            },
            {
                src: '/icon-maskable-192.png',
                sizes: '192x192',
                type: 'image/png',
                purpose: 'maskable',
            },
            {
                src: '/icon-maskable-512.png',
                sizes: '512x512',
                type: 'image/png',
                purpose: 'maskable',
            },
        ],
        screenshots: [
            {
                src: '/screenshot-mobile.png',
                sizes: '390x844',
                type: 'image/png',
                // @ts-ignore
                form_factor: 'narrow',
            },
        ],
        shortcuts: [
            {
                name: 'Мои заказы',
                short_name: 'Заказы',
                description: 'Перейти к списку заказов',
                url: '/orders',
                icons: [{ src: '/icon-192.png', sizes: '192x192' }],
            },
        ],
    }
}
