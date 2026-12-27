import { cloudflareTest } from "@cloudflare/vitest-plugin";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [
    cloudflareTest({
      wrangler: { configPath: "./wrangler.jsonc" },
      miniflare: { bindings: { MAX_SHARE_MIB: "3", MAX_TOTAL_MIB: "8", MAX_ROOM_LOG_MIB: "2", MAX_ROOM_EDITS: "400", MAX_ROOM_OBJECTS_MIB: "3", MAX_ROOM_PEOPLE: "4", MAX_SHARES_PER_VISITOR_PER_DAY: "4", MAX_SHARES_PER_DAY: "500", MAX_VISITOR_MIB_PER_DAY: "6" } },
    }),
  ],
});
