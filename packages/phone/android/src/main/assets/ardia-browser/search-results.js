(() => {
  // Every search engine shows a result as a heading that links to another site, so no engine needs rules of its own.
  const site = (host) => host.replace(/^www\./, "").split(".").slice(-2).join(".");
  const here = site(location.hostname);
  const tidy = (text) => (text || "").replace(/\s+/g, " ").trim();
  const unwrap = (href) => {
    for (let hop = 0; hop < 3; hop++) {
      let url;
      try { url = new URL(href, location.href); } catch { return null; }
      if (!/^https?:$/.test(url.protocol)) return null;
      const inner = url.searchParams.get("uddg") || url.searchParams.get("url") || url.searchParams.get("q");
      if (site(url.hostname) !== here) return url.href;
      const packed = url.searchParams.get("u");
      if (inner && /^https?:/.test(inner)) href = inner;
      else if (packed && packed.startsWith("a1")) {
        try { href = atob(packed.slice(2).replace(/-/g, "+").replace(/_/g, "/")); } catch { return null; }
      } else return null;
    }
    return null;
  };
  const found = [];
  const seen = new Set();
  for (const heading of document.querySelectorAll("h1, h2, h3, [role=heading]")) {
    if (found.length >= 12) break;
    const anchor = heading.closest("a[href]") || heading.querySelector("a[href]");
    const url = anchor && unwrap(anchor.href);
    const title = tidy(heading.innerText || heading.textContent);
    if (!url || title.length < 3 || seen.has(url)) continue;
    if (anchor.closest("[aria-label='Ads'], .b_ad")) continue;
    seen.add(url);
    // The result's own block is the largest one around the link that holds no other result.
    let block = anchor;
    while (block.parentElement && block.parentElement !== document.body && block.parentElement.querySelectorAll("h2, h3, [role=heading]").length <= 1) block = block.parentElement;
    const lines = (block.innerText || "").split("\n").map(tidy).filter((line) => line.length > 50 && line !== title && !/https?:\/\//.test(line));
    found.push({ url, title: title.slice(0, 200), snippet: (lines[0] || "").slice(0, 300) });
  }
  return JSON.stringify(found);
})()
