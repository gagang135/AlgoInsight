let sessionId = null;
let editorInstance = null;
let lastAnalyzedCode = "";
let complexityTriggered = false;

/* =============================
   MONACO EDITOR INIT
============================= */

require.config({
    paths: {
        vs: "https://unpkg.com/monaco-editor@0.44.0/min/vs"
    }
});

require(["vs/editor/editor.main"], function () {

    editorInstance = monaco.editor.create(
        document.getElementById("editor"),
        {
            value: "//enter a java code here",
            language: "java",
            theme: "vs-dark",
            automaticLayout: true,
            fontSize: 14
        }
    );

});

/* =============================
   START DEBUG
============================= */

async function startDebug() {

    const code = editorInstance.getValue();

    try {

        const res = await fetch("/api/debug/start", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ code })
        });

        const data = await res.json();

        if (!data.check.compiled) {

            showCompileErrors(data.check.compileErrors);
            updateAiNote(data.check.explanation);
            clearStdout();
            return;
        }

        sessionId = data.sessionId;

        // 🔥 reset flags properly
        complexityTriggered = false;
        lastAnalyzedCode = "";

        clearStdout();

        if (data.initialFrame) {
            renderFrame(data.initialFrame);
        }

    } catch (err) {
        showError(err.message);
    }
}

/* =============================
   STEP
============================= */

async function stepDebug() {

    if (!sessionId) return;

    const res = await fetch("/api/debug/step", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
            sessionId,
            action: "stepOver"
        })
    });

    const frame = await res.json();

    renderFrame(frame);
}

/* =============================
   CONTINUE (FINAL EXECUTION)
============================= */

async function continueDebug() {

    if (!sessionId) return;

    const res = await fetch("/api/debug/step", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
            sessionId,
            action: "continue"
        })
    });

    const frame = await res.json();

    renderFrame(frame);

    /* =============================
       RUN COMPLEXITY ONLY HERE
    ============================== */

    if (frame.finished && !complexityTriggered) {

        complexityTriggered = true;

        setTimeout(() => {
            analyzeComplexity();
        }, 500);
    }
}

/* =============================
   STOP
============================= */

async function stopDebug() {

    if (!sessionId) return;

    await fetch("/api/debug/stop", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId })
    });

    resetDebugger();
}

/* =============================
   COMPLEXITY ANALYSIS
============================= */

async function analyzeComplexity() {

    const code = editorInstance.getValue();

    if (code === lastAnalyzedCode) return;
    lastAnalyzedCode = code;

    try {

        const res = await fetch("/api/ai/complexity", {
            method: "POST",
            headers: {
                "Content-Type": "application/json"
            },
            body: JSON.stringify({ code })
        });

        const data = await res.json();

        const aiPanel = document.getElementById("aiNote");

        aiPanel.innerText +=
            "\n\n========= FINAL ANALYSIS =========\n" +
            data.result;

    } catch (err) {
        console.error("Complexity Error:", err);
    }
}

/* =============================
   RENDER FRAME
============================= */

function renderFrame(frame) {

    if (!frame) return;

    renderVariables(frame.variables);
    updateExecutionInfo(frame);
    appendStdout(frame.stdout);
    updateAiNote(frame.aiNote);

    // ❌ NO complexity trigger here anymore
}

/* =============================
   VARIABLES
============================= */

function renderVariables(vars) {

    const container = document.getElementById("variables");
    container.innerHTML = "";

    Object.entries(vars || {}).forEach(([name, obj]) => {

        const wrapper = document.createElement("div");
        wrapper.className = "variable";

        if (Array.isArray(obj.value)) {

            const arrayContainer = document.createElement("div");
            arrayContainer.className = "array-container";

            obj.value.forEach((val, index) => {

                const cell = document.createElement("div");
                cell.className = "array-cell";

                cell.innerHTML = `
                    <div class="box">${val}</div>
                    <div class="array-index">${index}</div>
                `;

                arrayContainer.appendChild(cell);
            });

            wrapper.appendChild(arrayContainer);

        } else {

            const valueBox = document.createElement("div");
            valueBox.className = "box";
            valueBox.innerText = obj.value ?? "null";

            wrapper.appendChild(valueBox);
        }

        const label = document.createElement("div");
        label.className = "variable-label";
        label.innerText = name;

        wrapper.appendChild(label);
        container.appendChild(wrapper);
    });
}

/* =============================
   EXECUTION PANEL
============================= */

function updateExecutionInfo(frame) {

    const lineEl = document.getElementById("currentLine");

    if (frame.finished) {
        document.getElementById("lineNumber").innerText = "Execution finished";
        lineEl.innerText = "";
        return;
    }

    document.getElementById("lineNumber").innerText = frame.line ?? "-";
    lineEl.innerText = frame.sourceLine ?? "";

    lineEl.classList.add("highlight-line");

    setTimeout(() =>
        lineEl.classList.remove("highlight-line"), 400);
}

/* =============================
   STDOUT
============================= */

function appendStdout(stdout) {

    if (!stdout) return;

    const panel = document.getElementById("stdoutPanel");

    panel.classList.add("show-output");

    const line = document.createElement("div");
    panel.appendChild(line);

    let i = 0;

    function typeChar() {
        if (i < stdout.length) {
            line.innerText += stdout[i];
            i++;
            setTimeout(typeChar, 12);
        }
    }

    typeChar();
}

function clearStdout() {
    const panel = document.getElementById("stdoutPanel");
    panel.innerHTML = "";
    panel.classList.remove("show-output");
}

/* =============================
   AI PANEL
============================= */

function updateAiNote(note) {
    document.getElementById("aiNote").innerText = note ?? "";
}

/* =============================
   ERRORS
============================= */

function showCompileErrors(errors) {
    const container = document.getElementById("variables");

    container.innerHTML = `
        <div style="color:#ff4d4d; font-family:monospace;">
            <strong>Compilation Error</strong><br><br>
            ${errors.join("<br>")}
        </div>
    `;
}

function showError(msg) {
    document.getElementById("variables").innerHTML =
        `<p style="color:red;">${msg}</p>`;
}

/* =============================
   RESET
============================= */

function resetDebugger() {

    sessionId = null;
    complexityTriggered = false;
    lastAnalyzedCode = "";

    document.getElementById("variables").innerHTML = "";
    document.getElementById("aiNote").innerText = "";
    document.getElementById("lineNumber").innerText = "-";
    document.getElementById("currentLine").innerText = "";

    clearStdout();
}