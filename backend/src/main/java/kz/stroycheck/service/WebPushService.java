package kz.stroycheck.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.security.GeneralSecurityException;
import java.security.Security;
import java.util.Map;
import kz.stroycheck.entity.PushSubscription;
import kz.stroycheck.repository.PushSubscriptionRepository;
import lombok.extern.slf4j.Slf4j;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import nl.martijndwars.webpush.Subscription;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.jose4j.lang.JoseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class WebPushService {

    @Value("${push.vapid.public-key:}")
    private String publicKey;

    @Value("${push.vapid.private-key:}")
    private String privateKey;

    @Value("${push.vapid.subject:mailto:admin@stroycheck.kz}")
    private String subject;

    @Value("${frontend.url:http://localhost:3000}")
    private String frontendUrl;

    private PushService pushService;
    private final ObjectMapper objectMapper;
    private final PushSubscriptionRepository pushSubscriptionRepository;

    public WebPushService(ObjectMapper objectMapper, PushSubscriptionRepository pushSubscriptionRepository) {
        this.objectMapper = objectMapper;
        this.pushSubscriptionRepository = pushSubscriptionRepository;
        // Register BouncyCastle Provider required for webpush encryption
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @PostConstruct
    private void init() {
        if (publicKey == null || publicKey.isBlank() || privateKey == null || privateKey.isBlank()) {
            log.warn("VAPID keys not configured. Web Push notifications will be disabled.");
            return;
        }
        try {
            pushService = new PushService();
            pushService.setPublicKey(publicKey);
            pushService.setPrivateKey(privateKey);
            pushService.setSubject(subject);
            log.info("WebPushService initialized successfully");
        } catch (GeneralSecurityException e) {
            log.error("Failed to initialize WebPushService: {}", e.getMessage());
        }
    }

    public void sendPush(PushSubscription pushSubscription, String title, String body, String link) {
        if (pushService == null) {
            return; // Not configured
        }

        try {
            Subscription.Keys keys = new Subscription.Keys(pushSubscription.getP256dh(), pushSubscription.getAuth());
            Subscription subscription = new Subscription(pushSubscription.getEndpoint(), keys);

            String fullUrl = (link != null && link.startsWith("/")) ? frontendUrl + link : frontendUrl;

            Map<String, String> payloadMap = Map.of(
                    "title", title,
                    "body", body != null ? body : "",
                    "link", fullUrl);

            String payload = objectMapper.writeValueAsString(payloadMap);
            Notification notification = new Notification(subscription, payload);

            HttpResponse response = pushService.send(notification);
            int statusCode = response.getStatusLine().getStatusCode();
            if (statusCode == 410 || statusCode == 404) {
                log.warn(
                        "Push subscription is invalid or expired. Removing from DB: {}",
                        pushSubscription.getEndpoint());
                pushSubscriptionRepository.delete(pushSubscription);
            } else if (statusCode >= 400) {
                log.error(
                        "Failed to send push notification. Status code: {}, Endpoint: {}",
                        statusCode,
                        pushSubscription.getEndpoint());
            } else {
                log.debug("Push sent successfully to endpoint: {}", pushSubscription.getEndpoint());
            }
        } catch (JoseException | GeneralSecurityException e) {
            log.error(
                    "Security/encryption error while sending push notification to {}: {}",
                    pushSubscription.getEndpoint(),
                    e.getMessage());
        } catch (Exception e) {
            log.error(
                    "Network/unexpected error while sending push notification to {}: {}",
                    pushSubscription.getEndpoint(),
                    e.getMessage());
            throw new RuntimeException("Push failed, should retry", e); // rethrow so Kafka consumer retries
        }
    }
}
