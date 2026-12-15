package baking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

/** Per-input model spans and optional OTLP/HTTP JSON exporter. */
public final class EvalTrace {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final String traceId = UUID.randomUUID().toString().replace("-", "");
    private final ArrayNode spans = MAPPER.createArrayNode();
    private static final ThreadLocal<ToolRecorder> TOOL_RECORDER = new ThreadLocal<>();

    public void record(String prompt, String response) {
        addSpan("Gemini generateContent", 3, new String[][]{
                {"gen_ai.system", "google.gemini"}, {"gen_ai.prompt", prompt},
                {"gen_ai.completion", response}, {"gen_ai.input.messages", prompt},
                {"gen_ai.output.messages", response}
        });
    }

    public void recordTool(String name, String arguments, String result) {
        addSpan(name, 1, new String[][]{{"tool.name", name}, {"tool.arguments", arguments},
                {"tool.result", result}, {"gen_ai.tool.name", name},
                {"gen_ai.tool.call.arguments", arguments}, {"gen_ai.tool.call.result", result}});
    }

    public static void setToolRecorder(ToolRecorder recorder) {
        if (recorder == null) TOOL_RECORDER.remove(); else TOOL_RECORDER.set(recorder);
    }

    public static void recordToolCall(String name, String arguments, String result) {
        ToolRecorder recorder = TOOL_RECORDER.get();
        if (recorder != null) recorder.record(name, arguments, result);
    }

    @FunctionalInterface public interface ToolRecorder { void record(String name, String arguments, String result); }

    private void addSpan(String name, int kind, String[][] attributes) {
        ObjectNode span = spans.addObject();
        span.put("traceId", traceId);
        span.put("spanId", UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        span.put("name", name);
        span.put("kind", kind);
        long now = System.currentTimeMillis() * 1_000_000L;
        span.put("startTimeUnixNano", Long.toString(now));
        span.put("endTimeUnixNano", Long.toString(now));
        ArrayNode attrs = span.putArray("attributes");
        for (String[] attribute : attributes) {
            ObjectNode item = attrs.addObject();
            item.put("key", attribute[0]);
            item.putObject("value").put("stringValue", attribute[1]);
        }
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
            HttpResponse<Void> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode() / 100 == 2;
        } catch (Exception e) { return false; }
    }
}
