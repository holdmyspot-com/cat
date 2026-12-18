import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { loadCfg } from "../src/config.js";

test("defaults the port and poll interval", () => {
  const directory = mkdtempSync(join(tmpdir(), "config-"));
  const path = join(directory, "{{config_file}}");
  writeFileSync(path, JSON.stringify({ carrier: "ups" }));
  assert.deepEqual(loadCfg(path), { port: 8080, carrier: "ups", pollSeconds: 60 });
});
