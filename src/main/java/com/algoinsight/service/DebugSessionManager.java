package com.algoinsight.service;

import com.algoinsight.debug.DebugSession;
import com.algoinsight.model.Dtos.StepFrame;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Manages live DebugSession instances by id. */
@Service
public class DebugSessionManager {
    private final Map<String, DebugSession> sessions = new ConcurrentHashMap<>();

    public DebugSession start(Path classDir, String mainClassName, Path sourceFile) throws Exception {
        DebugSession s = new DebugSession(classDir, mainClassName, sourceFile);
        sessions.put(s.id, s);
        return s;
    }

    public DebugSession get(String id) {
        DebugSession s = sessions.get(id);
        if (s == null) throw new IllegalArgumentException("Unknown session: " + id);
        return s;
    }

    public StepFrame step(String id, String action) throws Exception {
        DebugSession s = get(id);
        StepFrame f = s.step(action);
        if (f.finished()) {
            stop(id);
        }
        return f;
    }

    public void stop(String id) {
        DebugSession s = sessions.remove(id);
        if (s != null) s.close();
    }
}
