package baking;

import com.sun.net.httpserver.HttpServer;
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
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/traces", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            EvalTrace trace = new EvalTrace();
            trace.record("prompt", "response");
            assertTrue(trace.export("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/traces"));
        } finally { server.stop(0); }
    }
}
