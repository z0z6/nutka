// Test skryptu blokera (bez zależności): node app/src/test/js/adblock.test.js app/src/main/assets/adblock.js
const vm = require('vm'); const fs = require('fs'); const assert = require('assert'); const same=(a,b)=>assert.strictEqual(JSON.stringify(a), JSON.stringify(b));
const src = fs.readFileSync(process.argv[2], 'utf8');
const ctx = vm.createContext({});
vm.runInContext('var window = this;', ctx);
vm.runInContext(src, ctx);
vm.runInContext(src, ctx); // drugie wstrzyknięcie nic nie psuje
// 1. var ytInitialPlayerResponse w HTML strony
vm.runInContext(`var ytInitialPlayerResponse = {videoDetails:{videoId:'abc'}, adPlacements:[{a:1}], playerAds:[1], adSlots:[2], streamingData:{formats:[1,2]}};`, ctx);
let r = vm.runInContext('ytInitialPlayerResponse', ctx);
assert.strictEqual(r.adPlacements, undefined); assert.strictEqual(r.playerAds, undefined); assert.strictEqual(r.adSlots, undefined);
same(r.streamingData.formats, [1,2]); assert.strictEqual(r.videoDetails.videoId, 'abc');
// 2. JSON.parse z listą filmów
const feed = {contents:{sectionListRenderer:{contents:[
  {richItemRenderer:{content:{videoRenderer:{videoId:'v1'}}}},
  {richItemRenderer:{content:{adSlotRenderer:{x:1}}}},
  {itemSectionRenderer:{contents:[{compactPromotedVideoRenderer:{}}, {videoWithContextRenderer:{videoId:'v2'}}, {searchPyvRenderer:{}}]}},
  {promotedSparklesWebRenderer:{}}, {richSectionRenderer:{content:{statementBannerRenderer:{}}}}
]}}, auxiliaryUi:{messageRenderers:{enforcementMessageViewModel:{t:'adblock'}}}, padding:'x'.repeat(300)};
const parsed = vm.runInContext('JSON.parse', ctx)(JSON.stringify(feed));
const c = parsed.contents.sectionListRenderer.contents;
assert.strictEqual(c.length, 2, JSON.stringify(c));
assert.strictEqual(c[0].richItemRenderer.content.videoRenderer.videoId, 'v1');
same(c[1].itemSectionRenderer.contents, [{videoWithContextRenderer:{videoId:'v2'}}]);
same(parsed.auxiliaryUi.messageRenderers, {});
// 3. zwykłe JSON-y bez zmian, reviver działa
const p2 = vm.runInContext('JSON.parse', ctx)('{"a":1,"adPlacements":[1]}');
same(p2, {a:1, adPlacements:[1]}); // krótki tekst – pomijany (to nie dane YouTube)
assert.strictEqual(vm.runInContext('JSON.parse', ctx)('[1,2]', (k,v)=> typeof v==='number'? v*2 : v)[1], 4);
assert.throws(() => vm.runInContext('JSON.parse("{")', ctx));
// 4. odpowiedź /youtubei/v1/player przez Response.json
vm.runInContext(`function Response(u,d){this.url=u;this.d=d} Response.prototype.json=function(){return Promise.resolve(this.d)}; window.Response=Response;`, ctx);
// skrypt już się wykonał przed zdefiniowaniem Response – uruchom w nowym kontekście
const ctx2 = vm.createContext({}); vm.runInContext('var window=this; function Response(u,d){this.url=u;this.d=d} Response.prototype.json=function(){return Promise.resolve(this.d)};', ctx2);
vm.runInContext(src, ctx2);
vm.runInContext(`new Response('https://m.youtube.com/youtubei/v1/player?key=x', {adPlacements:[1], playabilityStatus:{status:'OK'}}).json()`, ctx2)
 .then(d => { assert.strictEqual(d.adPlacements, undefined); assert.strictEqual(d.playabilityStatus.status, 'OK'); console.log('OK – wszystkie testy skryptu przeszły'); })
 .catch(e => { console.error(e); process.exit(1); });
