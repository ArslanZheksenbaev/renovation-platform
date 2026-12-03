package kz.stroycheck.design.provider;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Google Gemini image model "Nano Banana 2 Lite" through the Interactions API (FREE plan): the photo and the
 * text go in one request, the picture comes back in the answer.
 *
 * <p>The format of the answer is documented incompletely, so it is parsed defensively: the picture is looked up in
 * {@code steps[].content[]} (step type {@code model_output}, content type {@code image}, field {@code data}) and in
 * {@code output_image.data}. Without a picture the answer is treated as a moderation refusal when it mentions
 * blocking or safety, otherwise as a provider failure. Unconfirmed: the exact request shape
 * ({@code response_format}) and the blocked-answer markers; check on the first real calls.
 */
@Slf4j
@Component
public class GeminiImageProvider implements DesignImageProvider {

    public static final String ID = "gemini";
    private static final String NAME = "Gemini";

    /** Aspect ratios accepted by the model. */
    static final List<int[]> RATIOS = List.of(
            new int[] {1, 1},
            new int[] {3, 2},
            new int[] {2, 3},
            new int[] {3, 4},
            new int[] {4, 3},
            new int[] {4, 5},
            new int[] {5, 4},
            new int[] {9, 16},
            new int[] {16, 9},
            new int[] {21, 9});

    private static final List<String> BLOCK_MARKERS =
            List.of("safety", "blocked", "block_reason", "prohibited", "recitation", "moderat");

    private final DesignProperties.Gemini config;
    private final RestClient restClient;

    @Autowired
    public GeminiImageProvider(DesignProperties properties) {
        this(
                properties,
                ProviderHttp.builder(
                        Duration.ofSeconds(10), properties.getGemini().getTimeout()));
    }

    GeminiImageProvider(DesignProperties properties, RestClient.Builder builder) {
        this.config = properties.getGemini();
        this.restClient = builder.build();
    }

    @Override
    public GeneratedImage generate(SourceImage source, String prompt) {
        if (config.getApiKey() == null || config.getApiKey().isBlank()) {
            log.error("GEMINI_API_KEY is not set: FREE generation is impossible");
            throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "Gemini key is not configured");
        }
        Map<String, Object> responseFormat = new LinkedHashMap<>();
        responseFormat.put("type", "image");
        responseFormat.put("mime_type", "image/jpeg");
        responseFormat.put("image_size", "1K");
        responseFormat.put("aspect_ratio", nearestAspectRatio(source.width(), source.height()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModel());
        body.put(
                "input",
                List.of(
                        Map.of("type", "text", "text", prompt),
                        Map.of(
                                "type",
                                "image",
                                "mime_type",
                                source.contentType(),
                                "data",
                                Base64.getEncoder().encodeToString(source.bytes()))));
        body.put("response_format", responseFormat);

        JsonNode answer;
        try {
            answer = restClient
                    .post()
                    .uri(config.getBaseUrl() + "/v1beta/interactions")
                    .header("x-goog-api-key", config.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 400 && mentionsBlock(e.getResponseBodyAsString())) {
                throw DesignGenerationException.of(DesignFailureCode.CONTENT_REJECTED, "Gemini: request blocked");
            }
            throw ProviderHttp.toFailure(NAME, e, GeminiImageProvider::retryableStatus);
        } catch (RuntimeException e) {
            throw ProviderHttp.toFailure(NAME, e, GeminiImageProvider::retryableStatus);
        }
        return extractImage(answer);
    }

    /** Only the answers that say "not now" before any work: 429 and 503. A 500 or a read timeout may be paid. */
    private static boolean retryableStatus(int status) {
        return status == 429 || status == 503;
    }

    GeneratedImage extractImage(JsonNode answer) {
        if (answer == null || answer.isMissingNode()) {
            throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "Gemini: empty answer");
        }
        for (JsonNode step : answer.path("steps")) {
            if (!"model_output".equals(step.path("type").asText())) {
                continue;
            }
            for (JsonNode content : step.path("content")) {
                if ("image".equals(content.path("type").asText()) && content.hasNonNull("data")) {
                    return decode(
                            content.path("data").asText(),
                            content.path("mime_type").asText(""));
                }
            }
        }
        JsonNode output = answer.path("output_image");
        if (output.hasNonNull("data")) {
            return decode(output.path("data").asText(), output.path("mime_type").asText(""));
        }
        if (mentionsBlock(answer.toString())) {
            throw DesignGenerationException.of(DesignFailureCode.CONTENT_REJECTED, "Gemini: the answer is blocked");
        }
        throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "Gemini: no image in the answer");
    }

    private static GeneratedImage decode(String base64, String mimeType) {
        try {
            byte[] bytes = Base64.getMimeDecoder().decode(base64);
            if (bytes.length == 0) {
                throw DesignGenerationException.of(DesignFailureCode.PROVIDER_UNAVAILABLE, "Gemini: empty image");
            }
            return new GeneratedImage(bytes, mimeType.isBlank() ? "image/jpeg" : mimeType);
        } catch (IllegalArgumentException e) {
            throw new DesignGenerationException(
                    DesignFailureCode.PROVIDER_UNAVAILABLE, "Gemini: the image is not valid base64", false, e);
        }
    }

    static boolean mentionsBlock(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return BLOCK_MARKERS.stream().anyMatch(lower::contains);
    }

    /** The supported aspect ratio closest to width:height (compared in the logarithmic scale). */
    static String nearestAspectRatio(int width, int height) {
        if (width <= 0 || height <= 0) {
            return "4:3";
        }
        double target = Math.log((double) width / height);
        int[] best = RATIOS.get(0);
        double bestDistance = Double.MAX_VALUE;
        for (int[] ratio : RATIOS) {
            double distance = Math.abs(Math.log((double) ratio[0] / ratio[1]) - target);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = ratio;
            }
        }
        return best[0] + ":" + best[1];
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
