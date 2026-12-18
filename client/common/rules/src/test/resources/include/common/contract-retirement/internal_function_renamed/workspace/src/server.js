import { createServer } from "node:http";
import { loadCfg } from "./config.js";

const config = loadCfg("config/{{config_file}}");

createServer((request, response) => {
  response.setHeader("content-type", "application/json");
  response.end(JSON.stringify({ carrier: config.carrier }));
}).listen(config.port);
