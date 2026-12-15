document.addEventListener("play", function (event) {
    if (event.target.tagName !== "AUDIO") return;
    document.querySelectorAll("audio").forEach(function (audio) {
        if (audio !== event.target) audio.pause();
    });
}, true);

const previewForm = document.getElementById("preview-form");
const videoSelection = document.getElementById("video-selection");
if (previewForm && videoSelection) {
    const url = document.getElementById("video-url");
    const originalUrl = url.value;
    const notice = document.getElementById("preview-notice");
    let dirty = false;
    let clearing;
    function clearPreview() {
        if (!clearing) {
            clearing = fetch("/youtube/clear-preview", {
                method: "POST", body: new FormData(previewForm), credentials: "same-origin", keepalive: true
            }).then(response => {
                if (response.redirected && new URL(response.url).pathname === "/login") {
                    window.location.assign(response.url);
                    throw new Error("Sign in again to continue.");
                }
                if (!response.ok) throw new Error("Could not clear the old preview. Check your connection.");
            }).catch(error => {
                clearing = null;
                throw error;
            });
        }
        return clearing;
    }
    url.addEventListener("input", function () {
        if (dirty || url.value.trim() === originalUrl) return;
        dirty = true;
        videoSelection.hidden = true;
        notice.textContent = "Link changed. Preview the video again.";
        clearPreview().catch(error => { notice.textContent = error.message; });
    });
    document.addEventListener("click", function (event) {
        const link = event.target.closest("a[href^='/library'], a[href^='/tonies'], " +
            "a[href^='/youtube'], a[href^='/jobs']");
        if (!dirty || !link || event.defaultPrevented || event.button !== 0 ||
                event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        clearPreview().then(() => window.location.assign(link.href))
            .catch(error => { notice.textContent = error.message; });
    });
    previewForm.addEventListener("submit", function (event) {
        if (!dirty) return;
        event.preventDefault();
        const submitter = event.submitter;
        clearPreview().then(() => {
            dirty = false;
            previewForm.requestSubmit(submitter);
        }).catch(error => { notice.textContent = error.message; });
    });
}

const importForm = document.getElementById("import-form");
if (importForm) {
    importForm.addEventListener("submit", function (event) {
        event.preventDefault();
        const status = document.getElementById("import-status");
        const button = importForm.querySelector("button[type=submit]");
        const request = new XMLHttpRequest();
        const body = new FormData(importForm);
        button.disabled = true;
        status.textContent = "Importing MP3...";
        request.open("POST", importForm.action);
        request.upload.addEventListener("progress", function (progress) {
            if (progress.lengthComputable) {
                status.textContent = progress.loaded === progress.total
                    ? "Checking MP3 audio and saving it to your library..."
                    : "Importing MP3: " + Math.floor(progress.loaded * 100 / progress.total) + "%";
            }
        });
        request.addEventListener("load", function () {
            if (request.status >= 200 && request.status < 300) {
                window.location.assign(request.responseURL);
                return;
            }
            const page = new DOMParser().parseFromString(request.responseText, "text/html");
            const notice = page.querySelector(".notice");
            status.textContent = request.status === 413 ? "MP3 files must be at most 250 MiB."
                : notice ? notice.textContent : "Import failed. Please try again.";
            status.classList.add("notice");
            button.disabled = false;
        });
        request.addEventListener("error", function () {
            status.textContent = "Import failed. Check your connection and try again.";
            status.classList.add("notice");
            button.disabled = false;
        });
        request.send(body);
    });
}

const reviewForm = document.getElementById("review-form");
if (reviewForm) {
    const title = reviewForm.elements.title;
    const position = reviewForm.elements.position;
    const key = ["storybook-draft", reviewForm.elements.flow.value, reviewForm.dataset.draftSource,
        reviewForm.dataset.draftTonie, reviewForm.dataset.draftRevision].join(":");
    try {
        const draft = JSON.parse(sessionStorage.getItem(key) || "null");
        if (draft && typeof draft.title === "string" && draft.title.length <= 200) title.value = draft.title;
        if (draft && Array.from(position.options).some(option => option.value === draft.position))
            position.value = draft.position;
        function saveDraft() {
            try {
                sessionStorage.setItem(key, JSON.stringify({title: title.value, position: position.value}));
            } catch (error) {
                console.warn("Could not save this story draft in the browser.", error);
            }
        }
        title.addEventListener("input", saveDraft);
        position.addEventListener("change", saveDraft);
    } catch (error) {
        console.warn("Could not restore this story draft in the browser.", error);
    }
}

let previousJob = document.getElementById("job-panel");
let previousId = previousJob ? previousJob.dataset.jobId : "";
let previousStage = previousJob ? previousJob.dataset.jobStage : "";
document.body.addEventListener("htmx:afterSwap", function (event) {
    if (event.detail.target.id !== "job-panel") return;
    const current = document.getElementById("job-panel");
    if (!current) return;
    const terminal = ["COMPLETE", "FAILED", "INTERRUPTED"];
    if (previousId && previousId === current.dataset.jobId
            && !terminal.includes(previousStage) && terminal.includes(current.dataset.jobStage)) {
        window.location.reload();
        return;
    }
    previousId = current.dataset.jobId;
    previousStage = current.dataset.jobStage;
});
