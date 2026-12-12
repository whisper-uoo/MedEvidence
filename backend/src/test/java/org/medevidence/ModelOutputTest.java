package org.medevidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelOutputTest {
    @Test
    void expiredTaskBudgetStopsBeforeAnyRequest() {
        var model = new ModelClient(new ObjectMapper(), "http://127.0.0.1:1/v1", "test-fixture", "fixture", Duration.ofSeconds(25));
        assertEquals("AI_TIMEOUT", assertThrows(SearchProblem.class,
            () -> model.ask("Test", Map.of(), Duration.ZERO)).code);
    }

    @Test
    void rejectsMalformedAndAmbiguousJsonAcrossTheHttpBoundary() throws Exception {
        var mapper = new ObjectMapper();
        var upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var response = new java.util.concurrent.atomic.AtomicReference<>("");
        var requestBody = new java.util.concurrent.atomic.AtomicReference<>("");
        upstream.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        upstream.start();
        try {
            var client = new ModelClient(mapper,
                "http://127.0.0.1:" + upstream.getAddress().getPort() + "/v1", "mock-test-key",
                "mock", Duration.ofSeconds(2));
            for (String content : List.of("{", "{\"ready\":true,\"ready\":false}", "{\"ready\":true} {}")) {
                response.set(mapper.writeValueAsString(Map.of("choices",
                    List.of(Map.of("message", Map.of("content", content))))));
                assertEquals("AI_INVALID_RESPONSE", assertThrows(SearchProblem.class,
                    () -> client.ask("Test", Map.of())).code);
            }
            response.set("null");
            assertEquals("AI_INVALID_RESPONSE", assertThrows(SearchProblem.class,
                () -> client.ask("Test", Map.of())).code);
            response.set("{\"choices\":[{\"message\":{\"content\":\"{\\\"ready\\\":true}\"}}]}");
            assertDoesNotThrow(client::verifyConnection);
            assertFalse(mapper.readTree(requestBody.get()).has("enable_thinking"));
            org.springframework.test.util.ReflectionTestUtils.setField(client, "enableThinking", "false");
            assertDoesNotThrow(client::verifyConnection);
            assertFalse(mapper.readTree(requestBody.get()).path("enable_thinking").booleanValue());
        } finally {
            upstream.stop(0);
        }
    }
    @Test
    void explainsServiceActivationFailureAndRedactsRequestIdentifiers() throws Exception {
        var upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var identifier = new java.util.concurrent.atomic.AtomicReference<>("test-request-123");
        upstream.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                var mapper = new ObjectMapper();
                byte[] body = mapper.writeValueAsBytes(Map.of("error",
                    Map.of("code", "AccessDenied.Unpurchased", "message", "Private upstream content"),
                    "request_id", identifier.get()));
                exchange.sendResponseHeaders(403, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        upstream.start();
        try {
            var client = new ModelClient(new ObjectMapper(),
                "http://127.0.0.1:" + upstream.getAddress().getPort() + "/v1",
                "sk-private-fixture", "mock", Duration.ofSeconds(2));
            var failure = assertThrows(SearchProblem.class, client::verifyConnection);
            assertEquals("AI_SERVICE_NOT_ACTIVATED", failure.code);
            assertTrue(failure.getMessage().contains("test-request-123"));
            assertFalse(failure.getMessage().contains("Private upstream content"));
            identifier.set("sk-private-fixture");
            var redacted = assertThrows(SearchProblem.class, client::verifyConnection);
            assertFalse(redacted.getMessage().contains("sk-private-fixture"));
            assertTrue(redacted.getMessage().contains("request_id=redacted"));
        } finally {
            upstream.stop(0);
        }
    }
}
