import { createHash } from "node:crypto";
import { existsSync } from "node:fs";
import { cp, readdir, readFile, rm, writeFile } from "node:fs/promises";
import { build } from "esbuild";

const at = (path) => new URL(path, import.meta.url).pathname;

async function writeWorker(folder) {
  const found = await readdir(folder, { recursive: true, withFileTypes: true });
  const paths = found.filter((entry) => entry.isFile() && !entry.name.endsWith(".LICENSE.txt")).map((entry) => `${entry.parentPath}/${entry.name}`.slice(folder.length + 1)).sort();
  const files = await Promise.all(paths.map(async (path) => {
    const hash = createHash("sha256").update(await readFile(`${folder}/${path}`)).digest("base64");
    return [path === "index.html" ? "./" : path, `sha256-${hash}`];
  }));
  const version = createHash("sha256").update(JSON.stringify(files)).update(await readFile(at("public/_headers"))).digest("hex").slice(0, 16);
  await writeFile(`${folder}/sw.js`, `const VERSION = "${version}";\nconst FILES = ${JSON.stringify(files)};\n${await readFile(at("src/worker.js"), "utf8")}`);
}

await rm(at("dist"), { recursive: true, force: true });
await cp(at("public"), at("dist"), { recursive: true });
await build({ entryPoints: { viewer: at("src/main.ts"), native: at("src/native.ts") }, outdir: at("dist"), bundle: true, minify: true, format: "esm", target: "es2022" });

const app = at("../../composeApp/build/dist/wasmJs/productionExecutable");
if (existsSync(`${app}/index.html`)) {
  await cp(app, at("dist/app"), { recursive: true, filter: (path) => !path.endsWith(".map") });
  await writeWorker(at("dist/app"));
} else if (process.argv.includes("--with-app")) throw new Error("The web app isn't built. Run npm run build:app.");
