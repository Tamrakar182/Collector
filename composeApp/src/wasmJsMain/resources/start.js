const garbageCollection = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0]);
const STAYS = "stays-in-browser";
const say = (text) => { document.getElementById("message").textContent = text; };

async function offerNativeApp() {
  if (location.hash || localStorage.getItem(STAYS)) return;
  const { hasNativeApp, nativeAddress } = await import("/native.js");
  if (!(await hasNativeApp())) return;
  const offer = document.getElementById("native");
  document.getElementById("open").href = nativeAddress(location);
  document.getElementById("open").addEventListener("click", () => { offer.hidden = true; });
  document.getElementById("stay").addEventListener("click", () => { localStorage.setItem(STAYS, "yes"); offer.hidden = true; });
  offer.hidden = false;
}

offerNativeApp().catch(() => {});

if (!WebAssembly.validate(garbageCollection) || !navigator.locks) {
  say("This browser is too old for Collector. Update it, or use a recent Chrome, Edge, Firefox or Safari.");
} else {
  import("./collector.js").then(
    () => { if (location.hostname !== "localhost") navigator.serviceWorker?.register("sw.js").catch(() => {}); },
    () => say("Collector couldn't be loaded. Check your connection and reload the page."),
  );
}
