package com.roadflow.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Google Gemini over its public REST API. The only secret is the API key, which comes from the
 * GEMINI_API_KEY environment variable and is sent in a header, never in the address or the logs.
 */
public final class GeminiModel implements TextModel {

    static final String DEFAULT_BASE = "https://generativelanguage.googleapis.com/v1beta";

    private final String apiKey;
    private final String model;
    private final String base;
    private final Duration timeout;
    private final HttpClient http;

    public GeminiModel(String apiKey, String model) {
        this(apiKey, model, DEFAULT_BASE, Duration.ofSeconds(20));
    }

    GeminiModel(String apiKey, String model, String base, Duration timeout) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.base = base;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public boolean available() {
        return !apiKey.isEmpty();
    }

    @Override
    public String generate(String instruction, String facts) throws ModelException {
        return send(instruction, facts, false);
    }

    @Override
    public String generateJson(String instruction, String facts) throws ModelException {
        return send(instruction, facts, true);
    }

    private String send(String instruction, String facts, boolean json) throws ModelException {
        if (!available()) {
            throw new ModelException("AI help is not set up: the server has no GEMINI_API_KEY.");
        }
        String body = "{\"systemInstruction\":{\"parts\":[{\"text\":" + Json.quote(instruction)
                + "}]},\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + Json.quote(facts)
                + "}]}],\"generationConfig\":{\"temperature\":0.2"
                + (json ? ",\"responseMimeType\":\"application/json\"" : "") + "}}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/models/" + model + ":generateContent"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelException("The AI request was interrupted.", e);
        } catch (IOException e) {
            throw new ModelException("Could not reach Gemini. Check the internet connection.", e);
        }
        if (response.statusCode() != 200) throw new ModelException(describeFailure(response));
        return textOf(response.body());
    }

    /** Never includes the key. Names the likely fix for the usual failures. */
    private String describeFailure(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status == 400 || status == 403) {
            String reason = errorMessage(response.body());
            if (reason.toLowerCase().contains("api key")) {
                return "Gemini rejected the API key. Check GEMINI_API_KEY.";
            }
        }
        return switch (status) {
            case 404 -> "Gemini does not know the model \"" + model
                    + "\". Set GEMINI_MODEL to a model your key can use.";
            case 429 -> "Gemini says the quota is used up. Try again in a minute.";
            default -> "Gemini failed (HTTP " + status + ").";
        };
    }

    private static String errorMessage(String body) {
        try {
            if (Json.parse(body) instanceof Map<?, ?> top && top.get("error") instanceof Map<?, ?> err
                    && err.get("message") instanceof String message) {
                return message;
            }
        } catch (IllegalArgumentException ignored) {
            // Not JSON. The status code alone will do.
        }
        return "";
    }

    /** The reply text, or a ModelException when Gemini gave no answer (for example, it was blocked). */
    static String textOf(String body) throws ModelException {
        Object parsed;
        try {
            parsed = Json.parse(body);
        } catch (IllegalArgumentException e) {
            throw new ModelException("Gemini sent a reply that could not be read.", e);
        }
        if (parsed instanceof Map<?, ?> top && top.get("candidates") instanceof List<?> candidates
                && !candidates.isEmpty() && candidates.get(0) instanceof Map<?, ?> first
                && first.get("content") instanceof Map<?, ?> content
                && content.get("parts") instanceof List<?> parts) {
            StringBuilder text = new StringBuilder();
            for (Object part : parts) {
                if (part instanceof Map<?, ?> p && p.get("text") instanceof String s) text.append(s);
            }
            if (!text.toString().isBlank()) return text.toString().strip();
        }
        throw new ModelException("Gemini gave no answer. Try again.");
    }
}
