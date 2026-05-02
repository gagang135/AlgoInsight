package com.algoinsight.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Service
public class GeminiService {

    private final HttpClient httpClient;
    private final ObjectMapper mapper = new ObjectMapper();

    @Value("${ollama.url}")
    private String ollamaUrl;

    @Value("${ollama.model}")
    private String model;

    public GeminiService() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();
    }

    public String analyzeCode(String code) {

        try {

            if (code == null || code.isBlank()) {
                return "No code provided.";
            }

            String prompt = """
                    Explain what the following Java code does in one sentence:

                    %s
                    """.formatted(code);

            String requestJson = mapper.writeValueAsString(
                    new OllamaRequest(model, prompt, false)
            );

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ollamaUrl))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                    .build();

            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.body() == null || response.body().isBlank()) {
                return "AI returned empty response.";
            }

            JsonNode root = mapper.readTree(response.body());

            String result = root.path("response").asText();

            if (result == null || result.isBlank()) {
                return "AI returned empty response.";
            }

            return result.trim();

        } catch (Exception e) {

            return "AI analysis failed: " + e.getMessage();
        }
    }

    record OllamaRequest(
            String model,
            String prompt,
            boolean stream
    ) {}
}