(function(exports){

var o = {};
var importState = "IDLE";
var audio = null;
var audioState = "";

    o.origin_ = function(callback) {
        callback.complete(window.location.origin);
    };

    o.redirectToLogin_ = function(callback) {
        window.location.assign("/login");
        callback.complete();
    };

    o.signOut_ = function(callback) {
        window.location.assign("/logout");
        callback.complete();
    };

    o.chooseMp3__java_lang_String = function(param1, callback) {
        if (importState === "VALIDATING" || importState.indexOf("UPLOADING") === 0) {
            callback.error(new Error("An import is already running"));
            return;
        }
        importState = "CHOOSING";
        var picker = document.createElement("input");
        picker.type = "file";
        picker.accept = ".mp3,audio/mpeg";
        picker.addEventListener("cancel", function() { importState = "CANCELLED"; });
        picker.addEventListener("change", function() {
            var file = picker.files[0];
            if (!file) { importState = "CANCELLED"; return; }
            if (file.size === 0 || file.size > 250 * 1024 * 1024) {
                importState = "ERROR:Choose a non-empty MP3 up to 250 MiB.";
                return;
            }
            var data = new FormData();
            data.append("file", file);
            var xhr = new XMLHttpRequest();
            xhr.open("POST", "/api/library");
            xhr.setRequestHeader("X-CSRF-TOKEN", param1);
            xhr.timeout = 120000;
            xhr.upload.onprogress = function(e) {
                importState = e.lengthComputable && e.loaded < e.total
                    ? "UPLOADING" + Math.round(100 * e.loaded / e.total) : "VALIDATING";
            };
            xhr.onload = function() {
                if (xhr.status >= 200 && xhr.status < 300) importState = "COMPLETE";
                else if (xhr.status === 403) importState = "ERROR:Request rejected. Reload the page and try again.";
                else {
                    try { importState = "ERROR:" + JSON.parse(xhr.responseText).error; }
                    catch (e) { importState = "ERROR:MP3 import failed (" + xhr.status + ")."; }
                    if (xhr.status === 401) window.location.assign("/login");
                }
            };
            xhr.onerror = function() { importState = "ERROR:Cannot reach the local backend."; };
            xhr.ontimeout = function() { importState = "ERROR:Import timed out. Refresh the library before trying again."; };
            importState = "UPLOADING0";
            xhr.send(data);
        });
        picker.click();
        callback.complete();
    };

    o.stopAudio_ = function(callback) {
        if (audio) { audio.pause(); audio.src = ""; audio = null; }
        audioState = "";
        callback.complete();
    };

    o.audioStatus_ = function(callback) {
        var state = audioState;
        if (state.indexOf("ERROR:") === 0) audioState = "";
        callback.complete(state);
    };

    o.importStatus_ = function(callback) {
        callback.complete(importState);
    };

    o.play__java_lang_String = function(param1, callback) {
        if (audio) audio.pause();
        audio = new Audio(param1);
        audioState = "PLAYING";
        audio.onerror = function() { audioState = "ERROR:Could not play this saved MP3."; };
        audio.onended = function() { audioState = "ENDED"; };
        audio.play().catch(function(e) { audioState = "ERROR:Playback was blocked: " + e.message; });
        callback.complete();
    };

    o.isSupported_ = function(callback) {
        callback.complete(true);
    };

exports.dev_teggr_storybook_BrowserTools= o;

})(cn1_get_native_interfaces());
