package kz.stroycheck.design.provider;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.anthropic.client.AnthropicClient;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.anthropic.services.blocking.MessageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The SDK client is a mock: nothing here reaches the Anthropic API. */
class AnthropicDesignLlmClientTest {

    private AnthropicClient sdk;
    private MessageService messages;
    private AnthropicDesignLlmClient client;

    @BeforeEach
    void setUp() {
        sdk = mock(AnthropicClient.class);
        messages = mock(MessageService.class);
        when(sdk.messages()).thenReturn(messages);
        client = new AnthropicDesignLlmClient(sdk, new DesignProperties.Llm());
    }

    private static Message answer(Optional<StopReason> stopReason, String text) {
        Message message = mock(Message.class);
        when(message.stopReason()).thenReturn(stopReason);
        TextBlock textBlock = mock(TextBlock.class);
        when(textBlock.text()).thenReturn(text);
        ContentBlock block = mock(ContentBlock.class);
        when(block.text()).thenReturn(Optional.of(textBlock));
        when(message.content()).thenReturn(List.of(block));
        return message;
    }

    private com.fasterxml.jackson.databind.JsonNode schema() throws Exception {
        return new ObjectMapper().readTree("{\"type\": \"object\", \"additionalProperties\": false}");
    }

    @Test
    void request_usesTheConfiguredModel_lowEffort_cachedSystem_andNoThinking() throws Exception {
        Message reply = answer(Optional.of(StopReason.END_TURN), "{\"rejected\": false}");
        when(messages.create(any(MessageCreateParams.class))).thenReturn(reply);

        DesignLlmClient.LlmResponse response = client.complete("SYSTEM + CATALOG", "USER", schema());

        assertFalse(response.refusal());
        assertEquals("{\"rejected\": false}", response.text());
        ArgumentCaptor<MessageCreateParams> params = ArgumentCaptor.forClass(MessageCreateParams.class);
        verify(messages).create(params.capture());
        MessageCreateParams p = params.getValue();
        assertEquals("claude-haiku-5-5", p.model().asString());
        assertEquals(4000L, p.maxTokens());
        assertTrue(p.thinking().isEmpty(), "thinking must not be sent");
        assertEquals(
                "low", p.outputConfig().orElseThrow().effort().orElseThrow().asString());
        assertTrue(p.outputConfig().orElseThrow().format().isPresent());
        var systemBlocks = p.system().orElseThrow().asTextBlockParams();
        assertEquals(1, systemBlocks.size());
        assertEquals("SYSTEM + CATALOG", systemBlocks.get(0).text());
        assertTrue(systemBlocks.get(0).cacheControl().isPresent(), "the stable prefix is cached");
    }

    @Test
    void refusal_isReportedBeforeTheContentIsRead() throws Exception {
        Message refusal = answer(Optional.of(StopReason.REFUSAL), "partial text");
        when(messages.create(any(MessageCreateParams.class))).thenReturn(refusal);

        DesignLlmClient.LlmResponse response = client.complete("S", "U", schema());

        assertTrue(response.refusal());
        assertEquals("", response.text());
        verify(refusal, never()).content();
    }

    @Test
    void sdkError_isLlmUnavailable() throws Exception {
        when(messages.create(any(MessageCreateParams.class))).thenThrow(mock(RateLimitException.class));

        DesignGenerationException ex =
                assertThrows(DesignGenerationException.class, () -> client.complete("S", "U", schema()));

        assertEquals(DesignFailureCode.LLM_UNAVAILABLE, ex.getFailureCode());
    }

    @Test
    void unexpectedRuntimeError_isLlmUnavailable() throws Exception {
        when(messages.create(any(MessageCreateParams.class))).thenThrow(new IllegalStateException("io"));

        assertEquals(
                DesignFailureCode.LLM_UNAVAILABLE,
                assertThrows(DesignGenerationException.class, () -> client.complete("S", "U", schema()))
                        .getFailureCode());
    }
}
