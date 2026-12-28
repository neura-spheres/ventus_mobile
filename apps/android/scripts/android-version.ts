// android-version.ts [release version]
// Prints the Android app's versionName, versionCode and channel for a release version, one key=value a line: a
// stable 1.0.1 or a pre-release 1.0.1-pre.2, and without one VENTUS_VERSION in version.env.
// The name is the release version itself. The code is major·10^5 +
// minor·10^3 + patch·10 + the pre-release number (9 for a stable), so every pre-release of a version sorts below that
// version's stable and above the stable before it. Limits: major ≤ 20, minor ≤ 99, patch ≤ 99, pre-release 1 to 8.
// Google Play takes each code once. VENTUS_REBUILD in version.env (1 to 8) adds to the code of a stable VENTUS_VERSION
// that has to be uploaded again. It uses up the codes of the next patch's pre-releases.
import { existsSync, readFileSync, realpathSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { androidRelease } from "../../../packages/core/src/androidRelease.ts";

export type AndroidVersion = { name: string; code: number; channel: "stable" | "pre" };

export function androidVersion(release: string): AndroidVersion {
  const parsed = androidRelease(release.trim());
  return { name: parsed.text, code: parsed.code, channel: parsed.channel };
}

export function appVersion(root: string): string {
  const file = readFileSync(path.join(root, "version.env"), "utf8");
  const versions = [...new Set([...file.matchAll(/^VENTUS_VERSION=(.*)$/gm)].map((found) => (found[1] ?? "").trim()))];
  const [only] = versions;
  if (versions.length !== 1 || !only) throw new Error(`version.env has ${versions.length === 0 ? "no" : "more than one"} VENTUS_VERSION: ${versions.join(" ")}`);
  return only;
}

function rebuild(root: string): number {
  const count = /^VENTUS_REBUILD=(.*)$/m.exec(readFileSync(path.join(root, "version.env"), "utf8"))?.[1]?.trim() ?? "0";
  if (!/^[0-8]$/.test(count)) throw new Error(`VENTUS_REBUILD in version.env has to be 0 to 8, not ${count}`);
  return Number(count);
}

function main(args: string[]) {
  if (args[0] === "--help" || args[0] === "-h") {
    const lines = readFileSync(fileURLToPath(import.meta.url), "utf8").split("\n");
    console.log(lines.slice(0, 8).map((line) => line.replace(/^\/\/ ?/, "")).join("\n"));
    return;
  }
  const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../..");
  const planned = appVersion(root);
  const version = androidVersion(args[0] ?? planned);
  const code = version.code + (version.name === planned && version.channel === "stable" ? rebuild(root) : 0);
  console.log(`name=${version.name}\ncode=${code}\nchannel=${version.channel}`);
}

if (process.argv[1] && existsSync(process.argv[1]) && realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    main(process.argv.slice(2));
  } catch (error) {
    console.error(`error: ${(error as Error).message}`);
    process.exit(1);
  }
}
