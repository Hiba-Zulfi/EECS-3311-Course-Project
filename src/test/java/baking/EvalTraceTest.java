package baking;

import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class EvalTraceTest {
    @Test
    void missingOrBlankEndpointDoesNotReportSuccessfulExport() {
        EvalTrace trace = new EvalTrace();
        assertFalse(trace.export(null));
        assertFalse(trace.export(" "));
    }

    @Test
    void successfulHttpDeliveryReportsSuccessfulExport() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> payload = new java.util.concurrent.atomic.AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/traces", exchange -> {
            payload.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            EvalTrace trace = new EvalTrace();
            trace.record("prompt", "response");
            trace.recordTool("/scale", "6", "Scaled to 6 servings");
            assertTrue(trace.export("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/traces"));
            JsonNode spans = new ObjectMapper().readTree(payload.get()).path("resourceSpans").path(0)
                    .path("scopeSpans").path(0).path("spans");
            assertEquals(2, spans.size());
            assertTrue(spans.get(0).has("startTimeUnixNano"));
            assertAttribute(spans.get(0), "gen_ai.prompt", "prompt");
            assertAttribute(spans.get(0), "gen_ai.completion", "response");
            assertAttribute(spans.get(1), "tool.arguments", "6");
            assertAttribute(spans.get(1), "tool.result", "Scaled to 6 servings");
        } finally { server.stop(0); }
    }

    private static void assertAttribute(JsonNode span, String key, String value) {
        for (JsonNode attribute : span.path("attributes")) {
            if (key.equals(attribute.path("key").asText())) {
                assertEquals(value, attribute.path("value").path("stringValue").asText());
                return;
            }
        }
        fail("Missing span attribute: " + key);
    }
}
