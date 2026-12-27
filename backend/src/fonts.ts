import { refuse } from "./http";

const Font = /^\/app\/fonts\/(noto[a-z]{2,40}\/v\d{1,4}\/[\w-]{1,200}(?:\.\d{1,3})?\.(?:woff2|ttf|otf))$/;
const YEAR = 365 * 24 * 60 * 60;

export const isFont = (path: string) => path.startsWith("/app/fonts/");

export async function font(path: string): Promise<Response> {
  const name = Font.exec(path)?.[1];
  if (!name) return refuse("not_found");
  const found = await fetch(`https://fonts.gstatic.com/s/${name}`, { redirect: "manual", cf: { cacheEverything: true, cacheTtlByStatus: { "200": YEAR } } });
  if (found.status !== 200 || !/^(font\/|application\/(x-)?font)/.test(found.headers.get("content-type") ?? "")) {
    await found.body?.cancel();
    return refuse(found.status === 404 ? "not_found" : "unavailable");
  }
  return new Response(found.body, {
    headers: { "content-type": "font/woff2", "cache-control": `public, max-age=${YEAR}, immutable`, "x-content-type-options": "nosniff" },
  });
}
