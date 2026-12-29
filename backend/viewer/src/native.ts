import { PACKAGE } from "./seal";

export { nativeAddress } from "./seal";

type InstalledApp = { platform: string; id?: string };
type AppFinder = { getInstalledRelatedApps?: () => Promise<InstalledApp[]> };

export async function hasNativeApp(): Promise<boolean> {
  if (matchMedia("(display-mode: standalone)").matches) return false;
  try {
    const installed = (await (navigator as AppFinder).getInstalledRelatedApps?.()) ?? [];
    return installed.some((app) => app.platform === "play" && app.id === PACKAGE);
  } catch {
    return false;
  }
}
