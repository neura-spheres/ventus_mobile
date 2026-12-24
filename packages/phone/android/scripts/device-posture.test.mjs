import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const script = readFileSync(new URL('../src/main/assets/ardia-browser/device-posture.js', import.meta.url), 'utf8');

/** Just enough of a page: widths decide queries, and an unknown feature never matches. */
function page({ secure = true, supported = false } = {}) {
  const matches = (query) => {
    const width = /^\(min-width: (-?\d+)px\)$/.exec(query);
    return width ? Number(width[1]) <= 400 : supported && query === '(device-posture)';
  };
  class Element { attachShadow() { return new Root(); } }
  class CSSGroupingRule {}
  class CSSStyleSheet { cssRules = []; insertRule(media) { this.cssRules.push({ media: { mediaText: media } }); return 0; } replaceSync() {} async replace() {} }
  class Root extends EventTarget { styleSheets = []; adoptedStyleSheets = []; visibilityState = 'visible'; }
  class MediaQueryListEvent extends Event { constructor(type, init) { super(type); this.matches = init.matches; } }
  class Navigator {}
  const document = new Root();
  const bridge = Object.assign(new EventTarget(), { asked: 0, postMessage() { this.asked++; } });
  const window = Object.assign(new EventTarget(), {
    document, Element, CSSGroupingRule, CSSStyleSheet, Navigator, MediaQueryListEvent, WeakRef, EventTarget, Event,
    isSecureContext: secure, ardiaPage: bridge, navigator: new Navigator(),
    matchMedia: (media) => { const list = new EventTarget(); list.media = media; Object.defineProperty(list, 'matches', { configurable: true, value: matches(media) }); return list; },
  });
  window.window = window;
  vm.runInNewContext(script, window);
  const tell = (posture) => bridge.dispatchEvent(Object.assign(new Event('message'), { data: `devicePosture:${posture}` }));
  return { window, document, bridge, tell, sheet: (media) => { const sheet = new CSSStyleSheet(); document.styleSheets.push(sheet); sheet.insertRule(media); return () => matches(sheet.cssRules[0].media.mediaText); } };
}

test('a fold reaches navigator, matchMedia and style sheets, and goes back', () => {
  const { window, bridge, tell, sheet } = page();
  assert.equal(bridge.asked, 1);
  const posture = window.navigator.devicePosture;
  assert.equal(posture, window.navigator.devicePosture);
  const heard = [];
  posture.onchange = () => heard.push(posture.type);
  const query = window.matchMedia('(device-posture: folded)');
  query.addEventListener('change', (event) => heard.push(event.matches));
  const folded = sheet('(device-posture: folded)');
  const flat = sheet('(Device-Posture : continuous)');
  const state = () => [posture.type, query.matches, folded(), flat()];
  assert.deepEqual(state(), ['continuous', false, false, true]);
  tell('folded');
  tell('folded');
  assert.deepEqual(state(), ['folded', true, true, false]);
  tell('continuous');
  assert.deepEqual(state(), ['continuous', false, false, true]);
  assert.deepEqual(heard, [true, 'folded', false, 'continuous']);
});

test('a hidden page hears about the fold once it is seen', () => {
  const { window, document, tell } = page();
  document.visibilityState = 'hidden';
  tell('folded');
  assert.equal(window.navigator.devicePosture.type, 'continuous');
  document.visibilityState = 'visible';
  document.dispatchEvent(new Event('visibilitychange'));
  assert.equal(window.navigator.devicePosture.type, 'folded');
});

test('it stays away from pages that are not secure and engines that have it', () => {
  assert.equal(page({ secure: false }).window.navigator.devicePosture, undefined);
  assert.equal(page({ supported: true }).bridge.asked, 0);
});
