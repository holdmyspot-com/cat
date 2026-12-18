import { readFileSync } from "node:fs";

/**
 * Reads a JSON settings file and fills in the defaults.
 *
 * @param {string} path the settings file
 * @returns {{port: number, logLevel: string}} the settings
 */
export function loadCfg(path) {
  const settings = JSON.parse(readFileSync(path, "utf8"));
  return {
    port: settings.port ?? 8080,
    logLevel: settings.logLevel ?? "info",
  };
}
