import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const source = readFileSync(new URL('../src/main/java/com/ardia/browser/TouchScrollers.kt', import.meta.url), 'utf8');
const script = source.split('val script: String = """')[1].split('"""')[0].replaceAll('$MESSAGE_PREFIX', 'touchScroller:').replaceAll('$INNER_SCROLL_PREFIX', 'innerScroll:');

const node = (style = {}, sizes = {}) => ({
  nodeType: 1, scrollTop: 0, scrollLeft: 0, scrollHeight: 800, clientHeight: 800, scrollWidth: 400, clientWidth: 400, ...sizes,
  style: { touchAction: 'auto', overflowX: 'visible', overflowY: 'visible', overscrollBehaviorY: 'auto', display: 'block', flexDirection: 'row', direction: 'ltr', transform: 'none', ...style },
});

/** Drags down on [touched] and tells whether the page keeps the drag for itself. */
async function keeps(touched, { root = {}, rootSizes = {}, framed = false, prevents = false } = {}) {
  const html = node(root, rootSizes);
  const body = Object.assign(node(), { parentElement: html });
  touched.parentElement = body;
  const listeners = {};
  const messages = [];
  const window = { addEventListener: (type, listener) => { listeners[type] = listener; } };
  window.top = framed ? {} : window;
  vm.runInNewContext(script, {
    window, setTimeout, DOMMatrixReadOnly: class { constructor(matrix) { this.d = Number(matrix.split(',')[3]); } }, getComputedStyle: (at) => at.style, ardiaPage: { postMessage: (message) => messages.push(message) },
    document: { scrollingElement: html, documentElement: html, body, addEventListener() {} },
  });
  const event = () => ({ touches: [{}], composedPath: () => [touched], defaultPrevented: false });
  listeners.touchstart(event());
  const move = event();
  listeners.touchmove(move);
  move.defaultPrevented = prevents;
  listeners.touchmove(event());
  await new Promise((resolve) => setTimeout(resolve, 5));
  assert.equal(messages.length, 2, 'one report for the touch and one for the drag');
  assert.match(messages[0], /^touchScroller:[01]{3}0$/);
  assert.match(messages[1], /^touchScroller:[01]{3}1$/);
  return messages[1].at(-2) === '1';
}

const tall = { scrollHeight: 3000 };
const flipped = { overflowY: 'auto', transform: 'matrix(1, 0, 0, -1, 0, 0)' };
const chat = { overflowY: 'auto', display: 'flex', flexDirection: 'column-reverse' };

test('a drag at the top of a page or list refreshes', async () => {
  assert.equal(await keeps(node()), false);
  assert.equal(await keeps(node({ overflowY: 'auto' }, tall)), false);
  assert.equal(await keeps(node({ touchAction: 'pan-y' })), false);
  assert.equal(await keeps(node(chat, { ...tall, scrollTop: -2200 })), false);
  assert.equal(await keeps(node(flipped, { ...tall, scrollTop: 2200 })), false);
});

test('a drag that scrolls something stays with the page', async () => {
  assert.equal(await keeps(node({ overflowY: 'auto' }, { ...tall, scrollTop: 500 })), true);
  assert.equal(await keeps(node(chat, tall)), true, 'a chat starts at its end with a scrollTop of 0');
  assert.equal(await keeps(node(flipped, tall)), true, 'a chat that is turned upside down');
  assert.equal(await keeps(node(), { framed: true, rootSizes: { ...tall, scrollTop: 400 } }), true, 'an embedded page');
});

test('a page that moves something itself or turns pull to refresh off keeps the drag', async () => {
  assert.equal(await keeps(node(), { prevents: true }), true);
  assert.equal(await keeps(node({ touchAction: 'none' })), true);
  assert.equal(await keeps(node({ overflowY: 'auto', overscrollBehaviorY: 'contain' }, tall)), true);
  assert.equal(await keeps(node(), { root: { overscrollBehaviorY: 'none' } }), true);
});
