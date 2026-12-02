const {test} = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const http = require("node:http");
const source = fs.readFileSync("src/main/javascript/dev_teggr_storybook_BrowserTools.js", "utf8");

function harness(options = {}) {
    const calls = {fetch: [], tokens: [], history: [], login: [], logout: [], requests: [], revoked: []};
    let picker, instance;
    class Client {
        constructor(config) { calls.config = config; instance = this; }
        async checkSession() { calls.checked = true; }
        async isAuthenticated() { return options.authenticated !== false; }
        async handleRedirectCallback() {
            calls.callback = true;
            if (options.callbackError) throw Error("bad state");
            return {appState: {returnTo: options.returnTo || "/library"}};
        }
        async loginWithRedirect(args) { calls.login.push(args); }
        async logout(args) {
            calls.logout.push(args);
            if (options.logoutError && calls.logout.length === 1) throw Error("redirect failed");
        }
        async getTokenSilently(args) {
            calls.tokens.push(args);
            return options.getToken ? options.getToken(args) : "access-token";
        }
    }
    class Xhr {
        constructor() { this.upload = {}; this.headers = {}; calls.requests.push(this); }
        open(method, url) { this.method = method; this.url = url; }
        setRequestHeader(k, v) { this.headers[k] = v; }
        send(data) { this.data = data; }
        abort() { this.aborted = true; }
    }
    const interfaces = {};
    const window = {
        location: {origin: "https://example.test", pathname: "/", search: options.search || "", hash: ""},
        history: {replaceState: (...args) => calls.history.push(args)},
        auth0: {Auth0Client: Client}
    };
    const URLClass = class extends URL {};
    URLClass.createObjectURL = () => "blob:local";
    URLClass.revokeObjectURL = url => calls.revoked.push(url);
    const context = {
        window, URL: URLClass, URLSearchParams, AbortController, XMLHttpRequest: Xhr,
        FormData: class { append(k, v) { this[k] = v; } },
        Audio: class { constructor(src) { this.src = src; calls.audio = this; } play() { return Promise.resolve(); } pause() {} },
        document: {title: "Storybook", createElement: tag => {
            if (tag !== "input") throw Error("unexpected element");
            picker = {listeners: {}, files: [], addEventListener(name, fn) { this.listeners[name] = fn; }, click() {}};
            return picker;
        }},
        fetch: async (url, init) => {
            calls.fetch.push({url, init});
            if (url === "/api/auth/config") return {ok: true, json: async () => ({domain: "tenant.example", clientId: "spa", audience: "api"})};
            return options.fetch ? options.fetch(url, init) : {ok: true, status: 200, blob: async () => ({})};
        },
        cn1_get_native_interfaces: () => interfaces
    };
    vm.runInNewContext(source, context);
    const bridge = interfaces.dev_teggr_storybook_BrowserTools;
    const invoke = (name, ...args) => new Promise(resolve => bridge[name](...args, {complete: resolve, error: e => { throw e; }}));
    return {calls, invoke, picker: () => picker, client: () => instance};
}

test("initialization configures public PKCE client and handles callback safely", async () => {
    const h = harness({search: "?code=abc&state=state", returnTo: "//evil.test/path"});
    assert.equal(await h.invoke("initializeAuth_"), "AUTHENTICATED");
    assert.equal(h.calls.config.cacheLocation, "memory");
    assert.equal(h.calls.config.authorizationParams.audience, "api");
    assert.equal(h.calls.config.authorizationParams.redirect_uri, "https://example.test");
    assert.equal(h.calls.callback, true);
    assert.equal(h.calls.history[0][2], "/");
    assert.equal(await h.invoke("accessToken__boolean", false), "access-token");
    assert.equal(await h.invoke("accessToken__boolean", true), "access-token");
    assert.equal(h.calls.tokens[1].cacheMode, "off");
});

test("failed callback is scrubbed and login/logout use same-origin return URI", async () => {
    const h = harness({search: "?code=abc&state=bad", callbackError: true});
    assert.match(await h.invoke("initializeAuth_"), /^ERROR:/);
    assert.equal(h.calls.history[0][2], "/");
    assert.match(await h.invoke("accessToken__boolean", false), /^ERROR:/);
    assert.match(await h.invoke("login_"), /^ERROR:/);
    const signedIn = harness();
    await signedIn.invoke("initializeAuth_");
    await signedIn.invoke("login_");
    assert.equal(signedIn.calls.login[0].appState.returnTo, "/");
    await signedIn.invoke("logout_");
    assert.equal(signedIn.calls.logout[0].logoutParams.returnTo, "https://example.test");
});

test("media fetch sends bearer header, retries 401 with renewal, and revokes blob URL", async () => {
    let count = 0;
    const h = harness({fetch: async () => ++count === 1 ? {status: 401} : {status: 200, ok: true, blob: async () => ({})}});
    await h.invoke("initializeAuth_");
    await h.invoke("play__java_lang_String", "/api/audio/1");
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.calls.fetch[1].init.headers.Authorization, "Bearer " + "access-token");
    assert.equal(h.calls.fetch[2].url, "https://example.test/api/audio/1");
    assert.equal(h.calls.tokens[1].cacheMode, "off");
    assert.equal(h.calls.audio.src, "blob:local");
    await h.invoke("stopAudio_");
    assert.deepEqual(h.calls.revoked, ["blob:local"]);
});

test("upload includes CSRF and bearer headers and does not send tokens in URL", async () => {
    const h = harness();
    await h.invoke("initializeAuth_");
    await h.invoke("chooseMp3__java_lang_String", "csrf-token");
    const picker = h.picker();
    picker.files = [{size: 123}];
    picker.listeners.change();
    await new Promise(resolve => setImmediate(resolve));
    const request = h.calls.requests[0];
    assert.equal(request.url, "/api/library");
    assert.equal(request.headers.Authorization, "Bearer " + "access-token");
    assert.equal(request.headers["X-Storybook-Token"], "csrf-token");
    await h.invoke("logout_");
    assert.equal(request.aborted, true);
});

test("external media URLs are rejected without sending bearer tokens", async () => {
    const h = harness();
    await h.invoke("initializeAuth_");
    await h.invoke("play__java_lang_String", "https://evil.test/api/audio");
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.calls.fetch.length, 1);
    assert.match(await h.invoke("audioStatus_"), /^ERROR:/);
});

test("logout failure retries SDK local logout and makes token unavailable", async () => {
    const h = harness({logoutError: true});
    await h.invoke("initializeAuth_");
    assert.match(await h.invoke("logout_"), /^ERROR:/);
    assert.equal(h.calls.logout[1].openUrl, false);
    assert.match(await h.invoke("accessToken__boolean", false), /^ERROR:/);
});

test("a token arriving after logout is never delivered", async () => {
    let resolveToken;
    const h = harness({getToken: () => new Promise(resolve => { resolveToken = resolve; })});
    await h.invoke("initializeAuth_");
    const pending = h.invoke("accessToken__boolean", false);
    await h.invoke("logout_");
    resolveToken("old-token");
    assert.match(await pending, /^ERROR:/);
});

for (const action of ["stopAudio_", "cancelOperations_", "logout_", "replace"]) {
    test(`${action} aborts the in-flight audio response body`, async () => {
        const h = harness({fetch: async (url, init) => ({
            ok: true, status: 200,
            blob: () => new Promise((resolve, reject) => {
                if (init.signal.aborted) reject(new Error("aborted"));
                else init.signal.addEventListener("abort", () => reject(new Error("aborted")));
            })
        })});
        await h.invoke("initializeAuth_");
        await h.invoke("play__java_lang_String", "/api/audio/1");
        await new Promise(resolve => setImmediate(resolve));
        const first = h.calls.fetch[1];
        assert.equal(first.init.signal.aborted, false);
        if (action === "replace") await h.invoke("play__java_lang_String", "/api/audio/2");
        else await h.invoke(action);
        assert.equal(first.init.signal.aborted, true);
        await new Promise(resolve => setImmediate(resolve));
        assert.equal(h.calls.audio, undefined);
        assert.equal(await h.invoke("audioStatus_"), action === "replace" ? "LOADING" : "");
        if (action === "replace") {
            assert.equal(h.calls.fetch[2].init.signal.aborted, false);
            await h.invoke("stopAudio_");
            assert.equal(h.calls.fetch[2].init.signal.aborted, true);
        }
    });
}

test("stopping while token acquisition is pending prevents a later request", async () => {
    let resolveToken;
    const h = harness({getToken: () => new Promise(resolve => { resolveToken = resolve; })});
    await h.invoke("initializeAuth_");
    await h.invoke("play__java_lang_String", "/api/audio/1");
    await h.invoke("stopAudio_");
    resolveToken("old-token");
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.calls.fetch.length, 1);
    assert.equal(await h.invoke("audioStatus_"), "");
});

test("stopping while a 401 retry token is pending prevents the retry", async () => {
    let resolveRefresh;
    const h = harness({
        getToken: args => args && args.cacheMode === "off"
            ? new Promise(resolve => { resolveRefresh = resolve; }) : "access-token",
        fetch: async () => ({status: 401})
    });
    await h.invoke("initializeAuth_");
    await h.invoke("play__java_lang_String", "/api/audio/1");
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.calls.tokens.length, 2);
    const signal = h.calls.fetch[1].init.signal;
    await h.invoke("stopAudio_");
    resolveRefresh("new-token");
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(signal.aborted, true);
    assert.equal(h.calls.fetch.length, 2);
    assert.equal(await h.invoke("audioStatus_"), "");
});

test("stopping aborts an actual HTTP response stream", async () => {
    let responseClosed, responseStarted;
    const closed = new Promise(resolve => { responseClosed = resolve; });
    const started = new Promise(resolve => { responseStarted = resolve; });
    const server = http.createServer((request, response) => {
        response.writeHead(200, {"Content-Type": "audio/mpeg"});
        response.write("audio");
        response.on("close", responseClosed);
        responseStarted();
    });
    await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
    try {
        const h = harness({fetch: (url, init) => fetch(`http://127.0.0.1:${server.address().port}/audio`, init)});
        await h.invoke("initializeAuth_");
        await h.invoke("play__java_lang_String", "/api/audio/1");
        await started;
        await h.invoke("stopAudio_");
        await Promise.race([
            closed,
            new Promise((resolve, reject) => {
                const timer = setTimeout(() => reject(new Error("response was not aborted")), 3000);
                closed.then(() => clearTimeout(timer));
            })
        ]);
        assert.equal(await h.invoke("audioStatus_"), "");
    } finally {
        server.closeAllConnections();
        await new Promise(resolve => server.close(resolve));
    }
});
