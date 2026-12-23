// Exercise the two injected WebView scripts with controlled DOM events in Node.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const screen = readFileSync(new URL('../feature/browser/src/main/java/com/shslabs/shstube/feature/browser/BrowserScreen.kt', import.meta.url), 'utf8');
const script = name => screen.split(`private const val ${name} = """`)[1].split('"""')[0];
const listeners = new Map();
function listen(name, callback) {
    if (!listeners.has(name)) listeners.set(name, []);
    listeners.get(name).push(callback);
}
function fire(name, target) {
    let stopped = false;
    for (const listener of listeners.get(name)) {
        listener({ target, stopImmediatePropagation() { stopped = true; } });
        if (stopped) break;
    }
    return stopped;
}
class Document {
    get hidden() { return true; }
    get visibilityState() { return 'hidden'; }
    hasFocus() { return false; }
    addEventListener = listen;
    querySelector() { return null; }
    querySelectorAll() { return [video]; }
}
let enabled = true;
const video = {
    tagName: 'VIDEO', currentSrc: 'blob:https://m.youtube.com/example', currentTime: 12.5, duration: 180,
    paused: false, ended: false, isConnected: true, muted: false,
    getBoundingClientRect() { return {width: 360}; }, querySelectorAll() { return []; },
    pause() { this.paused = true; fire('pause', this); },
};
const reports = [];
const document = new Document();
const ctx = vm.createContext({ Document, document, innerWidth: 360, addEventListener: listen,
    navigator: { userActivation: { isActive: true } }, setInterval() {},
    QtPlayback: { enabled: () => enabled }, QtSniffer: { report: text => reports.push(JSON.parse(text)) } });
ctx.window = ctx.top = ctx;
vm.runInContext(script('BACKGROUND_PLAY_JS'), ctx);
vm.runInContext(script('SNIFF_JS'), ctx);
fire('play', video);
const report = reports.at(-1);
assert.ok(report.top && report.v[0].u && report.v[0].p);
assert.equal(report.v[0].t, 12.5);
assert.deepEqual(report.v[0].s, [video.currentSrc]);
assert.equal(document.visibilityState, 'visible');
assert.ok(!document.hidden && document.hasFocus());
assert.ok(fire('visibilitychange', document));
assert.equal(video.paused, false);
ctx.__qtPauseMedia();
assert.equal(reports.at(-1).v[0].p, false);
enabled = false;
video.paused = false;
assert.equal(document.visibilityState, 'hidden');
assert.ok(document.hidden && !document.hasFocus());
assert.equal(fire('visibilitychange', document), false);
assert.ok(video.paused);
console.log('Playback report, visibility policy, handoff pause and disabled background checks passed');
