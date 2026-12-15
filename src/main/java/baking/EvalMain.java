package baking;

import baking.controller.AgentController;
import baking.llm.LLMClient;
import baking.view.BakingCLI;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;

/** JSON-lines evaluation entry point. */
public final class EvalMain {
    private EvalMain() { }
    public static void run(AgentController controller) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream captured = new PrintStream(buffer);
        BakingCLI cli = new BakingCLI(controller, InputStream.nullInputStream(), captured, System.err);
        String line;
        while ((line = input.readLine()) != null) {
            ObjectNode result = mapper.createObjectNode();
            EvalTrace trace = new EvalTrace();
            String id = null, output;
            String endpoint = null;
            try {
                JsonNode request = mapper.readTree(line);
                JsonNode idNode = request.get("id");
                if (idNode != null) { result.set("id", idNode); id = idNode.asText(); }
                JsonNode otlp = request.get("otlp");
                if (otlp != null && otlp.isObject()) {
                    JsonNode endpointNode = otlp.get("endpoint");
                    if (endpointNode != null && endpointNode.isTextual()) endpoint = endpointNode.asText();
                } else if (otlp != null && otlp.isTextual()) endpoint = otlp.asText();
                JsonNode userInput = request.get("input");
                if (userInput == null || !userInput.isTextual()) throw new IllegalArgumentException("input must be a string");
                LLMClient.setSpanRecorder(trace::record);
                EvalTrace.setToolRecorder(trace::recordTool);
                // Use persistent CLI state for the complete session.
                buffer.reset();
                cli.submitCommand(userInput.asText());
                output = buffer.toString(java.nio.charset.StandardCharsets.UTF_8);
                if (output.isBlank()) output = cli.fallbackResult();
            } catch (RuntimeException | IOException e) {
                output = "I couldn't process that input. Please try again.";
                System.err.println("Eval input failed: " + e.getMessage());
            } finally {
                LLMClient.setSpanRecorder(null);
                EvalTrace.setToolRecorder(null);
            }
            result.put("output", output.trim());
            result.put("telemetry_export_ok", trace.export(endpoint));
            System.out.println(mapper.writeValueAsString(result));
            System.out.flush();
        }
    }
}
