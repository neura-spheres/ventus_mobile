// Device Posture API (https://www.w3.org/TR/device-posture/), which WebView leaves switched off.
// Gives pages navigator.devicePosture with its change event, and the device-posture media feature in CSS and matchMedia.
(() => {
  'use strict';
  const engine = window.matchMedia;
  if (window.__ventusPosture || typeof engine !== 'function' || typeof WeakRef !== 'function' || engine.call(window, '(device-posture)').matches) return;
  Object.defineProperty(window, '__ventusPosture', { value: true });

  const MESSAGE = 'devicePosture';
  let folded = false;

  // WebView never matches the feature, so a query is answered by a width that is always or never true.
  // The number says what the query asked for, which lets the same rule be turned over at the next fold.
  const FOLDED = 970711;
  const CONTINUOUS = 970712;
  const feature = /\(\s*device-posture\s*(?::\s*(continuous|folded)\s*)?\)/gi;
  const answer = /\(min-width:\s*-?(970711|970712)px\)/g;
  const concerns = (text) => /device-posture/i.test(text) || text.includes('97071');
  const answered = (wanted, state) => `(min-width: ${(wanted === FOLDED) === state ? '-' : ''}${wanted}px)`;
  const settled = (query, state) => query
    .replace(feature, (_, value) => (value ? answered(value.toLowerCase() === 'folded' ? FOLDED : CONTINUOUS, state) : '(min-width: 0px)'))
    .replace(answer, (_, wanted) => answered(Number(wanted), state));

  const after = (owner, name, then) => {
    const original = owner && owner.prototype[name];
    if (typeof original !== 'function') return;
    owner.prototype[name] = new Proxy(original, {
      apply(target, self, args) {
        const result = Reflect.apply(target, self, args);
        try { then(self, args, result); } catch { /* The page's own call has already worked. */ }
        return result;
      },
    });
  };

  // Style sheets. One from another site that doesn't share its rules can't be read, and stays as it is.
  const adapt = (media) => {
    const text = media && media.mediaText;
    if (!text || !concerns(text)) return;
    const next = settled(text, folded);
    if (next !== text) media.mediaText = next;
  };
  const adaptRules = (holder) => {
    let rules;
    try { rules = holder.cssRules; } catch { return; }
    if (!rules) return;
    for (let at = 0; at < rules.length; at++) {
      const rule = rules[at];
      if (rule.media) adapt(rule.media);
      if (rule.styleSheet) adaptRules(rule.styleSheet);
      else if (rule.cssRules && rule.cssRules.length) adaptRules(rule);
    }
  };
  const adaptSheet = (sheet) => {
    if (!sheet) return;
    adapt(sheet.media);
    adaptRules(sheet);
  };
  const shadows = new Set();
  const watch = (root) => root.addEventListener('load', (event) => {
    if (event.target && event.target.sheet) adaptSheet(event.target.sheet);
  }, true);
  watch(document);
  after(window.Element, 'attachShadow', (_, __, root) => {
    watch(root);
    shadows.add(new WeakRef(root));
  });
  const adaptAll = () => {
    const roots = [document];
    for (const kept of shadows) {
      const root = kept.deref();
      if (root) roots.push(root);
      else shadows.delete(kept);
    }
    for (const root of roots) {
      for (const sheet of root.styleSheets) adaptSheet(sheet);
      for (const sheet of root.adoptedStyleSheets || []) adaptSheet(sheet);
    }
  };
  const written = (self, args) => { if (concerns(String(args[0]))) adaptRules(self); };
  after(window.CSSStyleSheet, 'insertRule', written);
  after(window.CSSGroupingRule, 'insertRule', written);
  after(window.CSSStyleSheet, 'replaceSync', written);
  after(window.CSSStyleSheet, 'replace', (self, args, done) => { done.then(() => written(self, args), () => {}); });

  // matchMedia. Lists for the same query share what they listen to.
  const queries = new Map();
  const settle = (query) => {
    const matches = query.matches();
    if (matches === query.last) return;
    query.last = matches;
    for (const kept of query.lists) {
      const list = kept.deref();
      if (list) list.dispatchEvent(new MediaQueryListEvent('change', { media: query.media, matches }));
      else query.lists.delete(kept);
    }
  };
  const queryFor = (text) => {
    let query = queries.get(text);
    if (query) return query;
    const states = [false, true].map((state) => engine.call(window, settled(text, state)));
    query = { matches: () => states[folded ? 1 : 0].matches, media: engine.call(window, text).media, lists: new Set() };
    query.last = query.matches();
    for (const state of states) state.addEventListener('change', () => settle(query));
    queries.set(text, query);
    return query;
  };
  window.matchMedia = new Proxy(engine, {
    apply(target, self, args) {
      const text = args[0];
      if (typeof text !== 'string' || !/device-posture/i.test(text)) return Reflect.apply(target, self, args);
      const query = queryFor(text);
      const list = Reflect.apply(target, self, ['not all']);
      Object.defineProperties(list, { matches: { get: query.matches, enumerable: true }, media: { value: query.media, enumerable: true } });
      if (query.lists.size > 50) for (const kept of query.lists) if (!kept.deref()) query.lists.delete(kept);
      query.lists.add(new WeakRef(list));
      return list;
    },
  });

  // navigator.devicePosture, on secure pages only.
  let posture = null;
  if (window.isSecureContext) {
    let handler = null;
    class DevicePosture extends EventTarget {
      constructor() { throw new TypeError('Illegal constructor'); }
      get type() { return folded ? 'folded' : 'continuous'; }
      get onchange() { return handler; }
      set onchange(next) { handler = typeof next === 'function' ? next : null; }
    }
    for (const name of ['type', 'onchange']) Object.defineProperty(DevicePosture.prototype, name, { enumerable: true });
    Object.defineProperty(DevicePosture.prototype, Symbol.toStringTag, { value: 'DevicePosture', configurable: true });
    posture = Reflect.construct(EventTarget, [], DevicePosture);
    posture.addEventListener('change', (event) => { if (handler) handler.call(posture, event); });
    Object.defineProperty(window, 'DevicePosture', { value: DevicePosture, writable: true, configurable: true });
    const holder = { get devicePosture() { return posture; } };
    Object.defineProperty(Navigator.prototype, 'devicePosture', { get: Object.getOwnPropertyDescriptor(holder, 'devicePosture').get, enumerable: true, configurable: true });
  }

  // A page out of sight hears about a fold once it is seen again.
  let latest = false;
  const apply = () => {
    if (latest === folded || document.visibilityState === 'hidden') return;
    folded = latest;
    adaptAll();
    for (const query of queries.values()) settle(query);
    if (posture) posture.dispatchEvent(new Event('change', { bubbles: true }));
  };
  document.addEventListener('visibilitychange', apply);
  const bridge = window.ardiaPage;
  if (!bridge) return;
  bridge.addEventListener('message', (event) => {
    if (typeof event.data !== 'string' || !event.data.startsWith(`${MESSAGE}:`)) return;
    latest = event.data === `${MESSAGE}:folded`;
    apply();
  });
  bridge.postMessage(MESSAGE);
  window.addEventListener('pageshow', (event) => { if (event.persisted) bridge.postMessage(MESSAGE); });
})();
