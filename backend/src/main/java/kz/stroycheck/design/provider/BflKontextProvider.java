package kz.stroycheck.design.provider;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Black Forest Labs FLUX Kontext [pro] (PRO plan). The API is asynchronous: submit, poll {@code polling_url},
 * download the signed result URL at once (it lives 10 minutes). The aspect ratio is not passed: the model keeps
 * the proportions of the input.
 *
 * <p>Contract used (BFL docs, not verifiable without a paid key): {@code POST {base}/v1/flux-kontext-pro} with
 * {@code x-key}; the answer has {@code id} and {@code polling_url}; polling statuses {@code Ready}, {@code Pending},
 * {@code Reasoning}/{@code Generating}, {@code Request Moderated}, {@code Content Moderated}, {@code Error},
 * {@code Failed}, {@code Task not found}; the result is {@code result.sample}.
 */
@Slf4j
@Component
public class BflKontextProvider implements DesignImageProvider {

    public static final String ID = "bfl-kontext-pro";
    private static final String NAME = "BFL";

    private final DesignProperties.Bfl config;
    private final RestClient restClient;

    @Autowired
    public BflKontextProvider(DesignProperties properties) {
        this(properties, ProviderHttp.builder(Duration.ofSeconds(10), Duration.ofSeconds(30)));
    }

    BflKontextProvider(DesignProperties properties, RestClient.Builder builder) {
        this.config = properties.getBfl();
        this.restClient = builder.build();
    }

    @Override
    public GeneratedImage generate(SourceImage source, String prompt) {
        if (config.getApiKey() == null || config.getApiKey().isBlank()) {
            log.error("BFL_API_KEY is not set: PRO generation is impossible");
            throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL key is not configured");
        }
        long deadline = System.nanoTime() + config.getTimeout().toNanos();
        String pollingUrl;
        try {
            pollingUrl = submit(source, prompt);
        } catch (RuntimeException e) {
            // before the task id nothing is paid: 429, 5xx and connect errors may be retried by the worker
            throw ProviderHttp.toFailure(NAME, e, status -> status == 429 || status >= 500);
        }
        // from here the task is accepted (and paid): a new submit is never made, so nothing is retryable
        try {
            String sampleUrl = poll(URI.create(pollingUrl), deadline);
            return new GeneratedImage(download(URI.create(sampleUrl), deadline), "image/jpeg");
        } catch (RuntimeException e) {
            throw ProviderHttp.toFailure(NAME, e, null);
        }
    }

    private String submit(SourceImage source, String prompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("prompt", prompt);
        body.put("input_image", Base64.getEncoder().encodeToString(source.bytes()));
        body.put("output_format", "jpeg");
        body.put("safety_tolerance", 2);
        body.put("prompt_upsampling", false);

        JsonNode answer = restClient
                .post()
                .uri(config.getBaseUrl() + "/v1/" + config.getModel())
                .header("x-key", config.getApiKey())
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
        String pollingUrl = answer == null ? "" : answer.path("polling_url").asText("");
        if (pollingUrl.isBlank()) {
            throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: no polling_url");
        }
        if (!isAllowedPollingUrl(pollingUrl)) {
            // the key would be sent there: never to a foreign host
            log.error("BFL: the polling_url has a foreign scheme or host and is not used");
            throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: unexpected polling_url");
        }
        return pollingUrl;
    }

    /** https only; the host is the host of the configured base URL or a bfl.ai host. */
    boolean isAllowedPollingUrl(String url) {
        URI uri = parse(url);
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null) {
            return false;
        }
        URI base = parse(config.getBaseUrl());
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        boolean sameAsBase = base != null && base.getHost() != null && host.equalsIgnoreCase(base.getHost());
        return sameAsBase || isBflHost(host);
    }

    /** The signed result link: https and a bfl.ai host only. */
    static boolean isAllowedSampleUrl(String url) {
        URI uri = parse(url);
        return uri != null
                && "https".equalsIgnoreCase(uri.getScheme())
                && uri.getUserInfo() == null
                && uri.getHost() != null
                && isBflHost(uri.getHost().toLowerCase(Locale.ROOT));
    }

    private static boolean isBflHost(String host) {
        return host.equals("bfl.ai") || host.endsWith(".bfl.ai");
    }

    private static URI parse(String url) {
        try {
            return URI.create(url);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Transient errors are retried on the same polling URL until the deadline: the task is already paid. */
    private String poll(URI uri, long deadline) {
        while (true) {
            ProviderHttp.sleep(config.getPollInterval().toMillis());
            if (System.nanoTime() > deadline) {
                throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: polling timed out");
            }
            JsonNode state;
            try {
                state = restClient
                        .get()
                        .uri(uri)
                        .header("x-key", config.getApiKey())
                        .accept(MediaType.APPLICATION_JSON)
                        .retrieve()
                        .body(JsonNode.class);
            } catch (RuntimeException e) {
                if (ProviderHttp.isTransient(e)) {
                    log.warn(
                            "BFL: transient poll error {}, polling again",
                            e.getClass().getSimpleName());
                    continue;
                }
                throw e;
            }
            String status = state == null ? "" : state.path("status").asText("");
            switch (status.toLowerCase(Locale.ROOT)) {
                case "ready" -> {
                    String sample = state.path("result").path("sample").asText("");
                    if (sample.isBlank()) {
                        throw DesignGenerationException.of(
                                DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: Ready without result.sample");
                    }
                    if (!isAllowedSampleUrl(sample)) {
                        log.error("BFL: the result link has a foreign scheme or host and is not used");
                        throw DesignGenerationException.of(
                                DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: unexpected result link");
                    }
                    return sample;
                }
                case "pending", "reasoning", "generating", "queued", "processing" -> {
                    // keep waiting
                }
                case "request moderated", "content moderated" -> throw DesignGenerationException.of(
                        DesignFailureCode.CONTENT_REJECTED, "BFL: " + status);
                default -> throw DesignGenerationException.of(
                        DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: status '" + status + "'");
            }
        }
    }

    /** The signed URL carries its own authorization: no key is sent. Transient errors repeat the download only. */
    private byte[] download(URI uri, long deadline) {
        while (true) {
            try {
                byte[] bytes = restClient.get().uri(uri).retrieve().body(byte[].class);
                if (bytes == null || bytes.length == 0) {
                    throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "BFL: empty result");
                }
                return bytes;
            } catch (RuntimeException e) {
                if (!ProviderHttp.isTransient(e) || System.nanoTime() > deadline) {
                    throw e;
                }
                log.warn(
                        "BFL: transient download error {}, downloading again",
                        e.getClass().getSimpleName());
                ProviderHttp.sleep(config.getPollInterval().toMillis());
            }
        }
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public java.time.Duration timeout() {
        return config.getTimeout();
    }

    @Override
    public String model() {
        return config.getModel();
    }
}
