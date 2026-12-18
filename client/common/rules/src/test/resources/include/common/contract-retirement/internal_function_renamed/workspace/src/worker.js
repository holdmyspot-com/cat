import { loadCfg } from "./config.js";

const config = loadCfg("config/{{config_file}}");

setInterval(() => {
  console.log(`Polling ${config.carrier} for shipment updates`);
}, config.pollSeconds * 1000);
