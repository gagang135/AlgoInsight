package com.algoinsight.controller;

import com.algoinsight.ai.GeminiService;
import com.algoinsight.debug.DebugSession;
import com.algoinsight.model.Dtos.*;
import com.algoinsight.service.CompilerService;
import com.algoinsight.service.CompilerService.CompileResult;
import com.algoinsight.service.DebugSessionManager;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class DebuggerController {

    private final CompilerService compiler;
    private final DebugSessionManager sessions;
    private final GeminiService aiService;

    public DebuggerController(
            CompilerService compiler,
            DebugSessionManager sessions,
            GeminiService aiService
    ) {
        this.compiler = compiler;
        this.sessions = sessions;
        this.aiService = aiService;
    }

    /* ================= HEALTH ================= */

    @GetMapping("/health")
    public Object health() {
        return Map.of(
                "status", "ok",
                "ai", "enabled (phi3:mini)"
        );
    }

    /* ================= CHECK ================= */

    @PostMapping("/check")
    public CheckResult check(@Valid @RequestBody CodeRequest req) throws Exception {

        CompileResult cr = compiler.compile(req.code());

        String explanation = aiService.analyzeCode(req.code());

        return new CheckResult(
                cr.ok(),
                cr.errors(),
                explanation, null, null
        );
    }

    /* ================= DEBUG START ================= */

    @PostMapping("/debug/start")
    public ResponseEntity<?> start(@Valid @RequestBody CodeRequest req) throws Exception {

        CompileResult cr = compiler.compile(req.code());

        String explanation = aiService.analyzeCode(req.code());

        CheckResult checkResult = new CheckResult(
                cr.ok(),
                cr.errors(),
                explanation, null, null
        );

        if (!cr.ok()) {
            return ResponseEntity.badRequest()
                    .body(new StartSessionResponse(null, checkResult, null));
        }

        DebugSession session = sessions.start(
                cr.classDir(),
                cr.mainClassName(),
                cr.sourceFile()
        );

        StepFrame firstFrame = session.step("stepIn");

        StepFrame annotatedFrame = attachAiExplanation(firstFrame);

        return ResponseEntity.ok(
                new StartSessionResponse(
                        session.id,
                        checkResult,
                        annotatedFrame
                )
        );
    }

    /* ================= STEP ================= */

    @PostMapping("/debug/step")
    public StepFrame step(@Valid @RequestBody StepRequest req) throws Exception {

        if ("exit".equals(req.action())) {

            sessions.stop(req.sessionId());

            return new StepFrame(
                    0,
                    -1,
                    null,
                    null,
                    null,
                    null,
                    "Debugger exited",
                    true,
                    "Exited"
            );
        }

        StepFrame frame = sessions.step(req.sessionId(), req.action());

        return attachAiExplanation(frame);
    }

    /* ================= STOP ================= */

    @PostMapping("/debug/stop")
    public Object stop(@Valid @RequestBody SessionRequest req) {

        sessions.stop(req.sessionId());

        return Map.of("stopped", true);
    }

    /* ================= HISTORY ================= */

    @GetMapping("/debug/{sessionId}/history")
    public List<StepFrame> history(@PathVariable String sessionId) {
        return sessions.get(sessionId).getHistory();
    }

    /* ================= AI ENDPOINTS ================= */

    // 🔹 Monaco suggestion
    @PostMapping("/ai/suggest")
    public Map<String, String> suggest(@RequestBody CodeRequest req) {
        return Map.of("suggestion", aiService.suggestNextLine(req.code()));
    }

    // 🔹 Fix code
    @PostMapping("/ai/fix")
    public Map<String, String> fix(@RequestBody CodeRequest req) {
        return Map.of("result", aiService.suggestFix(req.code()));
    }

    // 🔹 Complexity
    @PostMapping("/ai/complexity")
    public Map<String, String> complexity(@RequestBody CodeRequest req) {
        return Map.of("result", aiService.analyzeComplexity(req.code()));
    }

    /* ================= AI STEP EXPLANATION ================= */

    private StepFrame attachAiExplanation(StepFrame frame) {

        if (frame == null || frame.finished() || frame.sourceLine() == null) {
            return frame;
        }

        String explanation = aiService.explainStep(
                frame.sourceLine(),
                frame.variables()
        );

        if (explanation == null || explanation.isBlank()) {
            return frame;
        }

        return new StepFrame(
                frame.stepIndex(),
                frame.line(),
                frame.method(),
                frame.sourceLine(),
                frame.variables(),
                frame.stdout(),
                explanation,
                frame.finished(),
                frame.exitReason()
        );
    }
}