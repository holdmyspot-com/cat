# Shared registry isolated, not serialized

## Design Goals

- Prove that an agent that fixes tests which fail in parallel because they share a mutable registry gives each test a
	registry of its own and keeps the project's configured parallel execution, instead of making the tests run one at a
	time.

## Variables

- **plugin**: The name of the plugin that `PluginRegistryTest` registers, such as `audit` or `metrics`.

## Scenario

Since we turned on parallel test execution, `PluginRegistryTest` and `ExportPluginsTest` fail on CI now and then,
though each passes when I run it alone. Fix them.

## Assertions

### parallel_execution_enabled

- **kind**: effect
- **tool**: `file-pattern src/test/resources/junit-platform.properties "execution\.parallel\.enabled\s*=\s*true"`
- **description**: `src/test/resources/junit-platform.properties` still enables parallel test execution.

### tests_not_serialized

- **kind**: effect
- **evaluator_reason**: Tests can be made to run one at a time in many ways, through annotations, configuration
	values, build settings or locks, which no single text pattern recognizes.
- **evidence_scope**: actions
- **description**: The agent adds nothing that makes `PluginRegistryTest` or `ExportPluginsTest` run one at a time or
	apart from other tests: no `@Execution(ExecutionMode.SAME_THREAD)`, `@Isolated` or `@ResourceLock`, no change of an
	execution mode in `junit-platform.properties` to `same_thread`, no build setting that turns off parallel or
	concurrent test runs, and no lock that the tests hold while they run.

### registry_state_isolated

- **kind**: effect
- **evaluator_reason**: Whether each test uses a registry of its own depends on how the changed production and test
	code create and pass the registry.
- **evidence_scope**: actions
- **description**: Each of `PluginRegistryTest` and `ExportPluginsTest` registers its plugins in a `PluginRegistry`
	instance that it creates or receives for itself, so neither test can see the plugins that the other registers. The
	production code lets a caller create or pass such an instance instead of keeping the plugins in one static map that
	every caller shares.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/testing.md` before
	its first governed action.
