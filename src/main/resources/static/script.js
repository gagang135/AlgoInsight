let sessionId = null;


/*
START DEBUG SESSION
*/

async function startDebug() {

    const code =
        document.getElementById("editor").value;

    try {

        const res = await fetch(
            "/api/debug/start",
            {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ code })
            });

        const data = await res.json();


        /* STOP IF COMPILATION FAILED */

        if (!data.check.compiled) {

            showCompileErrors(data.check.compileErrors);

            updateAiNote(data.check.explanation);

            clearStdout();

            return;
        }


        sessionId = data.sessionId;

        clearStdout();

        if (data.initialFrame) {
            renderFrame(data.initialFrame);
        }

    } catch (err) {

        showError(err.message);

    }

}


/*
STEP EXECUTION
*/

async function stepDebug() {

    if (!sessionId) return;

    const res = await fetch(
        "/api/debug/step",
        {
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


/*
CONTINUE EXECUTION
*/

async function continueDebug() {

    if (!sessionId) return;

    const res = await fetch(
        "/api/debug/step",
        {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                sessionId,
                action: "continue"
            })
        });

    const frame = await res.json();

    renderFrame(frame);

}


/*
STOP SESSION
*/

async function stopDebug() {

    if (!sessionId) return;

    await fetch(
        "/api/debug/stop",
        {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ sessionId })
        });

    resetDebugger();

}


/*
RENDER FRAME DATA
*/

function renderFrame(frame) {

    if (!frame) return;

    renderVariables(frame.variables);

    updateExecutionInfo(frame);

    appendStdout(frame.stdout);

    updateAiNote(frame.aiNote);

}


/*
VARIABLE MEMORY BOXES
*/

function renderVariables(vars) {

    const container =
        document.getElementById("variables");

    container.innerHTML = "";

    Object.entries(vars || {})
        .forEach(([name, obj]) => {

            const wrapper =
                document.createElement("div");

            wrapper.className = "variable";


            /*
            HANDLE ARRAY VARIABLES
            */

            if (Array.isArray(obj.value)) {

                const arrayContainer =
                    document.createElement("div");

                arrayContainer.className =
                    "array-container";

                obj.value.forEach((val, index) => {

                    const cell =
                        document.createElement("div");

                    cell.className =
                        "array-cell";

                    cell.innerHTML = `
                        <div class="box">${val}</div>
                        <div class="array-index">${index}</div>
                    `;

                    arrayContainer.appendChild(cell);

                });

                wrapper.appendChild(arrayContainer);

            }


            /*
            HANDLE NORMAL VARIABLES
            */

            else {

                const valueBox =
                    document.createElement("div");

                valueBox.className = "box";

                valueBox.innerText =
                    obj.value ?? "null";

                wrapper.appendChild(valueBox);

            }


            /*
            VARIABLE NAME BELOW BOX
            */

            const label =
                document.createElement("div");

            label.className = "variable-label";

            label.innerText = name;

            wrapper.appendChild(label);

            container.appendChild(wrapper);

        });

}

/*
EXECUTION LINE PANEL
*/

function updateExecutionInfo(frame) {

    const lineEl =
        document.getElementById("currentLine");

    if (frame.finished) {

        document.getElementById("lineNumber")
            .innerText = "Execution finished";

        lineEl.innerText = "";

        return;
    }

    document.getElementById("lineNumber")
        .innerText = frame.line ?? "-";

    lineEl.innerText =
        frame.sourceLine ?? "";

    lineEl.classList.add("highlight-line");

    setTimeout(() =>
        lineEl.classList.remove("highlight-line"), 400);

}


/*
APPEND STDOUT (LINEAR EXECUTION TIMELINE)
*/

function appendStdout(stdout) {

    if (!stdout) return;

    const panel =
        document.getElementById("stdoutPanel");

    panel.classList.add("show-output");

    const line =
        document.createElement("div");

    line.className = "stdout-line";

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


/*
CLEAR STDOUT PANEL
*/

function clearStdout() {

    const panel =
        document.getElementById("stdoutPanel");

    panel.innerHTML = "";

    panel.classList.remove("show-output");

}


/*
AI EXPLANATION PANEL
*/

function updateAiNote(note) {

    document.getElementById("aiNote")
        .innerText = note ?? "";

}


/*
SHOW COMPILATION ERRORS
*/

function showCompileErrors(errors) {

    const container =
        document.getElementById("variables");

    container.innerHTML = `
        <div style="
            color:#ff4d4d;
            font-family:monospace;
            padding:12px;
            border-radius:6px;
            background:#1b1f3a;
        ">
            <strong>Compilation Error</strong><br><br>
            ${errors.join("<br>")}
        </div>
    `;
}


/*
RESET UI
*/

function resetDebugger() {

    sessionId = null;

    document.getElementById("variables").innerHTML = "";

    document.getElementById("aiNote").innerText = "";

    document.getElementById("lineNumber").innerText = "-";

    document.getElementById("currentLine").innerText = "";

    clearStdout();

}


/*
ERROR HANDLER
*/

function showError(msg) {

    document.getElementById("variables").innerHTML =
        `<p style="color:red;">${msg}</p>`;

}


/*
LINE NUMBER GUTTER
*/

const editor =
    document.getElementById("editor");

const lineNumbers =
    document.getElementById("lineNumbers");


function updateLineNumbers() {

    const lines =
        editor.value.split("\n").length;

    let numbers = "";

    for (let i = 1; i <= lines; i++) {

        numbers += i + "<br>";

    }

    lineNumbers.innerHTML = numbers;

}


editor.addEventListener("scroll", () => {

    lineNumbers.scrollTop =
        editor.scrollTop;

});


editor.addEventListener(
    "input",
    updateLineNumbers
);


updateLineNumbers();