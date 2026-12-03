package kz.stroycheck.design.provider;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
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

/** The BFL contract is checked against a mock server: nothing here goes to the network. */
class BflKontextProviderTest {

    private static final String SUBMIT = "https://bfl.test/v1/flux-kontext-pro";
    private static final String POLL = "https://api.eu.bfl.ai/v1/get_result?id=abc";
    private static final String SAMPLE = "https://delivery.bfl.ai/sample.jpg";

    private final byte[] sourceBytes = {1, 2, 3, 4};
    private final SourceImage source = new SourceImage(sourceBytes, "image/jpeg", 800, 600);
    private DesignProperties properties;
    private MockRestServiceServer server;
    private BflKontextProvider provider;

    @BeforeEach
    void setUp() {
        properties = DesignTestSupport.properties();
        build();
    }

    private void build() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new BflKontextProvider(properties, builder);
    }

    private static final String SUBMIT_ANSWER = "{\"id\": \"abc\", \"polling_url\": \"" + POLL + "\"}";

    private void expectSubmit() {
        server.expect(requestTo(SUBMIT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-key", "test-bfl-key"))
                .andExpect(header("accept", "application/json"))
                .andExpect(header("Content-Type", "application/json"))
                .andExpect(jsonPath("$.prompt").value("PROMPT"))
                .andExpect(jsonPath("$.input_image").value(Base64.getEncoder().encodeToString(sourceBytes)))
                .andExpect(jsonPath("$.output_format").value("jpeg"))
                .andExpect(jsonPath("$.safety_tolerance").value(2))
                .andExpect(jsonPath("$.prompt_upsampling").value(false))
                .andExpect(jsonPath("$.aspect_ratio").doesNotExist())
                .andRespond(withSuccess(SUBMIT_ANSWER, MediaType.APPLICATION_JSON));
    }

    private void expectPoll(String body) {
        server.expect(requestTo(POLL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("x-key", "test-bfl-key"))
                .andExpect(header("accept", "application/json"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private DesignGenerationException failure() {
        return assertThrows(DesignGenerationException.class, () -> provider.generate(source, "PROMPT"));
    }

    @Test
    void submitPollDownload_returnsTheImage() {
        expectSubmit();
        expectPoll("{\"status\": \"Pending\"}");
        expectPoll("{\"status\": \"Generating\"}");
        expectPoll("{\"status\": \"Ready\", \"result\": {\"sample\": \"" + SAMPLE + "\"}}");
        server.expect(requestTo(SAMPLE))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertNull(request.getHeaders().getFirst("x-key"), "the signed URL needs no key"))
                .andRespond(withSuccess(new byte[] {9, 8, 7}, MediaType.IMAGE_JPEG));

        GeneratedImage image = provider.generate(source, "PROMPT");

        assertArrayEquals(new byte[] {9, 8, 7}, image.bytes());
        assertEquals("image/jpeg", image.contentType());
        server.verify();
    }

    @Test
    void moderated_isContentRejected_forBothSpellings() {
        for (String status : new String[] {"Request Moderated", "Content Moderated"}) {
            build();
            expectSubmit();
            expectPoll("{\"status\": \"" + status + "\"}");

            DesignGenerationException ex = failure();

            assertEquals(DesignFailureCode.CONTENT_REJECTED, ex.getFailureCode(), status);
            assertFalse(ex.isRetryable());
        }
    }

    @Test
    void errorStatuses_areProviderUnavailable_notRetryable() {
        for (String status : new String[] {"Error", "Failed", "Task not found", "Something new"}) {
            build();
            expectSubmit();
            expectPoll("{\"status\": \"" + status + "\"}");

            DesignGenerationException ex = failure();

            assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode(), status);
            assertFalse(ex.isRetryable(), status);
        }
    }

    @Test
    void readyWithoutSample_isProviderUnavailable() {
        expectSubmit();
        expectPoll("{\"status\": \"Ready\", \"result\": {}}");

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, failure().getFailureCode());
    }

    @Test
    void submitHttp429_and5xx_areRetryable() {
        for (HttpStatus status : new HttpStatus[] {HttpStatus.TOO_MANY_REQUESTS, HttpStatus.BAD_GATEWAY}) {
            build();
            server.expect(requestTo(SUBMIT)).andRespond(withStatus(status));

            DesignGenerationException ex = failure();

            assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode());
            assertTrue(ex.isRetryable(), status.toString());
        }
    }

    @Test
    void submitHttp402_noCredits_isNotRetryable() {
        server.expect(requestTo(SUBMIT)).andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED));

        DesignGenerationException ex = failure();

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode());
        assertFalse(ex.isRetryable());
    }

    @Test
    void submitHttp422_isNotRetryable() {
        server.expect(requestTo(SUBMIT)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));

        assertFalse(failure().isRetryable());
    }

    @Test
    void transientPollError_isRetriedOnTheSamePollingUrl_withoutANewSubmit() {
        expectSubmit();
        server.expect(requestTo(POLL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        expectPoll("{\"status\": \"Ready\", \"result\": {\"sample\": \"" + SAMPLE + "\"}}");
        server.expect(requestTo(SAMPLE)).andRespond(withSuccess(new byte[] {1}, MediaType.IMAGE_JPEG));

        assertArrayEquals(new byte[] {1}, provider.generate(source, "PROMPT").bytes());
        server.verify(); // exactly one submit was expected and made
    }

    @Test
    void download502_isRepeatedOnTheSameSample_neverSubmittedAgain() {
        expectSubmit();
        expectPoll("{\"status\": \"Ready\", \"result\": {\"sample\": \"" + SAMPLE + "\"}}");
        server.expect(requestTo(SAMPLE)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(SAMPLE)).andRespond(withSuccess(new byte[] {5}, MediaType.IMAGE_JPEG));

        assertArrayEquals(new byte[] {5}, provider.generate(source, "PROMPT").bytes());
        server.verify();
    }

    @Test
    void download_failingUntilTheDeadline_isNotRetryableForTheWorker() {
        properties.getBfl().setTimeout(Duration.ofMillis(200));
        properties.getBfl().setPollInterval(Duration.ofMillis(20));
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        provider = new BflKontextProvider(properties, builder);
        server.expect(requestTo(SUBMIT)).andRespond(withSuccess(SUBMIT_ANSWER, MediaType.APPLICATION_JSON));
        server.expect(requestTo(POLL))
                .andRespond(withSuccess(
                        "{\"status\": \"Ready\", \"result\": {\"sample\": \"" + SAMPLE + "\"}}",
                        MediaType.APPLICATION_JSON));
        server.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo(SAMPLE))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        DesignGenerationException ex = failure();

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode());
        assertFalse(ex.isRetryable(), "the task was accepted: a new submit would be paid twice");
    }

    @Test
    void pollingTimeout_isNotRetryable_andSubmitsOnce() {
        properties.getBfl().setTimeout(Duration.ofMillis(100));
        properties.getBfl().setPollInterval(Duration.ofMillis(10));
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        provider = new BflKontextProvider(properties, builder);
        server.expect(requestTo(SUBMIT)).andRespond(withSuccess(SUBMIT_ANSWER, MediaType.APPLICATION_JSON));
        server.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo(POLL))
                .andRespond(withSuccess("{\"status\": \"Pending\"}", MediaType.APPLICATION_JSON));

        DesignGenerationException ex = failure();

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode());
        assertFalse(ex.isRetryable());
    }

    @Test
    void connectErrorOnSubmit_isRetryable_butAReadTimeoutIsNot() {
        server.expect(requestTo(SUBMIT)).andRespond(request -> {
            throw new org.springframework.web.client.ResourceAccessException(
                    "I/O error", new java.net.ConnectException("refused"));
        });
        assertTrue(failure().isRetryable());

        build();
        server.expect(requestTo(SUBMIT)).andRespond(request -> {
            throw new org.springframework.web.client.ResourceAccessException(
                    "I/O error", new java.net.SocketTimeoutException("Read timed out"));
        });
        assertFalse(failure().isRetryable(), "the task may have been accepted");
    }

    @Test
    void missingPollingUrl_isProviderUnavailable() {
        server.expect(requestTo(SUBMIT)).andRespond(withSuccess("{\"id\": \"abc\"}", MediaType.APPLICATION_JSON));

        assertFalse(failure().isRetryable());
    }

    @Test
    void pollingUrl_withForeignSchemeOrHost_isRejected_andTheKeyIsNeverSentThere() {
        for (String url : new String[] {
            "file:///etc/passwd",
            "http://api.bfl.ai/v1/get_result",
            "https://evil.example.com/v1/get_result",
            "https://api.bfl.ai.evil.com/x",
            "https://evilbfl.ai/x",
            "https://api.bfl.ai@evil.com/x"
        }) {
            build();
            server.expect(requestTo(SUBMIT))
                    .andRespond(withSuccess(
                            "{\"id\": \"abc\", \"polling_url\": \"" + url + "\"}", MediaType.APPLICATION_JSON));

            DesignGenerationException ex = failure();

            assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode(), url);
            assertFalse(ex.isRetryable(), url);
            server.verify(); // no second request (the polling) was made
        }
    }

    @Test
    void pollingUrl_onTheHostOfTheBaseUrl_isAllowed() {
        server.expect(requestTo(SUBMIT))
                .andRespond(withSuccess(
                        "{\"id\": \"abc\", \"polling_url\": \"https://bfl.test/v1/get_result?id=1\"}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://bfl.test/v1/get_result?id=1"))
                .andRespond(withSuccess(
                        "{\"status\": \"Ready\", \"result\": {\"sample\": \"" + SAMPLE + "\"}}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(SAMPLE)).andRespond(withSuccess(new byte[] {3}, MediaType.IMAGE_JPEG));

        assertArrayEquals(new byte[] {3}, provider.generate(source, "PROMPT").bytes());
    }

    @Test
    void sample_withForeignSchemeOrHost_isRejected_withoutDownloading() {
        for (String sample : new String[] {
            "http://delivery.bfl.ai/s.jpg", "https://evil.example.com/s.jpg", "https://delivery.bfl.ai.evil.com/s.jpg"
        }) {
            build();
            expectSubmit();
            expectPoll("{\"status\": \"Ready\", \"result\": {\"sample\": \"" + sample + "\"}}");

            DesignGenerationException ex = failure();

            assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode(), sample);
            server.verify();
        }
    }

    @Test
    void withoutApiKey_nothingIsSent() {
        properties.getBfl().setApiKey("");
        build();

        DesignGenerationException ex = failure();

        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE, ex.getFailureCode());
        assertFalse(ex.isRetryable());
        server.verify(); // no request was expected: none was made
    }

    @Test
    void idAndModel() {
        assertEquals("bfl-kontext-pro", provider.id());
        assertEquals("flux-kontext-pro", provider.model());
    }
}
