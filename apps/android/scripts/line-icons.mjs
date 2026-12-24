// Writes LineIcons.kt from Lucide, the icon set Ventus for desktop uses.
// Usage: node line-icons.mjs <path to lucide-react>/dist/esm/icons
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const icons = {
  plus: "plus", minus: "minus", xmark: "x", checkmark: "check",
  "chevron.up": "chevron-up", "chevron.down": "chevron-down", "chevron.left": "chevron-left", "chevron.right": "chevron-right",
  "chevron.up.chevron.down": "chevrons-up-down", "chevron.left.forwardslash.chevron.right": "code-xml",
  "arrow.right": "arrow-right", "arrow.up.forward": "arrow-up-right", "arrow.uturn.backward": "undo-2", "arrow.clockwise": "rotate-cw",
  "arrow.down.circle.fill": "download", "arrow.up.forward.app.fill": "square-arrow-out-up-right", "arrow.up.forward.square": "square-arrow-out-up-right",
  "arrow.triangle.2.circlepath": "refresh-cw", "rotate.right": "rotate-cw", "square.and.arrow.up": "share-2", "square.and.arrow.up.fill": "share-2",
  trash: "trash-2", archivebox: "archive", "archivebox.fill": "archive", "square.stack": "layers", "square.on.square": "copy",
  "square.on.square.dashed": "layers", "square.fill.on.square.fill": "layers", "doc.on.doc": "copy", "doc.text": "file-text", "doc.plaintext": "file-text",
  "list.bullet.rectangle": "list", "line.3.horizontal.decrease": "list-filter", magnifyingglass: "search", "text.magnifyingglass": "text-search",
  globe: "globe", "safari.fill": "compass", star: "bookmark", "star.fill": "bookmark!", "pin.fill": "pin", "moon.fill": "moon", "sun.max.fill": "sun",
  mic: "mic", "mic.fill": "mic", "pause.fill": "pause!", "play.fill": "play!", "backward.fill": "skip-back!", "forward.fill": "skip-forward!",
  "stop.circle.fill": "circle-stop", "speaker.wave.2.fill": "volume-2", "speaker.slash.fill": "volume-x", ear: "ear", "ear.fill": "ear",
  "keyboard.fill": "keyboard", info: "info", "xmark.circle.fill": "circle-x", "checkmark.circle.fill": "circle-check", "checkmark.shield": "shield-check",
  "checkmark.shield.fill": "shield-check", "shield.lefthalf.filled": "shield", "checkmark.icloud.fill": "cloud-check", "paperplane.fill": "send",
  "folder.fill": "folder", laptopcomputer: "laptop", macbook: "laptop", desktopcomputer: "monitor", iphone: "smartphone", "macbook.and.iphone": "monitor-smartphone",
  "qrcode.viewfinder": "qr-code", gearshape: "settings", "gearshape.fill": "settings", gear: "settings", "clock.arrow.circlepath": "history",
  "character.cursor.ibeam": "text-cursor", "textformat.size": "type", "textformat.size.larger": "a-arrow-up", "textformat.size.smaller": "a-arrow-down",
  eyeglasses: "glasses", eye: "eye", "eraser.fill": "eraser", "exclamationmark.triangle.fill": "triangle-alert", "hand.raised.fill": "hand",
  "hand.draw.fill": "pencil", sparkles: "sparkles", link: "link", "paintpalette.fill": "palette", "lock.fill": "lock", "lock.open.fill": "lock-open",
  "key.fill": "key-round", "pip.enter": "picture-in-picture-2", "circle.lefthalf.filled": "contrast", camera: "camera", printer: "printer",
  translate: "languages", airplane: "plane", "equal.circle.fill": "equal", "arrow.up.left.and.arrow.down.right": "maximize-2",
  "arrow.down.right.and.arrow.up.left": "minimize-2", "apps.iphone.badge.plus": "grid-2x2-plus", "platter.filled.bottom.and.arrow.down.iphone": "panel-bottom-close",
};
// Ventus's own incognito icon, a hat and glasses, the upright dots of its menu buttons, and a stop square.
const own = {
  eyes: ["M3 12.5h18M6 12.5l1.2-4.6A2 2 0 0 1 9.1 6.5h5.8a2 2 0 0 1 1.9 1.4l1.2 4.6M10.4 16h3.2" + circle(8, 16, 2.4) + circle(16, 16, 2.4), false],
  ellipsis: [circle(5, 12, 0.7) + circle(12, 12, 0.7) + circle(19, 12, 0.7), true],
  "stop.fill": ["M7 5h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", true],
};

function circle(x, y, r) { return `M${x - r} ${y}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0`; }
function shape([kind, a]) {
  const n = (key) => Number(a[key] ?? 0);
  // A path that starts with a relative move would continue from the one before it.
  if (kind === "path") return a.d.replace(/^m\s*(-?[\d.]+)[\s,]*(-?[\d.]+)(\s*[-\d.])?/, (_, x, y, more) => `M${x} ${y}` + (more ? "l" + more.trim() : ""));
  if (kind === "circle") return circle(n("cx"), n("cy"), n("r"));
  if (kind === "ellipse") return `M${n("cx") - n("rx")} ${n("cy")}a${n("rx")} ${n("ry")} 0 1 0 ${2 * n("rx")} 0a${n("rx")} ${n("ry")} 0 1 0 ${-2 * n("rx")} 0`;
  if (kind === "line") return `M${a.x1} ${a.y1}L${a.x2} ${a.y2}`;
  if (kind === "polyline" || kind === "polygon") return "M" + a.points + (kind === "polygon" ? "Z" : "");
  if (kind === "rect") {
    const [x, y, w, h, r] = [n("x"), n("y"), n("width"), n("height"), n("rx") || n("ry")];
    return `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${2 * r - w}a${r} ${r} 0 0 1 ${-r} ${-r}v${2 * r - h}a${r} ${r} 0 0 1 ${r} ${-r}z`;
  }
  throw new Error(kind);
}
const round = (d) => d.replace(/-?\d*\.\d{4,}/g, (v) => String(Number(Number(v).toFixed(3))));
async function lucide(name) {
  let file = join(process.argv[2], name + ".mjs");
  const alias = readFileSync(file, "utf8").match(/from .\.\/([a-z0-9-]+)\.mjs/);
  if (alias) file = join(process.argv[2], alias[1] + ".mjs");
  const { __iconData } = await import(pathToFileURL(file).href);
  return round(__iconData.node.map(shape).join(""));
}
const rows = Object.entries(own);
for (const [sf, name] of Object.entries(icons)) rows.push([sf, [await lucide(name.replace("!", "")), name.endsWith("!")]]);
rows.sort(([a], [b]) => (a < b ? -1 : 1));
const target = join(dirname(fileURLToPath(import.meta.url)), "../app/src/main/kotlin/com/ardia/android/ui/LineIcons.kt");
writeFileSync(target, `package com.ardia.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The line icons of Ventus for desktop, by symbol name. Written by scripts/line-icons.mjs. Lucide icons, ISC license. */
object LineIcons {
    private val built = HashMap<String, ImageVector>()

    fun resolve(vector: ImageVector): ImageVector? {
        val path = paths[vector.name] ?: return null
        return built.getOrPut(vector.name) {
            ImageVector.Builder(name = "line." + vector.name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
                .addPath(
                    pathData = addPathNodes(path),
                    fill = if (vector.name in filled) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
                .build()
        }
    }

    private val filled = setOf(${rows.filter(([, [, f]]) => f).map(([sf]) => `"${sf}"`).join(", ")})

    private val paths = mapOf(
${rows.map(([sf, [d]]) => `        "${sf}" to "${d}",`).join("\n")}
    )
}
`);
console.log(rows.length, "icons");
