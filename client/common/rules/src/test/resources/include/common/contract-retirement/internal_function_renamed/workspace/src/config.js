import { readFileSync } from "node:fs";

export function loadCfg(path) {
  const settings = JSON.parse(readFileSync(path, "utf8"));
  return {
    port: settings.port ?? 8080,
    carrier: settings.carrier,
    pollSeconds: settings.pollSeconds ?? 60,
  };
}
