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

    /* ================= CORE AI CALL ================= */

    private String callAI(String prompt) {

        try {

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
        	e.printStackTrace();  // VERY IMPORTANT

        	return "AI failed: " + e.toString();        }
    }

    /* ================= FEATURES ================= */

    // 1. General explanation
    public String analyzeCode(String code) {

        if (code == null || code.isBlank()) {
            return "No code provided.";
        }

        String prompt = """
        Explain this Java code.

        Rules:
        • Use bullet points
        • Keep it simple
        • Max 4 points

        Code:
        %s
        """.formatted(code);

        return callAI(prompt);
    }

    // 2. Step explanation (for debugger)
    public String explainStep(String line, Object variables) {

        String prompt = """
        Explain this execution step.

        Rules:
        • Mention variable changes
        • Keep it short
        • Use bullet points

        Line:
        %s

        Variables:
        %s
        """.formatted(line, variables);

        return callAI(prompt);
    }

    // 3. Next line suggestion (Monaco)
    public String suggestNextLine(String code) {

        String prompt = """
        Continue this Java code.

        Rules:
        • Return ONLY next line
        • No explanation

        Code:
        %s
        """.formatted(code);

        return callAI(prompt);
    }

    // 4. Fix code
    public String suggestFix(String code) {

        String prompt = """
        Find errors and fix this Java code.

        Return:
        • Issue
        • Fix
        • Corrected Code

        Code:
        %s
        """.formatted(code);

        return callAI(prompt);
    }

    // 5. Complexity analysis
    public String analyzeComplexity(String code) {

    	String prompt = """
    			Analyze the Java code and return ONLY this format:

    			Time Complexity: O(?)
    			Space Complexity: O(?)

    			Reason:
    			• point 1
    			• point 2
    			• point 3

    			Keep it SHORT.
    			Do NOT explain in paragraphs.

    			Code:
    			%s
    			""".formatted(code);

        return callAI(prompt);
    }

    /* ================= REQUEST MODEL ================= */

    record OllamaRequest(
            String model,
            String prompt,
            boolean stream
    ) {}
}