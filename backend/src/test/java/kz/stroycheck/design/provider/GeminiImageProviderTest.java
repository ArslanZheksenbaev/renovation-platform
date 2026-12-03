package kz.stroycheck.design.provider;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** The Gemini answer format is only partly documented: the parsing is tested for each shape we accept. */
class GeminiImageProviderTest {

    private static final String URL = "https://gemini.test/v1beta/interactions";

    private final byte[] sourceBytes = {1, 2, 3};
    private final SourceImage source = new SourceImage(sourceBytes, "image/jpeg", 1600, 1200);
    private final ObjectMapper mapper = new ObjectMapper();
    private DesignProperties properties;
    private MockRestServiceServer server;
    private GeminiImageProvider provider;

    @BeforeEach
    void setUp() {
        properties = DesignTestSupport.properties();
        build();
    }

    private void build() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new GeminiImageProvider(properties, builder);
    }

    private static String b64(byte... bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private DesignGenerationException failure() {
        return assertThrows(DesignGenerationException.class, () -> provider.generate(source, "PROMPT"));
    }

    @Test
    void request_hasTheDocumentedShape_andTheImageIsReadFromSteps() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-gemini-key"))
                .andExpect(header("Content-Type", "application/json"))
                .andExpect(jsonPath("$.model").value("gemini-3.1-flash-lite-image"))
                .andExpect(jsonPath("$.input[0].type").value("text"))
                .andExpect(jsonPath("$.input[0].text").value("PROMPT"))
                .andExpect(jsonPath("$.input[1].type").value("image"))
                .andExpect(jsonPath("$.input[1].mime_type").value("image/jpeg"))
                .andExpect(jsonPath("$.input[1].data").value(b64(sourceBytes)))
                .andExpect(jsonPath("$.response_format.type").value("image"))
                .andExpect(jsonPath("$.response_format.mime_type").value("image/jpeg"))
                .andExpect(jsonPath("$.response_format.image_size").value("1K"))
                .andExpect(jsonPath("$.response_format.aspect_ratio").value("4:3"))
                .andRespond(withSuccess(
                        "{\"steps\": [{\"type\": \"user_input\"}, {\"type\": \"model_output\", \"content\":"
                                + " [{\"type\": \"text\", \"text\": \"here\"}, {\"type\": \"image\", \"mime_type\":"
                                + " \"image/png\", \"data\": \"" + b64((byte) 5, (byte) 6) + "\"}]}]}",
                        MediaType.APPLICATION_JSON));

        GeneratedImage image = provider.generate(source, "PROMPT");

        assertArrayEquals(new byte[] {5, 6}, image.bytes());
        assertEquals("image/png", image.contentType());
        server.verify();
    }

    @Test
    void imageInOutputImageField_isAlsoAccepted() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(
                        "{\"output_image\": {\"data\": \"" + b64((byte) 4) + "\"}}", MediaType.APPLICATION_JSON));

        GeneratedImage image = provider.generate(source, "PROMPT");

        assertArrayEquals(new byte[] {4}, image.bytes());
        assertEquals("image/jpeg", image.contentType());
    }

    @Test
    void answerWithoutImage_andWithBlockMarkers_isContentRejected() throws Exception {
        JsonNode answer = mapper.readTree(
                "{\"steps\": [{\"type\": \"model_output\", \"content\": [], " + "\"finish_reason\": \"SAFETY\"}]}");

        DesignGenerationException ex =
                assertThrows(DesignGenerationException.class, () -> provider.extractImage(answer));

        assertEquals(DesignFailureCode.CONTENT_REJECTED, ex.getFailureCode());
    }

    @Test
    void answerWithoutImage_andWithoutMarkers_isProviderUnavailable() throws Exception {
        JsonNode answer = mapper.readTree("{\"steps\": [{\"type\": \"model_output\", \"content\": ["
                + "{\"type\": \"text\", \"text\": \"sorry\"}]}]}");

        DesignGenerationException ex =
                assertThrows(DesignGenerationException.class, () -> provider.extractImage(answer));

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode());
        assertFalse(ex.isRetryable());
    }

    @Test
    void emptyAnswer_isProviderUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, failure().getFailureCode());
    }

    @Test
    void invalidBase64_isProviderUnavailable() throws Exception {
        JsonNode answer = mapper.readTree("{\"output_image\": {\"data\": \"@@not base64@@\"}}");

        assertEquals(
                DesignFailureCode.PROVIDER_UNAVAILABLE,
                assertThrows(DesignGenerationException.class, () -> provider.extractImage(answer))
                        .getFailureCode());
    }

    @Test
    void http400WithSafetyText_isContentRejected() {
        server.expect(requestTo(URL))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .body("{\"error\": {\"message\": \"Request blocked by safety filters\"}}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertEquals(DesignFailureCode.CONTENT_REJECTED, failure().getFailureCode());
    }

    @Test
    void only429And503AndConnectErrors_areRetryable() {
        for (HttpStatus status : new HttpStatus[] {HttpStatus.TOO_MANY_REQUESTS, HttpStatus.SERVICE_UNAVAILABLE}) {
            build();
            server.expect(requestTo(URL)).andRespond(withStatus(status));
            assertTrue(failure().isRetryable(), status.toString());
        }
        for (HttpStatus status : new HttpStatus[] {
            HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.BAD_GATEWAY, HttpStatus.GATEWAY_TIMEOUT, HttpStatus.FORBIDDEN
        }) {
            build();
            server.expect(requestTo(URL)).andRespond(withStatus(status));
            assertFalse(failure().isRetryable(), status + " may already be billed");
        }
        build();
        server.expect(requestTo(URL)).andRespond(request -> {
            throw new org.springframework.web.client.ResourceAccessException(
                    "I/O error", new java.net.ConnectException("refused"));
        });
        assertTrue(failure().isRetryable());
        build();
        server.expect(requestTo(URL)).andRespond(request -> {
            throw new org.springframework.web.client.ResourceAccessException(
                    "I/O error", new java.net.SocketTimeoutException("Read timed out"));
        });
        assertFalse(failure().isRetryable(), "the request may have been processed");
    }

    @Test
    void withoutApiKey_nothingIsSent() {
        properties.getGemini().setApiKey(" ");
        build();

        assertFalse(failure().isRetryable());
        server.verify();
    }

    @Test
    void nearestAspectRatio_picksTheClosestSupportedOne() {
        assertEquals("4:3", GeminiImageProvider.nearestAspectRatio(1600, 1200));
        assertEquals("3:4", GeminiImageProvider.nearestAspectRatio(1200, 1600));
        assertEquals("1:1", GeminiImageProvider.nearestAspectRatio(1000, 1000));
        assertEquals("16:9", GeminiImageProvider.nearestAspectRatio(2000, 1000));
        assertEquals("9:16", GeminiImageProvider.nearestAspectRatio(1000, 2000));
        assertEquals("21:9", GeminiImageProvider.nearestAspectRatio(3000, 1000));
        assertEquals("3:2", GeminiImageProvider.nearestAspectRatio(3000, 2000));
        assertEquals("5:4", GeminiImageProvider.nearestAspectRatio(1250, 1000));
        assertEquals("4:3", GeminiImageProvider.nearestAspectRatio(0, 0));
    }

    @Test
    void idAndModel() {
        assertEquals("gemini", provider.id());
        assertEquals("gemini-3.1-flash-lite-image", provider.model());
    }
}
