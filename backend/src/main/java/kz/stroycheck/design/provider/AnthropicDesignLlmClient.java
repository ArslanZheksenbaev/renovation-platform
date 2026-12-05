package kz.stroycheck.design.provider;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlockParam;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.stream.Collectors;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import lombok.extern.slf4j.Slf4j;

/**
 * Anthropic Messages API. Haiku 5.5 has no server-side refusal fallbacks, so {@code stop_reason} is checked
 * before the content is read. No thinking and no temperature parameters are passed.
 */
@Slf4j
public class AnthropicDesignLlmClient implements DesignLlmClient {

    private final AnthropicClient client;
    private final DesignProperties.Llm config;

    public AnthropicDesignLlmClient(AnthropicClient client, DesignProperties.Llm config) {
        this.client = client;
        this.config = config;
    }

    @Override
    public LlmResponse complete(String stableSystem, String userMessage, JsonNode jsonSchema) {
        MessageCreateParams params = MessageCreateParams.builder()
                .model(config.getModel())
                .maxTokens(config.getMaxTokens())
                .systemOfTextBlockParams(List.of(TextBlockParam.builder()
                        .text(stableSystem)
                        .cacheControl(CacheControlEphemeral.builder().build())
                        .build()))
                .addUserMessage(userMessage)
                .outputConfig(OutputConfig.builder()
                        .effort(OutputConfig.Effort.of(config.getEffort()))
                        .format(JsonOutputFormat.builder()
                                .schema(toSchema(jsonSchema))
                                .build())
                        .build())
                .build();

        Message response;
        try {
            response = client.messages().create(params);
        } catch (AnthropicException e) {
            // no request details: they contain the user's text
            log.warn("Anthropic call failed: {}", e.getClass().getSimpleName());
            throw new DesignGenerationException(DesignFailureCode.LLM_UNAVAILABLE, "Anthropic call failed", false, e);
        } catch (RuntimeException e) {
            log.warn("Anthropic call failed unexpectedly: {}", e.getClass().getSimpleName());
            throw new DesignGenerationException(DesignFailureCode.LLM_UNAVAILABLE, "Anthropic call failed", false, e);
        }

        if (response.stopReason().filter(StopReason.REFUSAL::equals).isPresent()) {
            return new LlmResponse(true, "");
        }
        String text = response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(t -> t.text())
                .collect(Collectors.joining());
        return new LlmResponse(false, text);
    }

    private static JsonOutputFormat.Schema toSchema(JsonNode node) {
        JsonOutputFormat.Schema.Builder builder = JsonOutputFormat.Schema.builder();
        node.fields()
                .forEachRemaining(e -> builder.putAdditionalProperty(e.getKey(), JsonValue.fromJsonNode(e.getValue())));
        return builder.build();
    }
}
