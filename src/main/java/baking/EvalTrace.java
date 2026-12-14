package baking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;

/** Per-input model spans and optional OTLP/HTTP JSON exporter. */
public final class EvalTrace {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final String traceId = UUID.randomUUID().toString().replace("-", "");
    private final ArrayNode spans = MAPPER.createArrayNode();

    public void record(String prompt, String response) {
        ObjectNode span = spans.addObject();
        span.put("traceId", traceId);
        span.put("spanId", UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        span.put("name", "Gemini generateContent");
        span.put("kind", "CLIENT");
        span.put("startTime", Instant.now().toString());
        span.put("endTime", Instant.now().toString());
        ObjectNode attrs = span.putObject("attributes");
        attrs.put("gen_ai.system", "google.gemini");
        attrs.put("gen_ai.prompt", prompt);
        attrs.put("gen_ai.completion", response);
    }

    public boolean export(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) return false;
        try {
            ObjectNode body = MAPPER.createObjectNode();
            ArrayNode resources = body.putArray("resourceSpans");
            ObjectNode resource = resources.addObject();
            var scope = resource.putArray("scopeSpans").addObject();
            scope.putObject("scope").put("name", "baking-agent");
            var exportedSpans = scope.putArray("spans");
            for (var span : spans) exportedSpans.add(span);
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body))).build();
            return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode() / 100 == 2;
        } catch (Exception e) { return false; }
    }
}
