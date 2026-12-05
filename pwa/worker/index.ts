// Custom Service Worker for Push Notifications
declare const self: ServiceWorkerGlobalScope;

self.addEventListener('push', (event) => {
    const data = event.data?.json();
    if (!data) return;

    const title = data.title || 'Новое уведомление';
    const options: NotificationOptions = {
        body: data.body,
        icon: '/icon-192.png',
        badge: '/icon-192.png', // Small icon for Android notification bar
        vibrate: [200, 100, 200],
        data: {
            url: data.link || '/',
        },
    };

    event.waitUntil(self.registration.showNotification(title, options));
});

self.addEventListener('notificationclick', (event) => {
    event.notification.close();
    
    // Open the app to the given URL
    event.waitUntil(
        self.clients.matchAll({ type: 'window' }).then((clientList) => {
            const targetUrl = event.notification.data.url;
            
            // If window already open, focus and navigate
            for (const client of clientList) {
                if (client.url.includes(self.location.origin) && 'focus' in client) {
                    client.navigate(targetUrl);
                    return client.focus();
                }
            }
            
            // Otherwise open new window
            if (self.clients.openWindow) {
                return self.clients.openWindow(targetUrl);
            }
        })
    );
});
