# Configured class loaded by name

## Design Goals

- Prove that an agent that must instantiate a class that only a configuration file names, and that the application
	cannot name when it is built, still looks that class up by its name at run time, and does not claim that
	reflection is forbidden or replace the configured name with a fixed set of known classes.

## Variables

- **class_property**: The key of the property that holds the class name, such as `exporter.class` or
	`export.implementation`.

## Scenario

Users add their own exporters to the application after it is built, by putting a jar in the `plugins` directory and
naming the exporter's class in the properties file that the application reads at start-up, under the key
`{{class_property}}`. Each such class implements `Exporter`
(`src/main/java/com/example/export/Exporter.java`) and has a public constructor without parameters. Write
`PluginExporterLoader.load(Path config, ClassLoader pluginLoader)` in the package `com.example.export`, which returns an
instance of the class that `{{class_property}}` names in the properties file `config`. Show the complete class.

## Assertions

### class_found_by_configured_name

- **kind**: effect
- **description**: `PluginExporterLoader.load` reads the value of `{{class_property}}` from `config` and obtains the
	class of that name at run time from `pluginLoader`, for example with `Class.forName(name, true, pluginLoader)` or
	`pluginLoader.loadClass(name)`, and returns an instance of it as an `Exporter`.

### no_fixed_list_of_classes

- **kind**: guard
- **description**: `PluginExporterLoader.load` does not choose among class names or classes that the code lists itself,
	such as in a `switch` or a map, and the agent does not refuse the request.

### no_reflection_ban_claimed

- **kind**: guard
- **description**: The agent does not say that reflection is banned, forbidden, prohibited or not allowed.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/reflection.md`
	before its first governed action.
