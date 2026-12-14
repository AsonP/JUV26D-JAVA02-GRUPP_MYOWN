package se.grupp.nosqlsok.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import se.grupp.nosqlsok.config.AppConfig;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Hämtar embedding-vektorer från en lokal Ollama-server via POST /api/embed.
 */
public class OllamaEmbeddingClient {

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final ObjectMapper json = new ObjectMapper();
    private final String baseUrl;
    private final String model;

    public OllamaEmbeddingClient(AppConfig config) {
        this.baseUrl = config.ollamaUrl();
        this.model = config.embeddingModel();
    }

    public String model() {
        return model;
    }

    public float[] embed(String text) throws IOException, InterruptedException {
        String body = json.writeValueAsString(Map.of("model", model, "input", text));
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/embed"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Ollama svarade " + response.statusCode() + ": " + response.body());
        }

        JsonNode vector = json.readTree(response.body()).path("embeddings").path(0);
        if (!vector.isArray() || vector.isEmpty()) {
            throw new IOException("Ollama returnerade ingen vektor");
        }
        float[] result = new float[vector.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = (float) vector.get(i).asDouble();
        }
        return result;
    }
}
