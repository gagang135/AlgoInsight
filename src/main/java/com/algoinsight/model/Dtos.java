package com.algoinsight.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Map;

/** All DTOs in one file for brevity. */
public class Dtos {

    public record CodeRequest(@NotBlank String code) {}

    public record StepRequest(@NotBlank String sessionId, @NotBlank String action) {
        // action: "stepIn" | "stepOver" | "stepOut" | "continue" | "exit"
    }

    public record SessionRequest(@NotBlank String sessionId) {}

    /** Result of correctness check + AI explanation. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CheckResult(
            boolean compiled,
            List<String> compileErrors,
            String explanation,
            List<String> bugs,
            List<String> suggestions
    ) {}

    /** Snapshot at one execution step. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StepFrame(
            int stepIndex,
            int line,
            String method,
            String sourceLine,
            Map<String, Variable> variables,
            String stdout,
            String aiNote,    // Gemini's plain-English note for this step
            boolean finished,
            String exitReason
    ) {}

    public record Variable(String type, Object value) {}

    public record StartSessionResponse(
            String sessionId,
            CheckResult check,
            StepFrame initialFrame
    ) {}
}
