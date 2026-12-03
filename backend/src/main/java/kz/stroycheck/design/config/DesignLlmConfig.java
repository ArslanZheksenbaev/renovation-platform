package kz.stroycheck.design.config;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import kz.stroycheck.design.provider.AnthropicDesignLlmClient;
import kz.stroycheck.design.provider.DesignLlmClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The LLM client exists only in REAL mode with an Anthropic key: otherwise the wishes text is ignored with a
 * warning (TZ-9, p. 9) and nothing paid can be called by accident.
 */
@Slf4j
@Configuration
public class DesignLlmConfig {

    @Bean
    @ConditionalOnExpression("'${stroycheck.design.provider-mode:stub}'.equalsIgnoreCase('real') "
            + "and !'${stroycheck.design.llm.api-key:}'.isBlank()")
    public DesignLlmClient designLlmClient(DesignProperties properties) {
        DesignProperties.Llm llm = properties.getLlm();
        AnthropicClient client = AnthropicOkHttpClient.builder()
                .apiKey(llm.getApiKey())
                .timeout(llm.getTimeout())
                .maxRetries(llm.getMaxRetries())
                .build();
        log.info("Design prompt interpreter: Anthropic model {}", llm.getModel());
        return new AnthropicDesignLlmClient(client, llm);
    }
}
