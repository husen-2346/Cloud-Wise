package cloudwise_backend.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GeminiServiceTest {

    @Test
    @DisplayName("1. Grounded analytics context sends strict anti-fabrication rules and preserves backend findings")
    void testGroundedAnalyticsExplanationRequestAndResponse() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://openrouter.ai/api/v1");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String deterministicContext = """
                {
                  "account": "111122223333",
                  "anomalies": {
                    "overallStatus": "EVALUATED",
                    "totalAnomalies": 1,
                    "service": "AmazonEC2",
                    "date": "2026-11-20",
                    "actualCost": 150.00,
                    "historicalMedian": 10.50,
                    "currency": "USD"
                  },
                  "forecast": {
                    "overallStatus": "INSUFFICIENT_DATA",
                    "message": "Insufficient historical observations"
                  },
                  "recommendations": [
                    {
                      "category": "UNATTACHED_STORAGE",
                      "resourceId": "vol-0abc123",
                      "confidence": "VERIFIED",
                      "estimatedSavings": "Savings not estimated"
                    },
                    {
                      "category": "UNDERUTILIZED_COMPUTE",
                      "resourceId": "i-0def456",
                      "confidence": "INVESTIGATION_REQUIRED",
                      "evidence": "Average CPUUtilization: 2.10% across 14 datapoints",
                      "estimatedSavings": "Savings not estimated"
                    }
                  ]
                }
                """;

        String groundedResponseBody = """
                {
                  "choices": [
                    {
                      "finish_reason": "stop",
                      "message": {
                        "content": "# AWS Resource Analysis\\n\\n## 1. Executive Summary\\nObserved 1 cost anomaly on AmazonEC2 (150.00 USD vs 10.50 USD baseline median), 1 unattached EBS volume (vol-0abc123), and 1 underutilized EC2 instance (i-0def456) requiring investigation. Verified monthly savings have not been calculated because sufficient billing and utilization data is unavailable."
                      }
                    }
                  ]
                }
                """;

        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer sk-or-v1-test-secret-key"))
                .andExpect(content().string(containsString("Never invent resource IDs, metrics, prices, currency amounts, or savings")))
                .andExpect(content().string(containsString("Treat statistical cost anomalies as investigation signals, not proof of waste")))
                .andExpect(content().string(containsString("INSUFFICIENT_DATA")))
                .andExpect(content().string(containsString("never present CPU-only evidence as proof that an instance should be terminated")))
                .andExpect(content().string(containsString("never claim it is safe to delete")))
                .andExpect(content().string(containsString("vol-0abc123")))
                .andExpect(content().string(containsString("i-0def456")))
                .andRespond(withSuccess(groundedResponseBody, MediaType.APPLICATION_JSON));

        GeminiService service = new GeminiService("sk-or-v1-test-secret-key", builder.build());
        String explanation = service.explain(deterministicContext);

        server.verify();
        assertTrue(explanation.contains("150.00 USD"));
        assertTrue(explanation.contains("vol-0abc123"));
        assertTrue(explanation.contains("i-0def456"));
        assertFalse(explanation.contains("sk-or-v1-test-secret-key"));
    }

    @Test
    @DisplayName("2. Missing API key and blank context are rejected cleanly")
    void testMissingApiKeyAndBlankContext() {
        RestClient dummyClient = RestClient.builder().baseUrl("https://openrouter.ai/api/v1").build();

        assertThrows(IllegalStateException.class, () -> new GeminiService("   ", dummyClient));
        assertThrows(IllegalStateException.class, () -> new GeminiService(null, dummyClient));

        GeminiService service = new GeminiService("sk-or-v1-test-key", dummyClient);
        assertThrows(IllegalArgumentException.class, () -> service.explain("   "));

        GeminiController controller = new GeminiController(service);
        ResponseEntity<Map<String, String>> badResp = controller.explain(Map.of("context", "  "));
        assertEquals(HttpStatus.BAD_REQUEST, badResp.getStatusCode());
        assertEquals("Analysis context is required.", badResp.getBody().get("error"));
    }

    @Test
    @DisplayName("3. Rate limits (429) retry once and throw controlled 503-mapped exception if still failing")
    void testProviderHttpErrorHandling() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://openrouter.ai/api/v1");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":\"rate limit exceeded\"}")
                        .contentType(MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":\"rate limit exceeded\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        GeminiService service = new GeminiService("sk-or-v1-secret-value", builder.build());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.explain("EC2 i-123"));

        assertEquals("The AI explanation service is temporarily unavailable.", ex.getMessage());
        assertFalse(ex.getMessage().contains("sk-or-v1-secret-value"));
        server.verify();

        // Controller maps IllegalStateException to 503 JSON {"error": "..."}
        GeminiController controller = new GeminiController(new GeminiService("sk-or-v1-secret-value", builder.build()) {
            @Override
            public String explain(String context) {
                throw new IllegalStateException("The AI explanation service is temporarily unavailable.");
            }
        });
        ResponseEntity<Map<String, String>> errResp = controller.explain(Map.of("context", "EC2 i-123"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, errResp.getStatusCode());
        assertEquals("The AI explanation service is temporarily unavailable.", errResp.getBody().get("error"));
    }

    @Test
    @DisplayName("4. Transient 429 on first attempt recovers on automatic retry")
    void testRetryRecoversFromTransientRateLimit() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://openrouter.ai/api/v1");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":\"rate limit\"}")
                        .contentType(MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"Grounded explanation recovered on retry.\"}}]}",
                        MediaType.APPLICATION_JSON));

        GeminiService service = new GeminiService("sk-or-v1-secret-value", builder.build());
        String result = service.explain("EC2 i-123");

        assertEquals("Grounded explanation recovered on retry.", result);
        server.verify();
    }

    @Test
    @DisplayName("5. Transport timeouts throw controlled exception without crashing")
    void testTimeoutHandling() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("https://openrouter.ai/api/v1")
                .requestFactory((uri, httpMethod) -> {
                    throw new ResourceAccessException("Read timed out", new SocketTimeoutException("timeout"));
                });

        GeminiService service = new GeminiService("sk-or-v1-secret-value", builder.build());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.explain("EC2 i-123"));

        assertEquals("The AI explanation service is temporarily unavailable.", ex.getMessage());
    }

    @Test
    @DisplayName("6. Empty choices after retry produces controlled exception")
    void testEmptyChoicesAndErrorJson() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://openrouter.ai/api/v1");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[]}", MediaType.APPLICATION_JSON));

        GeminiService service = new GeminiService("sk-or-v1-secret-value", builder.build());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.explain("EC2 i-123"));

        assertEquals("OpenRouter returned no generated choices.", ex.getMessage());
        server.verify();
    }
}
