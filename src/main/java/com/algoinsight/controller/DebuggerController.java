package com.algoinsight.controller;

import com.algoinsight.ai.GeminiService;
import com.algoinsight.debug.DebugSession;
import com.algoinsight.model.Dtos.CheckResult;
import com.algoinsight.model.Dtos.CodeRequest;
import com.algoinsight.model.Dtos.SessionRequest;
import com.algoinsight.model.Dtos.StartSessionResponse;
import com.algoinsight.model.Dtos.StepFrame;
import com.algoinsight.model.Dtos.StepRequest;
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

    @GetMapping("/health")
    public Object health() {
        return Map.of(
                "status", "ok",
                "ai", "enabled (Ollama phi3:mini)"
        );
    }

    /** Check compilation + AI explanation */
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

    /** Compile + start debug session */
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

    /** Step debugger */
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

    @PostMapping("/debug/stop")
    public Object stop(@Valid @RequestBody SessionRequest req) {

        sessions.stop(req.sessionId());

        return Map.of("stopped", true);
    }

    @GetMapping("/debug/{sessionId}/history")
    public List<StepFrame> history(@PathVariable String sessionId) {
        return sessions.get(sessionId).getHistory();
    }

    private StepFrame attachAiExplanation(StepFrame frame) {

        if (frame == null || frame.finished() || frame.sourceLine() == null) {
            return frame;
        }

        String explanation = aiService.analyzeCode(frame.sourceLine());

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