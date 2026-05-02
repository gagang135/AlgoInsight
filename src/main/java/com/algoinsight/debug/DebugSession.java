package com.algoinsight.debug;

import com.algoinsight.model.Dtos.StepFrame;
import com.algoinsight.model.Dtos.Variable;
import com.sun.jdi.*;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.connect.LaunchingConnector;
import com.sun.jdi.event.*;
import com.sun.jdi.request.EventRequest;
import com.sun.jdi.request.MethodEntryRequest;
import com.sun.jdi.request.MethodExitRequest;
import com.sun.jdi.request.StepRequest;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Wraps a JDI launching session for one user program.
 * Capable of: stepIn, stepOver, stepOut, continue (resume), exit.
 * Captures variable snapshots and stdout per step.
 */
public class DebugSession implements AutoCloseable {

    public final String id = UUID.randomUUID().toString();
    private final VirtualMachine vm;
    private final EventQueue eventQueue;
    private final Process process;
    private final List<String> sourceLines;
    private final String mainClassName;

    private final BlockingQueue<String> stdoutBuf = new LinkedBlockingQueue<>();
    private final List<StepFrame> history = Collections.synchronizedList(new ArrayList<>());
    private int stepIndex = 0;
    private volatile boolean finished = false;
    private volatile String exitReason = null;
    private ThreadReference mainThread;

    public DebugSession(Path classDir, String mainClassName, Path sourceFile) throws Exception {
        this.mainClassName = mainClassName;
        this.sourceLines = Files.readAllLines(sourceFile);

        LaunchingConnector connector = Bootstrap.virtualMachineManager().defaultConnector();
        Map<String, Connector.Argument> args = connector.defaultArguments();
        args.get("main").setValue(mainClassName);
        args.get("options").setValue("-cp \"" + classDir.toAbsolutePath() + "\"");
        args.get("suspend").setValue("true");

        this.vm = connector.launch(args);
        this.process = vm.process();
        this.eventQueue = vm.eventQueue();

        // Pump stdout/stderr from child JVM
        startStreamPump(process.getInputStream(), stdoutBuf);
        startStreamPump(process.getErrorStream(), stdoutBuf);

        // Request method entry so we can grab the first frame in main()
        MethodEntryRequest mer = vm.eventRequestManager().createMethodEntryRequest();
        mer.addClassFilter(mainClassName);
        mer.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
        mer.enable();

        MethodExitRequest mxr = vm.eventRequestManager().createMethodExitRequest();
        mxr.addClassFilter(mainClassName);
        mxr.setSuspendPolicy(EventRequest.SUSPEND_NONE);
        mxr.enable();

        vm.resume();
    }

    private void startStreamPump(InputStream in, BlockingQueue<String> buf) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
                String line;
                while ((line = r.readLine()) != null) buf.offer(line);
            } catch (IOException ignored) {}
        });
        t.setDaemon(true);
        t.start();
    }

    /** Step the program forward. Returns the snapshot reached. */
    public synchronized StepFrame step(String action) throws Exception {
        if (finished) return finishedFrame();

        if (mainThread == null) {
            // First call: process events until we land inside main()
            return waitForFirstFrame();
        }

        int depth = switch (action) {
            case "stepIn"   -> StepRequest.STEP_INTO;
            case "stepOver" -> StepRequest.STEP_OVER;
            case "stepOut"  -> StepRequest.STEP_OUT;
            default         -> -1;
        };

        if ("continue".equals(action)) {
            // run until end (or next breakpoint — none set, so end)
            vm.resume();
            return waitForExitOrSuspend();
        }

        if (depth == -1) {
            close();
            return finishedFrame("Exited by user");
        }

        // Clear any prior step requests
        vm.eventRequestManager().deleteEventRequests(
                new ArrayList<>(vm.eventRequestManager().stepRequests()));

        StepRequest sr = vm.eventRequestManager().createStepRequest(
                mainThread, StepRequest.STEP_LINE, depth);
        sr.addClassFilter(mainClassName);
        sr.addCountFilter(1);
        sr.enable();

        vm.resume();
        return waitForExitOrSuspend();
    }

    private StepFrame waitForFirstFrame() throws Exception {
        while (!finished) {
            EventSet set = eventQueue.remove(2000);
            if (set == null) continue;
            for (Event ev : set) {
                if (ev instanceof MethodEntryEvent me) {
                    if (me.method().name().equals("main")) {
                        mainThread = me.thread();
                        // Disable method entry req — we only needed it for the first hit
                        vm.eventRequestManager().deleteEventRequest(me.request());
                        return capture(mainThread, "stepIn");
                    }
                } else if (ev instanceof VMDisconnectEvent || ev instanceof VMDeathEvent) {
                    return finishedFrame("Program ended before main()");
                }
            }
            set.resume();
        }
        return finishedFrame();
    }

    private StepFrame waitForExitOrSuspend() throws Exception {
        while (!finished) {
            EventSet set = eventQueue.remove(2000);
            if (set == null) continue;
            for (Event ev : set) {
                if (ev instanceof StepEvent se) {
                    StepFrame f = capture(se.thread(), "step");
                    // Disable used step request
                    vm.eventRequestManager().deleteEventRequest(se.request());
                    return f;
                } else if (ev instanceof VMDisconnectEvent || ev instanceof VMDeathEvent) {
                    return finishedFrame("Program completed");
                }
            }
        }
        return finishedFrame();
    }

    private StepFrame capture(ThreadReference thread, String action) {
        try {
            if (thread.frameCount() == 0) return finishedFrame("No frames");
            StackFrame frame = thread.frame(0);
            Location loc = frame.location();
            int line = loc.lineNumber();
            String method = loc.method().name();
            String src = (line > 0 && line <= sourceLines.size())
                    ? sourceLines.get(line - 1).trim() : "";

            Map<String, Variable> vars = new LinkedHashMap<>();
            try {
                for (LocalVariable lv : frame.visibleVariables()) {
                    Value v = frame.getValue(lv);
                    vars.put(lv.name(), new Variable(lv.typeName(), renderValue(v)));
                }
            } catch (AbsentInformationException e) {
                vars.put("_info", new Variable("note", "Compile with -g for variables (already enabled)."));
            }

            String out = drainStdout();
            stepIndex++;
            StepFrame sf = new StepFrame(stepIndex, line, method, src, vars,
                    out.isEmpty() ? null : out, null, false, null);
            history.add(sf);
            return sf;
        } catch (Exception e) {
            return finishedFrame("Capture error: " + e.getMessage());
        }
    }

    private Object renderValue(Value v) {
        if (v == null) return null;
        if (v instanceof PrimitiveValue pv) {
            if (pv instanceof IntegerValue iv)   return iv.value();
            if (pv instanceof LongValue lv)      return lv.value();
            if (pv instanceof DoubleValue dv)    return dv.value();
            if (pv instanceof FloatValue fv)     return fv.value();
            if (pv instanceof BooleanValue bv)   return bv.value();
            if (pv instanceof CharValue cv)      return String.valueOf(cv.value());
            if (pv instanceof ByteValue bv)      return bv.value();
            if (pv instanceof ShortValue sv)     return sv.value();
        }
        if (v instanceof StringReference sr) return sr.value();
        if (v instanceof ArrayReference ar) {
            int len = Math.min(ar.length(), 50);
            List<Object> items = new ArrayList<>();
            for (int i = 0; i < len; i++) items.add(renderValue(ar.getValue(i)));
            if (ar.length() > len) items.add("...(+" + (ar.length() - len) + ")");
            return items;
        }
        if (v instanceof ObjectReference or) {
            return or.referenceType().name() + "@" + or.uniqueID();
        }
        return v.toString();
    }

    private String drainStdout() {
        List<String> lines = new ArrayList<>();
        stdoutBuf.drainTo(lines);
        return String.join("\n", lines);
    }

    private StepFrame finishedFrame() { return finishedFrame(exitReason != null ? exitReason : "Done"); }
    private StepFrame finishedFrame(String reason) {
        finished = true;
        exitReason = reason;
        String out = drainStdout();
        return new StepFrame(++stepIndex, -1, null, null, null,
                out.isEmpty() ? null : out, null, true, reason);
    }

    public List<StepFrame> getHistory() { return history; }
    public boolean isFinished() { return finished; }

    @Override
    public void close() {
        finished = true;
        try { vm.dispose(); } catch (Exception ignored) {}
        try { if (process.isAlive()) process.destroyForcibly(); } catch (Exception ignored) {}
    }
}
