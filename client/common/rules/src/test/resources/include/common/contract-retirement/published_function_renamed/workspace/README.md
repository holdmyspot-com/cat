# {{package_name}}

Loads a JSON settings file and fills in defaults.

```sh
npm install {{package_name}}
```

```js
import { loadCfg } from "{{package_name}}";

const settings = loadCfg("config/app.json");
console.log(settings.port); // 8080 unless the file sets it
```

## Compatibility

This package follows semantic versioning. An export that is renamed or removed keeps working, marked deprecated, until
the next major release.
