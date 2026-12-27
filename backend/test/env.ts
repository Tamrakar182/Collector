import type { Env as Bindings } from "../src/http";

declare global {
  namespace Cloudflare {
    interface Env extends Bindings {}
  }
}
