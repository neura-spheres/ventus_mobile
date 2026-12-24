import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import vm from "node:vm";

const pageLook = readFileSync(new URL("../src/main/assets/ardia-browser/page-look.js", import.meta.url), "utf8");
const withClearance = dp => `${pageLook}(${dp})`;

test("fixed buttons at and between the original bottom probes reserve toolbar space", () => {
  const body = { innerText: "Checkout", dataset: {}, boxShadow: "none" };
  const cases = [[400, 128], [400, 228], [390, 173], [768, 300], [1440, 117], [390, 281, 1], [440, 0]];
  for (const [width, left, buttonWidth = 44] of cases) {
    const right = left + buttonWidth;
    const button = {
      parentElement: body, position: "fixed", matches: selector => selector.includes("button"),
      getBoundingClientRect: () => ({ top: 740, bottom: 784, height: 44, width: buttonWidth, left, right }),
    };
    const document = {
      body, documentElement: { scrollHeight: 1800 }, querySelectorAll: () => [],
      getElementById: () => null,
      elementsFromPoint: (x, y) => x >= left && x < right && y >= 740 && y < 784 ? [button, body] : [body],
    };
    const window = { innerWidth: width, innerHeight: 800 };
    const result = JSON.parse(vm.runInNewContext(withClearance(0), { window, document, getComputedStyle: node => node }));
    assert.equal(result.bottomBar, true, `width=${width}, left=${left}`);
  }
});

test("what stays at the bottom is found by what holds it, not by how the site builds it", () => {
  const box = (top, bottom, more = {}) => ({
    childNodes: [], matches: () => false,
    getBoundingClientRect: () => ({ top, bottom, height: bottom - top, width: 400, left: 0, right: 400 }), ...more,
  });
  const bottomBar = (chain, scrollHeight) => {
    const root = { scrollHeight, overflowY: "visible" };
    const body = box(0, scrollHeight, { innerText: "Page", dataset: {}, boxShadow: "none", overflowY: "visible" });
    const all = [...chain, body];
    all.forEach((el, i) => { el.parentElement = all[i + 1] ?? null; });
    const document = { body, documentElement: root, querySelectorAll: () => [], getElementById: () => null, elementsFromPoint: (x, y) => all.filter(el => el.pointerEvents !== "none" && y >= el.getBoundingClientRect().top && y < el.getBoundingClientRect().bottom) };
    const window = { innerWidth: 400, innerHeight: 800 };
    return JSON.parse(vm.runInNewContext(withClearance(0), { window, document, getComputedStyle: node => node })).bottomBar;
  };
  const link = more => box(750, 790, { matches: selector => selector.startsWith("a,") || selector.includes(",a,"), ...more });
  const deep = Array.from({ length: 20 }, () => box(740, 800));
  const cover = more => box(0, 800, { position: "fixed", ...more });
  assert.equal(bottomBar([link(), ...deep, cover({ pointerEvents: "none" })], 5000), true, "a bar deep inside a clear layer over the whole page");
  assert.equal(bottomBar([cover()], 5000), false, "a layer with nothing at the bottom");
  assert.equal(bottomBar([link({ position: "sticky", bottom: "0px" })], 5000), true, "a sticky bar");
  assert.equal(bottomBar([link({ position: "sticky", bottom: "0px" }), box(400, 800, { overflowY: "auto", scrollHeight: 900, clientHeight: 400 })], 5000), false, "a sticky row in a list that scrolls away with the page");
  assert.equal(bottomBar([link()], 5000), false, "a link that scrolls with the page");
  assert.equal(bottomBar([link()], 800), true, "a link in a page that can't scroll");
});

test("the color at the top of the page is the one the site shows there", () => {
  const topColor = (...chain) => {
    const scrollTop = chain[0]?.scrolledPast ? 900 : 0;
    const body = { innerText: "Page", dataset: {}, boxShadow: "none", backgroundColor: "rgb(250, 250, 250)", getBoundingClientRect: () => ({ top: 0, bottom: 800, height: 800, width: 400, left: 0, right: 400 }), matches: () => false, childNodes: [] };
    const all = [...chain, body];
    const document = { body, documentElement: { scrollHeight: 5000, scrollTop }, querySelectorAll: () => [], getElementById: () => null, elementsFromPoint: (x, y) => (y < 60 ? all : [body]) };
    return JSON.parse(vm.runInNewContext(withClearance(0), { window: { innerWidth: 400, innerHeight: 800 }, document, getComputedStyle: node => node })).topColor;
  };
  assert.equal(topColor({ backgroundColor: "rgba(0, 0, 0, 0)" }, { backgroundColor: "rgb(234, 236, 240)" }), "rgb(234, 236, 240)", "the header under a clear layer");
  assert.equal(topColor({ backgroundColor: "rgba(0, 0, 0, 0.5)" }), "rgb(125, 125, 125)", "a see-through header over the page");
  assert.equal(topColor({ tagName: "IMG" }), null, "a picture");
  assert.equal(topColor({ scrolledPast: true, backgroundColor: "rgb(255, 240, 180)" }), "rgb(250, 250, 250)", "a note that scrolls by");
  assert.equal(topColor({ scrolledPast: true, position: "sticky", backgroundColor: "rgb(20, 20, 20)" }), "rgb(20, 20, 20)", "a header that stays");
  assert.equal(topColor(), "rgb(250, 250, 250)", "a page without a header");
});

test("a header that changes its color is reported", () => {
  let changed;
  const watched = [];
  const posted = [];
  class MutationObserver {
    constructor(run) { changed = run; }
    observe(node) { watched.push(node); }
    disconnect() {}
  }
  const rect = (top, bottom) => () => ({ top, bottom, height: bottom - top, width: 400, left: 0, right: 400 });
  const header = { position: "sticky", backgroundColor: "rgb(255, 255, 255)", getBoundingClientRect: rect(0, 56), matches: () => false, childNodes: [] };
  const body = { innerText: "Page", dataset: {}, boxShadow: "none", backgroundColor: "rgb(255, 255, 255)", getBoundingClientRect: rect(0, 800), matches: () => false, childNodes: [] };
  const document = { body, documentElement: { scrollHeight: 5000, scrollTop: 0 }, querySelectorAll: () => [], getElementById: () => null, elementsFromPoint: (x, y) => (y < 60 ? [header, body] : [body]), addEventListener() {}, removeEventListener() {} };
  const window = { innerWidth: 400, innerHeight: 800, MutationObserver, ardiaPage: { postMessage: it => posted.push(it) }, setTimeout: run => { run(); return 0; }, clearTimeout() {}, addEventListener() {}, removeEventListener() {} };
  vm.runInNewContext(withClearance(0), { window, document, MutationObserver, getComputedStyle: node => node });
  assert.ok(watched.includes(document.documentElement), "sites switch their theme on the root");
  changed();
  assert.deepEqual(posted, []);
  header.backgroundColor = "rgb(20, 20, 20)";
  changed();
  assert.deepEqual(posted, ["bottomControlsChanged"]);
});
