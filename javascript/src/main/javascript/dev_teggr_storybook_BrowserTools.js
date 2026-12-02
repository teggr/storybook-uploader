(function(exports){
"use strict";
var o = {}, client = null, importState = "IDLE", audio = null, audioUrl = null;
var audioState = "", generation = 0, sessionGeneration = 0, upload = null, audioFetch = null;

function message(error) {
    if (error && (error.error === "login_required" || error.error === "consent_required"
            || error.error === "missing_refresh_token")) return "Please sign in again.";
    return "Authentication failed. Please sign in again.";
}
function safePath(value) {
    if (typeof value !== "string" || value.charAt(0) !== "/" || value.charAt(1) === "/"
            || value.indexOf("\\") !== -1 || /[\u0000-\u001f]/.test(value)) return "/";
    try {
        var url = new URL(value, window.location.origin);
        return url.origin === window.location.origin ? url.pathname + url.search + url.hash : "/";
    } catch (e) { return "/"; }
}
function loadSdk() {
    return new Promise(function(resolve, reject) {
        if (window.auth0 && window.auth0.Auth0Client) { resolve(); return; }
        var script = document.createElement("script");
        script.src = "/auth0-spa-js.production.js";
        script.onload = resolve;
        script.onerror = function() { reject(new Error("Auth0 SDK is unavailable")); };
        document.head.appendChild(script);
    });
}
function initialize() {
    var session = sessionGeneration;
    return Promise.all([loadSdk(), fetch("/api/auth/config", {credentials: "same-origin", cache: "no-store"}).then(function(r) {
        if (!r.ok) throw new Error("Auth configuration is unavailable");
        return r.json();
    })]).then(async function(values) {
        var config = values[1];
        if (!config.domain || !config.clientId || !config.audience) throw new Error("Invalid auth configuration");
        if (session !== sessionGeneration) throw new Error("Session ended");
        var nextClient = new window.auth0.Auth0Client({
            domain: config.domain, clientId: config.clientId, cacheLocation: "memory",
            authorizationParams: {redirect_uri: window.location.origin, audience: config.audience}
        });
        var params = new URLSearchParams(window.location.search);
        if (params.has("state") && (params.has("code") || params.has("error"))) {
            try {
                var result = await nextClient.handleRedirectCallback();
                window.history.replaceState({}, document.title, safePath(result.appState && result.appState.returnTo));
            } catch (e) {
                window.history.replaceState({}, document.title, "/");
                throw e;
            }
        } else {
            await nextClient.checkSession();
        }
        var authenticated = await nextClient.isAuthenticated();
        if (session !== sessionGeneration) throw new Error("Session ended");
        client = nextClient;
        return authenticated ? "AUTHENTICATED" : "LOGIN";
    });
}
function token(refresh) {
    if (!client) return Promise.reject(new Error("Not initialized"));
    var session = sessionGeneration, activeClient = client;
    return activeClient.getTokenSilently(refresh ? {cacheMode: "off"} : {}).then(function(value) {
        if (session !== sessionGeneration || client !== activeClient) throw new Error("Session ended");
        return value;
    });
}
function apiUrl(path) {
    var u = new URL(path, window.location.origin);
    if (u.origin !== window.location.origin || !u.pathname.startsWith("/api/"))
        throw new Error("Invalid API path");
    return u.href;
}
function clearAudio() {
    generation++;
    if (audioFetch) { audioFetch.abort(); audioFetch = null; }
    if (audio) { audio.pause(); audio.src = ""; audio = null; }
    if (audioUrl) { URL.revokeObjectURL(audioUrl); audioUrl = null; }
    audioState = "";
}
function authorizedFetch(path, refresh, signal) {
    return token(refresh).catch(function() { throw new Error("AUTH_EXPIRED"); }).then(function(t) {
        if (signal.aborted) throw new Error("Audio request canceled");
        return fetch(apiUrl(path), {headers: {Authorization: "Bearer " + t}, credentials: "same-origin", cache: "no-store", signal: signal});
    }).then(function(response) {
        if (response.status === 401 && !refresh && !signal.aborted) return authorizedFetch(path, true, signal);
        if (response.status === 401) throw new Error("AUTH_EXPIRED");
        if (!response.ok) throw new Error("Media request failed");
        return response;
    });
}
o.origin_ = function(callback) { callback.complete(window.location.origin); };
o.initializeAuth_ = function(callback) {
    var session = sessionGeneration;
    initialize().then(function(status) { callback.complete(status); }, function(e) {
        if (session === sessionGeneration) {
            client = null;
        }
        callback.complete("ERROR:" + message(e));
    });
};
o.login_ = function(callback) {
    if (!client) { callback.complete("ERROR:Authentication is not ready."); return; }
    client.loginWithRedirect({appState: {returnTo: safePath(window.location.pathname + window.location.search + window.location.hash)}})
        .then(function() { callback.complete(""); }, function(e) { callback.complete("ERROR:" + message(e)); });
};
o.logout_ = function(callback) {
    sessionGeneration++;
    clearAudio();
    if (upload) { upload.abort(); upload = null; }
    importState = "IDLE";
    var oldClient = client;
    client = null;
    if (!oldClient) { callback.complete(""); return; }
    oldClient.logout({logoutParams: {returnTo: window.location.origin}})
        .then(function() { callback.complete(""); }, function(e) {
            oldClient.logout({openUrl: false}).catch(function() {}).then(function() {
                callback.complete("ERROR:" + message(e));
            });
        });
};
o.cancelOperations_ = function(callback) {
    sessionGeneration++;
    clearAudio();
    if (upload) { upload.abort(); upload = null; }
    importState = "IDLE";
    callback.complete();
};
o.accessToken__boolean = function(refresh, callback) {
    token(refresh).then(function(t) { callback.complete(t); },
        function(e) { callback.complete("ERROR:" + message(e)); });
};
o.chooseMp3__java_lang_String = function(csrf, callback) {
    if (importState === "VALIDATING" || importState.indexOf("UPLOADING") === 0) { callback.complete(); return; }
    importState = "CHOOSING";
    var session = sessionGeneration, picker = document.createElement("input");
    picker.type = "file"; picker.accept = ".mp3,audio/mpeg";
    picker.addEventListener("cancel", function() { importState = "CANCELLED"; });
    picker.addEventListener("change", function() {
        if (session !== sessionGeneration) return;
        var file = picker.files[0];
        if (!file) { importState = "CANCELLED"; return; }
        if (!file.size || file.size > 250 * 1024 * 1024) { importState = "ERROR:Choose a non-empty MP3 up to 250 MiB."; return; }
        function send(refresh) {
            token(refresh).then(function(t) {
                if (session !== sessionGeneration) return;
                var data = new FormData(); data.append("file", file);
                var xhr = new XMLHttpRequest(); upload = xhr;
                xhr.open("POST", "/api/library");
                xhr.setRequestHeader("X-Storybook-Token", csrf);
                xhr.setRequestHeader("Authorization", "Bearer " + t);
                xhr.timeout = 120000;
                xhr.upload.onprogress = function(e) {
                    if (session !== sessionGeneration) return;
                    importState = e.lengthComputable && e.loaded < e.total
                        ? "UPLOADING" + Math.round(100 * e.loaded / e.total) : "VALIDATING";
                };
                xhr.onload = function() {
                    if (session !== sessionGeneration) return;
                    upload = null;
                    if (xhr.status === 401 && !refresh) { send(true); return; }
                    if (xhr.status === 401) { importState = "AUTH_EXPIRED"; return; }
                    if (xhr.status >= 200 && xhr.status < 300) importState = "COMPLETE";
                    else {
                        try { importState = "ERROR:" + (JSON.parse(xhr.responseText).error || "MP3 import failed."); }
                        catch (e) { importState = "ERROR:MP3 import failed (" + xhr.status + ")."; }
                    }
                };
                xhr.onerror = function() { if (session === sessionGeneration) { upload = null; importState = "ERROR:Cannot reach the local backend."; } };
                xhr.ontimeout = function() { if (session === sessionGeneration) { upload = null; importState = "ERROR:Import timed out. Refresh the library before trying again."; } };
                importState = "UPLOADING0"; xhr.send(data);
            }).catch(function(e) { if (session === sessionGeneration) importState = "AUTH_EXPIRED"; });
        }
        send(false);
    });
    picker.click(); callback.complete();
};
o.stopAudio_ = function(callback) { clearAudio(); callback.complete(); };
o.audioStatus_ = function(callback) {
    var state = audioState;
    if (state.indexOf("ERROR:") === 0) audioState = "";
    callback.complete(state);
};
o.importStatus_ = function(callback) { callback.complete(importState); };
o.play__java_lang_String = function(path, callback) {
    clearAudio();
    var current = generation;
    audioFetch = new AbortController();
    audioState = "LOADING";
    authorizedFetch(path, false, audioFetch.signal).then(function(r) { return r.blob(); }).then(function(blob) {
        if (current !== generation) return;
        audioUrl = URL.createObjectURL(blob);
        audio = new Audio(audioUrl);
        audio.onerror = function() { if (current === generation) audioState = "ERROR:Could not play this saved MP3."; };
        audio.onended = function() { if (current === generation) audioState = "ENDED"; };
        return audio.play().then(function() { if (current === generation) audioState = "PLAYING"; });
    }).catch(function(e) {
        if (current === generation) audioState = e.message === "AUTH_EXPIRED"
            ? "AUTH_EXPIRED" : "ERROR:Could not play this saved MP3.";
    });
    callback.complete();
};
o.isSupported_ = function(callback) { callback.complete(true); };
exports.dev_teggr_storybook_BrowserTools = o;
})(cn1_get_native_interfaces());
