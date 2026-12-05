import { notificationsApi } from '@/api/notifications.api';

// Helper function to convert base64 to Uint8Array required by Push API
function urlBase64ToUint8Array(base64String: string) {
    const padding = '='.repeat((4 - (base64String.length % 4)) % 4);
    const base64 = (base64String + padding).replace(/-/g, '+').replace(/_/g, '/');
    const rawData = window.atob(base64);
    const outputArray = new Uint8Array(rawData.length);
    for (let i = 0; i < rawData.length; ++i) {
        outputArray[i] = rawData.charCodeAt(i);
    }
    return outputArray;
}

export async function subscribeToPushNotifications() {
    if (!('serviceWorker' in navigator) || !('PushManager' in window)) {
        console.warn('Push notifications are not supported in this browser.');
        return;
    }

    const vapidPublicKey = process.env.NEXT_PUBLIC_VAPID_PUBLIC_KEY;
    if (!vapidPublicKey) {
        console.warn('VAPID public key is not configured.');
        return;
    }

    try {
        const registration = await navigator.serviceWorker.ready;

        // Check if already subscribed
        const existingSubscription = await registration.pushManager.getSubscription();
        if (existingSubscription) {
            // Send it to the server again just in case it wasn't saved or token changed
            await sendSubscriptionToServer(existingSubscription);
            return;
        }

        // Request permission
        const permission = await Notification.requestPermission();
        if (permission !== 'granted') {
            console.log('Push notification permission denied.');
            return;
        }

        // Subscribe to PushManager
        const subscription = await registration.pushManager.subscribe({
            userVisibleOnly: true,
            applicationServerKey: urlBase64ToUint8Array(vapidPublicKey),
        });

        // Send to server
        await sendSubscriptionToServer(subscription);
        console.log('Successfully subscribed to push notifications.');
    } catch (error) {
        console.error('Failed to subscribe to push notifications:', error);
    }
}

async function sendSubscriptionToServer(subscription: PushSubscription) {
    const subscriptionData = JSON.parse(JSON.stringify(subscription));
    const endpoint = subscriptionData.endpoint;
    const p256dh = subscriptionData.keys.p256dh;
    const auth = subscriptionData.keys.auth;

    await notificationsApi.subscribePush(endpoint, p256dh, auth);
}
