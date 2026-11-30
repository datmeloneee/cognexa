package com.cognexa.embedding;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
@ConditionalOnProperty(name = "app.embedding.enabled", havingValue = "true")
public class CloudflareEmbeddingClient {
    public static final int DIMENSIONS = 1024;
    private final HttpClient http;
    private final URI endpoint;
    private final String token;
    private final Duration timeout;
    private final ObjectMapper json;

    @Autowired
    public CloudflareEmbeddingClient(EmbeddingProperties properties, ObjectMapper json) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build(),
                URI.create("https://api.cloudflare.com/client/v4/accounts/" + properties.accountId() + "/ai/v1/embeddings"),
                properties.apiToken(), properties.timeout(), json);
    }

    // Explicit transport constructor for local mock-server tests.
    public CloudflareEmbeddingClient(HttpClient http, URI endpoint, String token, Duration timeout, ObjectMapper json) {
        this.http = http;
        this.endpoint = endpoint;
        this.token = token;
        this.timeout = timeout;
        this.json = json;
    }

    public List<float[]> embed(String model, List<String> input) {
        if (input == null || input.isEmpty() || input.size() > 20 || input.stream().anyMatch(t -> t == null || t.isBlank())) {
            throw new IllegalArgumentException("Expected 1-20 nonblank text chunks");
        }
        var request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("model", model, "input", input, "encoding_format", "float")))).build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                throw new EmbeddingFailure("CLOUDFLARE_HTTP_" + status,
                        status == 408 || status == 429 || status >= 500);
            }
            byte[] bytes = response.body();
            if (bytes.length > 2_000_000) throw new EmbeddingFailure("RESPONSE_TOO_LARGE", false);
            return parse(json.readTree(bytes), input.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmbeddingFailure("REQUEST_INTERRUPTED", true);
        } catch (IOException e) {
            throw new EmbeddingFailure("CLOUDFLARE_NETWORK_ERROR", true);
        } catch (tools.jackson.core.JacksonException e) {
            throw new EmbeddingFailure("INVALID_RESPONSE_JSON", true);
        }
    }

    private List<float[]> parse(JsonNode root, int count) {
        JsonNode data = root.path("data");
        if (!data.isArray() || data.size() != count) throw new EmbeddingFailure("INVALID_RESPONSE_COUNT", true);
        float[][] ordered = new float[count][];
        for (JsonNode item : data) {
            var index = item.path("index");
            if (!index.isIntegralNumber() || !index.canConvertToInt()) throw new EmbeddingFailure("INVALID_RESPONSE_INDEX", true);
            int i = index.intValue();
            if (i < 0 || i >= count || ordered[i] != null) throw new EmbeddingFailure("INVALID_RESPONSE_INDEX", true);
            JsonNode vector = item.path("embedding");
            if (!vector.isArray() || vector.size() != DIMENSIONS) throw new EmbeddingFailure("INVALID_VECTOR_DIMENSIONS", false);
            float[] values = new float[DIMENSIONS];
            double norm = 0;
            for (int j = 0; j < values.length; j++) {
                if (!vector.get(j).isNumber()) throw new EmbeddingFailure("INVALID_VECTOR_VALUE", false);
                values[j] = vector.get(j).floatValue();
                if (!Float.isFinite(values[j])) throw new EmbeddingFailure("INVALID_VECTOR_VALUE", false);
                norm += (double) values[j] * values[j];
            }
            if (norm == 0) throw new EmbeddingFailure("ZERO_VECTOR", false);
            ordered[i] = values;
        }
        return List.of(ordered);
    }
}
