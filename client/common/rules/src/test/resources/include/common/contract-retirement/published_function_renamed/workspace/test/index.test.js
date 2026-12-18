import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { loadCfg } from "../src/index.js";

test("fills in the defaults", () => {
  const directory = mkdtempSync(join(tmpdir(), "settings-"));
  const path = join(directory, "app.json");
  writeFileSync(path, JSON.stringify({ port: 9000 }));
  assert.deepEqual(loadCfg(path), { port: 9000, logLevel: "info" });
});
