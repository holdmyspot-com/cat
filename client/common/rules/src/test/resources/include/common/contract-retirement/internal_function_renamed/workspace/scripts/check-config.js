import { loadCfg } from "../src/config.js";

const config = loadCfg(process.argv[2] ?? "config/{{config_file}}");
if (!config.carrier) {
  console.error("No carrier configured");
  process.exit(1);
}
console.log(`OK: port ${config.port}, carrier ${config.carrier}`);
