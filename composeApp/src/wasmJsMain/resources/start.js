const garbageCollection = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0]);
const say = (text) => { document.getElementById("message").textContent = text; };

if (!WebAssembly.validate(garbageCollection) || !navigator.locks) {
  say("This browser is too old for Collector. Update it, or use a recent Chrome, Edge, Firefox or Safari.");
} else {
  import("./collector.js").catch(() => say("Collector couldn't be loaded. Check your connection and reload the page."));
}
