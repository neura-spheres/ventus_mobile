((clearanceDp) => {
  const links = [...document.querySelectorAll('link[rel~="icon"], link[rel="apple-touch-icon"], link[rel="apple-touch-icon-precomposed"], link[rel="shortcut icon"]')];
  const scored = links.filter(l => l.href).map(l => {
    const rel = (l.getAttribute('rel') || '').toLowerCase();
    const size = parseInt((l.getAttribute('sizes') || '').split('x')[0], 10) || (rel.includes('apple') ? 180 : 16);
    const svg = (l.getAttribute('type') || '').includes('svg') || l.href.endsWith('.svg');
    return { href: l.href, score: svg ? 0 : Math.abs(96 - size) };
  }).sort((a, b) => a.score - b.score);
  const resolve = (value) => {
    if (!value || !document.documentElement) return null;
    const probe = document.createElement('i');
    probe.style.color = value;
    if (!probe.style.color) return null;
    probe.style.display = 'none';
    document.documentElement.appendChild(probe);
    const color = getComputedStyle(probe).color;
    probe.remove();
    return color;
  };
  const metas = [...document.querySelectorAll('meta[name="theme-color"]')];
  const meta = metas.find(m => { const media = m.getAttribute('media'); return media && matchMedia(media).matches; }) || metas.find(m => !m.getAttribute('media'));
  const opaque = (color) => color && !/^rgba\(.*,\s*0\)$/.test(color) && color !== 'transparent' ? color : null;
  const background = [document.body, document.documentElement].map(el => el && opaque(getComputedStyle(el).backgroundColor)).find(Boolean) || null;
  const body = document.body;
  const content = !!body && ((body.innerText || '').trim().length > 0 || !!body.querySelector('img,svg,video,canvas,picture,iframe'));
  const scrollRoot = document.scrollingElement || document.documentElement;
  const composedParent = el => el.assignedSlot || el.parentElement || el.getRootNode?.().host || null;
  const collectHits = (x, y) => {
    const hits = [];
    const visitedRoots = new Set();
    const walk = (root, depth) => {
      if (!root?.elementsFromPoint || visitedRoots.has(root) || depth > 6) return;
      visitedRoots.add(root);
      for (const el of root.elementsFromPoint(x, y)) {
        if (el.shadowRoot) walk(el.shadowRoot, depth + 1);
        hits.push(el);
      }
    };
    walk(document, 0);
    return hits;
  };
  const unit = window.visualViewport?.scale || 1;
  const parts = color => /^rgba?\(([^)]+)\)$/.exec(color || '')?.[1].split(',').map(Number);
  /** A color as it's seen on this page: what's nearly clear is none, and what's see-through is mixed with the page behind it. */
  const seenColor = color => {
    const over = parts(color);
    if (!over) return opaque(color);
    const alpha = over[3] ?? 1;
    if (!(alpha > 0.05)) return null;
    const under = parts(background) || [255, 255, 255];
    return `rgb(${over.slice(0, 3).map((value, i) => Math.round(value * alpha + under[i] * (1 - alpha))).join(', ')})`;
  };
  /** Whether nothing in the page can be scrolled away from the bottom: it fits, or it moves inside a box of its own. */
  const staysPut = () => {
    const kept = window.__ardiaDockViewport;
    const height = kept?.whole && kept.width === window.innerWidth ? Math.max(kept.full, window.innerHeight) : window.innerHeight;
    if (scrollRoot && scrollRoot.scrollHeight <= height + 12) return true;
    const clipped = el => /hidden|clip/.test(getComputedStyle(el).overflowY || '');
    return !!document.documentElement && !!body &&
      (clipped(document.documentElement) || (clipped(body) && getComputedStyle(document.documentElement).overflowY === 'visible'));
  };
  /**
   * Finds what the site keeps at the bottom of the window, where the floating bar would cover it. It looks at what is really
   * there, and follows each thing up to what holds it: a fixed or sticky box, or a page that can't scroll. How the site builds
   * it, how large the layers around it are and which of them take taps doesn't matter.
   */
  const detectBottom = () => {
    const none = { element: null, color: null, whole: false };
    const w = window.innerWidth;
    const h = window.innerHeight;
    if (!(w > 0 && h > 0 && document.elementsFromPoint)) return none;
    const strip = Math.min(h / 2, Math.max(64, Math.ceil(clearanceDp / unit)));
    const still = staysPut();
    const interactive = 'a,button,input,select,textarea,[role="button"],[role="tab"],[role="link"],[role="navigation"],[role="tablist"],[role="toolbar"],[role="menuitem"],nav';
    const known = new Map();
    const look = el => {
      let box = known.get(el);
      if (!box) {
        const style = getComputedStyle(el);
        const r = el.getBoundingClientRect();
        box = {
          style, r,
          tall: r.height > h * 0.92 || (r.top < 40 && r.bottom >= h - 16),
          color: seenColor(style.backgroundColor),
          hidden: style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity || '1') <= 0.05,
          scrolls: /auto|scroll/.test(style.overflowY || '') && el.scrollHeight > el.clientHeight + 1,
        };
        known.set(el, box);
      }
      return box;
    };
    const textThere = el => {
      for (const node of el.childNodes || []) {
        if (node.nodeType !== 3 || !node.data.trim()) continue;
        const range = document.createRange();
        range.selectNodeContents(node);
        for (const r of range.getClientRects()) if (r.bottom > h - strip && r.top < h) return true;
      }
      return false;
    };
    const says = (el, holder) =>
      (el.matches?.('iframe') || (holder === body && el.matches?.('canvas'))) ||
      (look(el).r.height <= h / 2 && el.matches?.(`${interactive},img,svg,video`)) || textThere(el);
    const heldAt = hit => {
      let panel = null;
      let panelColor = null;
      let color = null;
      let stuck = null;
      let inner = null;
      let outer = null;
      for (let el = hit; el && el !== document.documentElement; el = composedParent(el)) {
        const { style, r, tall, color: own, hidden, scrolls } = look(el);
        if (hidden) return null;
        if (own && !color && r.width >= w * 0.9 && r.bottom >= h - 4) color = own;
        if (el !== body) {
          if (scrolls) stuck ? outer ??= el : inner ??= el;
          if (!tall && r.height >= 16) {
            panel = el;
            panelColor ??= own;
          }
          if (style.position === 'sticky' && style.bottom !== 'auto' && !tall) stuck = el;
        }
        const fixed = style.position === 'fixed' && el !== body;
        if (!fixed && el !== body) continue;
        const whole = !fixed;
        if (whole && !still) return stuck && !outer ? { element: stuck, color, whole: false } : null;
        const there = !!stuck || !!(inner || outer) || (whole && look(body).scrolls) ||
          (fixed && !tall ? own || el.matches?.(interactive) || el.querySelector?.(interactive) : false) ||
          (panelColor && (fixed || look(panel).r.top >= h / 2)) || says(hit, el);
        return there ? { element: panel || el, color, whole } : null;
      }
      return null;
    };
    const xs = [0.1, 0.28, 0.5, 0.72, 0.9].map(f => Math.round(w * f));
    const spacing = Math.max(40, Math.ceil(w / 30));
    let left = 0;
    for (const right of [...xs, w]) {
      const gap = right - left;
      const steps = Math.ceil(gap / spacing);
      for (let i = 1; i < steps; i++) xs.push(left + Math.round(gap * i / steps));
      left = right;
    }
    const done = new Set();
    for (let depth = 6; depth < strip; depth += 18) {
      for (const x of xs) {
        for (const hit of collectHits(x, h - depth)) {
          if (hit === body || hit === document.documentElement) break;
          if (!done.has(hit)) {
            done.add(hit);
            const found = heldAt(hit);
            if (found) return found;
          }
          const { style, tall, hidden } = look(hit);
          const alpha = parts(style.backgroundColor)?.[3] ?? (opaque(style.backgroundColor) ? 1 : 0);
          // What lies under something solid, or under a layer over the whole page, isn't what the person sees or taps.
          if (!hidden && (alpha > 0.98 || (tall && style.position === 'fixed'))) break;
        }
      }
    }
    return none;
  };
  const measureBottom = () => {
    const next = detectBottom();
    const previous = window.__ardiaDockViewport;
    const width = window.innerWidth;
    const height = window.innerHeight;
    if (!next.element && previous?.whole && previous.width === width && staysPut()) return { element: null, color: previous.color, docked: true };
    const shrank = previous && previous.width === width && height < previous.height &&
      previous.height - height <= Math.ceil(clearanceDp / unit) + 2;
    const retained = previous?.element;
    const dismissed = !retained || retained.isConnected === false ||
      retained.closest?.('[hidden],[inert],[aria-hidden="true"],dialog:not([open])') ||
      retained.style?.display === 'none' || retained.style?.visibility === 'hidden';
    if (shrank && !next.element && !dismissed && height < previous.seenHeight && getComputedStyle(retained).position !== 'sticky') {
      return { element: null, color: previous.color, docked: true };
    }
    if (next.element) {
      const full = previous?.width === width ? Math.max(previous.full, height) : height;
      window.__ardiaDockViewport = { width, height: shrank ? previous.height : height, seenHeight: height, full, color: next.color, element: next.element, whole: next.whole };
    } else {
      delete window.__ardiaDockViewport;
    }
    return { ...next, docked: !!next.element };
  };
  /**
   * The color at the very top of the window, for a bar that sits right above it. None when that is a picture. Once the page
   * is scrolled, only what the site holds there counts and not what happens to pass by.
   */
  const topColor = () => {
    const held = el => {
      for (let at = el; at; at = composedParent(at)) if (/fixed|sticky/.test(getComputedStyle(at).position || '')) return true;
      return false;
    };
    const scrolled = scrollRoot?.scrollTop > 2;
    for (const el of document.elementsFromPoint?.(window.innerWidth / 2, 2) || []) {
      if (scrolled && !held(el)) continue;
      const style = getComputedStyle(el);
      if (/^(img|video|canvas|iframe|picture|svg)$/i.test(el.tagName || '') || /url\(|gradient\(/.test(style.backgroundImage || '')) return null;
      const color = seenColor(style.backgroundColor);
      if (color) return color;
    }
    const dark = /dark/.test(getComputedStyle(document.documentElement).colorScheme || '');
    return background || (dark ? null : 'rgb(255, 255, 255)');
  };
  const scale = window.visualViewport?.scale;
  const current = measureBottom();
  const bottomBar = current.docked;
  let needsNativeClearance = false;
  const bottomBarColor = current.color;
  const top = topColor();
  const isViewportLocked = () => !!scrollRoot && scrollRoot.scrollHeight <= window.innerHeight + 12;
  const viewportLocked = isViewportLocked();
  if (window.ardiaPage?.postMessage && window.MutationObserver) {
    if (typeof window.__ardiaStopBottomWatch === 'function') window.__ardiaStopBottomWatch();
    let timer = 0;
    const check = () => {
      timer = 0;
      const next = measureBottom();
      if (window.visualViewport?.scale !== scale || next.docked !== bottomBar || next.color !== current.color || topColor() !== top ||
          (next.element && next.element !== current.element) || isViewportLocked() !== viewportLocked) {
        window.ardiaPage.postMessage('bottomControlsChanged');
      }
    };
    const schedule = () => {
      if (!timer) timer = window.setTimeout(check, 80);
    };
    const observer = new MutationObserver(schedule);
    const observeOpts = {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['class', 'style', 'hidden', 'inert', 'aria-hidden', 'open'],
    };
    if (body) observer.observe(body, observeOpts);
    observer.observe(document.documentElement, { attributes: true });
    for (let node = current.element; node; node = composedParent(node)) {
      if (node.parentNode?.host) observer.observe(node.parentNode, observeOpts);
      if (node !== body) observer.observe(node, observeOpts);
    }
    let settled = 0;
    let late = 0;
    let viewport = 0;
    const onViewport = () => {
      window.clearTimeout(viewport);
      viewport = window.setTimeout(check, 150);
    };
    const onInteract = () => {
      if (!window.__ardiaDockViewport?.whole) delete window.__ardiaDockViewport;
      schedule();
      window.clearTimeout(settled);
      window.clearTimeout(late);
      settled = window.setTimeout(check, 450);
      late = window.setTimeout(check, 950);
    };
    document.addEventListener('click', onInteract, true);
    document.addEventListener('pointerup', onInteract, true);
    window.addEventListener('resize', onViewport);
    window.visualViewport?.addEventListener?.('resize', onViewport);
    document.addEventListener('scroll', schedule, true);
    const events = ['close', 'toggle'];
    for (const event of events) document.addEventListener(event, schedule, true);
    document.addEventListener('transitionend', schedule, { capture: true });
    document.addEventListener('animationend', schedule, { capture: true });
    window.__ardiaStopBottomWatch = () => {
      observer.disconnect();
      window.clearTimeout(timer);
      window.clearTimeout(settled);
      window.clearTimeout(late);
      window.clearTimeout(viewport);
      document.removeEventListener('click', onInteract, { capture: true });
      document.removeEventListener('pointerup', onInteract, { capture: true });
      window.removeEventListener('resize', onViewport);
      window.visualViewport?.removeEventListener?.('resize', onViewport);
      document.removeEventListener('scroll', schedule, { capture: true });
      for (const event of events) document.removeEventListener(event, schedule, { capture: true });
      document.removeEventListener('transitionend', schedule, { capture: true });
      document.removeEventListener('animationend', schedule, { capture: true });
    };
  }
  const padId = '__ardia_bottom_pad';
  let padStyle = document.getElementById(padId);
  if (padStyle?.ardiaMatchFooter) {
    window.removeEventListener('scroll', padStyle.ardiaMatchFooter);
    window.removeEventListener('resize', padStyle.ardiaMatchFooter);
  }
  const needsClearance = clearanceDp > 0 && !bottomBar && !viewportLocked && body;
  const clearance = Math.ceil(clearanceDp / (scale > 0 && scale < 1 ? scale : 1));
  const overflowing = needsClearance && body.scrollHeight > body.clientHeight + 1;
  let spacer = body?.ardiaBottomSpacer;
  if (overflowing) {
    if (!spacer) {
      spacer = document.createElement('div');
      body.ardiaBottomSpacer = spacer;
      spacer.setAttribute('aria-hidden', 'true');
      spacer.style.cssText = 'all:initial;display:block;clear:both;flex:none;pointer-events:none;';
    }
    if (spacer.style.height !== clearance + 'px') spacer.style.height = clearance + 'px';
    if (body.lastElementChild !== spacer) body.appendChild(spacer);
  } else {
    spacer?.remove();
    if (body) delete body.ardiaBottomSpacer;
  }
  if (needsClearance && !overflowing) {
    const existing = parseFloat(getComputedStyle(body).paddingBottom || '0') || 0;
    const base = Number(body.dataset.ardiaBasePad ?? existing);
    body.dataset.ardiaBasePad = String(base);
    const total = Math.round(base + clearance);
    const rule = `body{padding-bottom:${total}px !important;}`;
    if (!padStyle) {
      padStyle = document.createElement('style');
      padStyle.id = padId;
      (document.head || document.documentElement).appendChild(padStyle);
    }
    if (padStyle.textContent !== rule) padStyle.textContent = rule;
    const applied = getComputedStyle(body);
    needsNativeClearance = !(parseFloat(applied.paddingBottom) >= total - 0.5);
    const originalShadow = applied.boxShadow;
    let matchedHeight = 0;
    const matchFooter = event => {
      if (!padStyle.isConnected) return;
      const height = scrollRoot.scrollHeight;
      if (height - scrollRoot.scrollTop - window.innerHeight > clearance) {
        matchedHeight = 0;
        return;
      }
      if (event?.type === 'scroll' && matchedHeight === height) return;
      const y = body.getBoundingClientRect().bottom - total - 2;
      if (y < 0 || y >= window.innerHeight) return;
      matchedHeight = height;
      const width = document.documentElement.clientWidth;
      const at = x => {
        for (const el of document.elementsFromPoint(x, y)) {
          if (el === body || el === document.documentElement) break;
          const style = getComputedStyle(el);
          if (style.position === 'fixed' || style.position === 'sticky') continue;
          const color = opaque(style.backgroundColor);
          if (color && el.getBoundingClientRect().width >= width * 0.9) return color;
        }
        return null;
      };
      const color = at(width * 0.1);
      const match = color && color !== background && color === at(width * 0.9);
      const shadow = originalShadow === 'none' ? '' : ', ' + originalShadow;
      const css = match ? rule + `body{box-shadow:inset 0 -${clearance}px 0 ${color}${shadow} !important;}` : rule;
      if (padStyle.textContent !== css) padStyle.textContent = css;
    };
    if (!needsNativeClearance) {
      padStyle.ardiaMatchFooter = matchFooter;
      window.addEventListener('scroll', matchFooter, { passive: true });
      window.addEventListener('resize', matchFooter);
      matchFooter();
    }
  } else if (padStyle) {
    padStyle.remove();
    if (body) delete body.dataset.ardiaBasePad;
  }
  return JSON.stringify({ icon: scored.length ? scored[0].href : null, theme: meta ? resolve(meta.getAttribute('content')) : null, background, content, bottomBar: bottomBar || needsNativeClearance, bottomBarColor, topColor: topColor() });
})
