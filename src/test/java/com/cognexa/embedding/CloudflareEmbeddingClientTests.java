package com.cognexa.embedding;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;

import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

class CloudflareEmbeddingClientTests {
    private HttpServer server;
    private CloudflareEmbeddingClient client;
    private final AtomicReference<String> request = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private int status = 200;
    private String response;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/embeddings", exchange -> {
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new CloudflareEmbeddingClient(HttpClient.newHttpClient(),
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/embeddings"),
                "test-only-token", Duration.ofSeconds(2), JsonMapper.builder().build());
    }

    @AfterEach void stop() { server.stop(0); }

    @Test
    void sendsOpenAiCompatibleRequestAndOrdersResultsByIndex() {
        response = "{\"data\":[{\"index\":1,\"embedding\":" + vector(2) + "},{\"index\":0,\"embedding\":" + vector(1) + "}]}";
        var result = client.embed("@cf/qwen/qwen3-embedding-0.6b", List.of("Привет", "Мир"));
        assertThat(authorization.get()).isEqualTo("Bearer test-only-token");
        var body = JsonMapper.builder().build().readTree(request.get());
        assertThat(body.path("model").stringValue()).isEqualTo("@cf/qwen/qwen3-embedding-0.6b");
        assertThat(body.path("input").get(0).stringValue()).isEqualTo("Привет");
        assertThat(result.get(0)).hasSize(1024).startsWith(1f);
        assertThat(result.get(1)).startsWith(2f);
    }

    @Test
    void rejectsBadVectorsAndNeverReturnsProviderErrorBodies() {
        response = "{\"data\":[{\"index\":0,\"embedding\":[1,2]}]}";
        assertThatThrownBy(() -> client.embed("model", List.of("text")))
                .isInstanceOfSatisfying(EmbeddingFailure.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("INVALID_VECTOR_DIMENSIONS");
                    assertThat(e.retryable()).isFalse();
                });
        response = "sensitive provider response";
        for (int code : List.of(401, 429, 503)) {
            status = code;
            assertThatThrownBy(() -> client.embed("model", List.of("text")))
                    .isInstanceOfSatisfying(EmbeddingFailure.class, e -> {
                        assertThat(e.getMessage()).isEqualTo("CLOUDFLARE_HTTP_" + code);
                        assertThat(e.retryable()).isEqualTo(code != 401);
                    });
        }
    }

    @Test
    void rejectsDuplicateIndicesZeroVectorsAndMalformedJson() {
        for (String invalid : List.of("not json", "{\"data\":[]}",
                "{\"data\":[{\"index\":1,\"embedding\":" + vector(1) + "}]}",
                "{\"data\":[{\"index\":0,\"embedding\":" + vector(0) + "}]}")) {
            response = invalid;
            assertThatThrownBy(() -> client.embed("model", List.of("text"))).isInstanceOf(EmbeddingFailure.class);
        }
        response = "{\"data\":[{\"index\":0,\"embedding\":" + vector(1)
                + "},{\"index\":0,\"embedding\":" + vector(1) + "}]}";
        assertThatThrownBy(() -> client.embed("model", List.of("a", "b")))
                .hasMessage("INVALID_RESPONSE_INDEX");
    }

    @Test
    void splittingPreservesUnicodeAndEntireMessage() {
        String content = "🦊Привет ".repeat(1000);
        var parts = new com.cognexa.chunking.ChunkingService().chunkText(content);
        assertThat(String.join("", parts)).isEqualTo(content);
        assertThat(parts).allSatisfy(part -> {
            assertThat(part.codePointCount(0, part.length())).isLessThanOrEqualTo(2000);
            assertThat(part.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(8000);
            assertThat(Character.isHighSurrogate(part.charAt(part.length() - 1))).isFalse();
        });
    }

    static String vector(int first) {
        return "[" + first + "," + "0,".repeat(1022) + "0]";
    }
}
