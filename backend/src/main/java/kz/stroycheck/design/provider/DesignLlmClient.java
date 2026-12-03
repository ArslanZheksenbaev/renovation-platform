package kz.stroycheck.design.provider;

import com.fasterxml.jackson.databind.JsonNode;

/** One structured-output call of the LLM; wraps the SDK so that tests never touch the network. */
public interface DesignLlmClient {

    /**
     * @param stableSystem  instructions and catalog: the cacheable prefix
     * @param userMessage   the variable part (style, room, current materials, the user's text)
     * @param jsonSchema    JSON schema of the answer
     * @throws DesignGenerationException LLM_UNAVAILABLE on SDK, network or API errors
     */
    LlmResponse complete(String stableSystem, String userMessage, JsonNode jsonSchema);

    /** {@code refusal}: the model refused (stop_reason = refusal), {@code text} is then empty. */
    record LlmResponse(boolean refusal, String text) {}
}
