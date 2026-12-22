// Run with Node, optionally passing a saved public YouTube watch HTML response.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const script = readFileSync(new URL('../feature/browser/src/main/java/com/shslabs/shstube/feature/browser/MobileVideoFilter.kt', import.meta.url), 'utf8').split('"""')[1];
const page = process.argv[2] && readFileSync(process.argv[2], 'utf8');
const initial = page ? JSON.parse(page.split('var ytInitialPlayerResponse = ')[1].split(';</script>')[0]) :
    { streamingData: { formats: [{itag:18}] }, captions: { tracks: ['en'] } };
assert.ok(initial.streamingData);
const source = { ...initial, playerAds: [1], adPlacements: [2], adSlots: [3] };
const url = 'https://m.youtube.com';
for (const [origin, enabled] of [[url,true],[url,false],['https://example.org',true]]) {
    class Response { constructor(url) { this.url=url; } async json() { return structuredClone(source); } }
    const ctx = vm.createContext({ location: { origin }, QtPlayback: { filterMobileVideo: () => enabled },
        document: { addEventListener() {} }, Response, ytInitialPlayerResponse: structuredClone(source) });
    ctx.top = ctx.window = ctx;
    vm.runInContext(script,ctx);
    const active = enabled && origin === url;
    const check = (value, filtered) => {
        assert.equal('adSlots' in value || 'adPlacements' in value || 'playerAds' in value, !filtered);
        assert.deepEqual(value.streamingData,source.streamingData);
        assert.deepEqual(value.captions,source.captions);
    };
    check(ctx.ytInitialPlayerResponse,active);
    ctx.ytInitialPlayerResponse = structuredClone(source);
    check(ctx.ytInitialPlayerResponse,active);
    ctx.text = JSON.stringify({playerResponse:source});
    check(structuredClone(vm.runInContext('JSON.parse(text).playerResponse',ctx)),active);
    check(await new Response(url+'/youtubei/v1/player?prettyPrint=false').json(),active);
    check(await new Response(url+'/unrelated').json(),false);
}
console.log('Mobile player response, nested JSON, fetch, site and switch checks passed');
