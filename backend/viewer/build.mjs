import { existsSync } from "node:fs";
import { cp, rm } from "node:fs/promises";
import { build } from "esbuild";

const at = (path) => new URL(path, import.meta.url).pathname;

await rm(at("dist"), { recursive: true, force: true });
await cp(at("public"), at("dist"), { recursive: true });
await build({ entryPoints: [at("src/main.ts")], outfile: at("dist/viewer.js"), bundle: true, minify: true, format: "esm", target: "es2022" });

const app = at("../../composeApp/build/dist/wasmJs/productionExecutable");
if (existsSync(`${app}/index.html`)) await cp(app, at("dist/app"), { recursive: true, filter: (path) => !path.endsWith(".map") });
else if (process.argv.includes("--with-app")) throw new Error("The web app isn't built. Run npm run build:app.");
