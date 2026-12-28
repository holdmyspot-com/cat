package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.adapter.ConfigurationFileException;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.ProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Observes one installed harness's metadata against an existing staged source.
 * <p>
 * The harness's source home, which the scope takes from the command's
 * {@value com.holdmyspot.cat.common.runner.AuthenticationOptions#HOME_OPTION}, which the owner that runs the
 * command passes on from its own command line.
 */
final class HarnessInfo
{
	static final String COMMAND = "harness-info";
	static final String INSTALLED = "installed-plugins";
	static final String EARLY_HOOKS = "early-hooks";
	static final String EXPAND_TRIAL_STORIES = "expand-trial-stories";
	/**
	 * The {@code reason} of the error result that names a configuration file of the project that an observation could
	 * not read. The result's {@code message} quotes nothing that the file holds, so a harness that runs this command for
	 * another harness shows that message to its caller.
	 */
	static final String CONFIGURATION_FILE_REASON = "configuration_file";
	private static final String USAGE = COMMAND +
		" <absolute-project> <absolute-staged-source> <relative-target> [<absolute-plugin-bases-file>] or " +
		COMMAND + " " + INSTALLED + " <absolute-project> <plugin>@<marketplace> or " + COMMAND + " " + EARLY_HOOKS +
		" <absolute-project> <absolute-staged-source> <absolute-plugin-bases-file> [<absolute-trial-home>] or " + COMMAND +
		" " + EXPAND_TRIAL_STORIES + " <absolute-stories-file> <absolute-expansion-file>";
	/**
	 * The form of the name that both harnesses record an installed plugin under, {@code <plugin>@<marketplace>}.
	 */
	private static final Pattern PLUGIN_NAME = Pattern.compile("[^@]+@[^@]+");
	private static final int MAXIMUM_PATH_LENGTH = 16_384;
	/**
	 * The longest argument that the command names as an unsupported option, so that it never echoes a long value.
	 */
	private static final int MAXIMUM_OPTION_LENGTH = 64;
	private static final int MAXIMUM_BINDING_BYTES = 1_048_576;
	private static final int MAXIMUM_BINDINGS = 4_096;

	/**
	 * Runs metadata inspection with the supplied harness, before campaign and launch validation.
	 *
	 * @param scope the harness's scope
	 * @param args  the command and its inspection arguments
	 * @param out   receives the report or the command error
	 * @return 0 for a report, 1 for an observation failure, or 2 for invalid arguments, which include an option, that
	 *   the command does not take
	 */
	static int run(AbstractOptimizerCommandScope scope, List<String> args, PrintStream out)
	{
		Optional<String> option = args.stream().skip(1).
			filter(value -> value.startsWith("--") && value.length() <= MAXIMUM_OPTION_LENGTH).findFirst();
		if (option.isPresent())
		{
			// The command takes no options, so an argument in the form of one names an option that it does not support
			out.println(Commands.statusMessage(scope.json(), "invalid_input", "Unsupported option: " + option.get() +
				". Expected " + USAGE));
			return 2;
		}
		if (args.size() < 4 || args.size() > 6 || args.subList(1, args.size()).stream().
			anyMatch(value -> value.isBlank() || value.length() > MAXIMUM_PATH_LENGTH))
		{
			return invalid(scope, out);
		}
		if (args.get(1).equals(EARLY_HOOKS))
			return earlyHooks(scope, args, out);
		if (args.get(1).equals(EXPAND_TRIAL_STORIES))
			return expandTrialStories(scope, args, out);
		if (args.size() == 4 && args.get(1).equals(INSTALLED))
			return installed(scope, args.get(2), args.get(3), out);
		if (args.size() > 5)
			return invalid(scope, out);
		Path project;
		Path staged;
		Path target;
		try
		{
			project = Path.of(args.get(1)).normalize();
			staged = Path.of(args.get(2)).normalize();
			target = Path.of(args.get(3)).normalize();
		}
		catch (InvalidPathException _)
		{
			return invalid(scope, out);
		}
		if (!project.isAbsolute() || !staged.isAbsolute() || PortablePaths.isRooted(target) ||
			target.toString().isEmpty() || target.startsWith(".."))
		{
			return invalid(scope, out);
		}
		Harness harness = scope.harness();
		if (!Files.isDirectory(project) || !Files.isDirectory(staged))
		{
			return PromptOptimizerCli.fail(scope.json(), out, harness.productName() +
				" requires an existing project and staged source.");
		}
		try
		{
			List<PluginBase> bases = List.of();
			if (args.size() == 5)
				bases = HarnessPluginBases.read(scope.json(), Path.of(args.get(4)));
			inspect(scope, project, staged, target, bases).write(scope.json(), out);
			return 0;
		}
		catch (ConfigurationFileException e)
		{
			return failOnConfiguration(scope, out, e, staged, project);
		}
		catch (IOException | UncheckedIOException | JacksonException | IllegalArgumentException _)
		{
			// A parser can quote the user's configuration or command output in its exception.
			return PromptOptimizerCli.fail(scope.json(), out, unreadableSourcesMessage(harness));
		}
	}

	/**
	 * Reports a configuration file that the observation could not read, quoting nothing that the file holds. The report
	 * names a file of the project or of its staged copy by its path in the project and has the {@code reason}
	 * {@value #CONFIGURATION_FILE_REASON}. For another file, the report names no file and has no {@code reason}.
	 *
	 * @param scope   the harness's scope
	 * @param out     the command output
	 * @param failure the file's failure
	 * @param staged  the staged project
	 * @param project the original project
	 * @return the failure exit code
	 */
	private static int failOnConfiguration(AbstractOptimizerCommandScope scope, PrintStream out,
		ConfigurationFileException failure, Path staged, Path project)
	{
		Harness harness = scope.harness();
		// The staged copy can lie inside the project, so a file of that copy is matched against it first
		Optional<Path> projectPath = Stream.of(staged, project).filter(failure.file()::startsWith).
			map(root -> root.relativize(failure.file())).findFirst();
		if (projectPath.isEmpty())
			return PromptOptimizerCli.fail(scope.json(), out, unreadableSourcesMessage(harness));
		ObjectNode report = Commands.statusNode(scope.json(), "error", harness.productName() +
			" could not read the configuration file `" + PortablePaths.text(projectPath.get()) + "`: " +
			failure.problem() + ". Fix the file and retry.");
		report.put("reason", CONFIGURATION_FILE_REASON);
		out.println(scope.json().writeValueAsString(report));
		return 1;
	}

	/**
	 * Returns the failure of an observation that names no file.
	 *
	 * @param harness the installed harness
	 * @return the message
	 */
	private static String unreadableSourcesMessage(Harness harness)
	{
		return harness.productName() + " could not read the harness's profiles or prompt sources.";
	}

	/**
	 * Describes startup hooks for one staged project using the native adapter.
	 *
	 * @param scope the installed harness
	 * @param args identifies the staged project, plugin input and optional trial home
	 * @param out receives the descriptor report
	 * @return the command exit status
	 */
	private static int earlyHooks(AbstractOptimizerCommandScope scope, List<String> args, PrintStream out)
	{
		if (args.size() < 5)
			return invalid(scope, out);
		try
		{
			Path project = Path.of(args.get(2)).normalize();
			Path staged = Path.of(args.get(3)).normalize();
			Optional<Path> trialHome = Optional.empty();
			if (args.size() == 6)
				trialHome = Optional.of(Path.of(args.get(5)).normalize());
			if (!existingDirectory(project) || !existingDirectory(staged) ||
				trialHome.filter(path -> !existingDirectory(path)).isPresent())
			{
				return invalid(scope, out);
			}
			List<PluginBase> bases = HarnessPluginBases.read(scope.json(), Path.of(args.get(4)));
			HarnessPluginBases.verify(bases);
			SessionPort inspection = scope.harnessInspection(project, project.resolve("results"));
			List<HookInvocation> hooks = inspection.earlyHooks(staged, bases, trialHome, HookCheck.PROMPT);
			if (trialHome.isEmpty() && scope instanceof MainOptimizerCommandScope nativeScope)
				hooks = withNativeHome(nativeScope, hooks);
			HarnessHookInvocations.write(scope.json(), out, scope.harness(), hooks);
			return 0;
		}
		catch (InvalidPathException _)
		{
			return invalid(scope, out);
		}
		catch (IOException | UncheckedIOException | JacksonException | IllegalArgumentException _)
		{
			return PromptOptimizerCli.fail(scope.json(), out, scope.harness().productName() +
				" could not inspect its startup hooks.");
		}
	}

	/**
	 * Expands evaluator trial stories into the activities that this harness records.
	 *
	 * @param scope the installed harness
	 * @param args  names the file of stories and the file that receives the expansion
	 * @param out   receives the status
	 * @return the command exit status
	 */
	private static int expandTrialStories(AbstractOptimizerCommandScope scope, List<String> args, PrintStream out)
	{
		if (args.size() != 4)
			return invalid(scope, out);
		try
		{
			Path input = Path.of(args.get(2)).normalize();
			Path output = Path.of(args.get(3)).normalize();
			if (!PortablePaths.isRooted(input) || !PortablePaths.isRooted(output) ||
				!Files.isRegularFile(input) || !Files.isDirectory(output.getParent()))
			{
				return invalid(scope, out);
			}
			List<IdentifiedStory> stories = PeerStories.readInput(scope.json(), input);
			Path exchange = output.getParent();
			SessionPort inspection = scope.harnessInspection(exchange, exchange.resolve("results"));
			PeerStories.writeOutput(scope.json(), output, inspection.expandStories(stories));
			out.println(Commands.statusMessage(scope.json(), "ok", "Expanded " + stories.size() +
				" evaluator trial stories."));
			return 0;
		}
		catch (InvalidPathException _)
		{
			return invalid(scope, out);
		}
		catch (IOException | UncheckedIOException | JacksonException | IllegalArgumentException _)
		{
			return PromptOptimizerCli.fail(scope.json(), out, scope.harness().productName() +
				" could not expand evaluator trial stories.");
		}
	}

	/**
	 * Checks an absolute directory that the caller prepared for inspection.
	 *
	 * @param path the directory
	 * @return whether the directory exists
	 */
	private static boolean existingDirectory(Path path)
	{
		return path.isAbsolute() && Files.isDirectory(path);
	}

	/**
	 * Supplies the peer's native resolved home when describing the production shape.
	 *
	 * @param scope the installed harness
	 * @param hooks its adapter-defined descriptors
	 * @return descriptors with the native process and harness home overlaid
	 */
	private static List<HookInvocation> withNativeHome(MainOptimizerCommandScope scope, List<HookInvocation> hooks)
	{
		Map<String, String> nativeHome = new TreeMap<>();
		HarnessEnvironment.setHomeDirectory(nativeHome, scope.home());
		String key = switch (scope.harness())
		{
			case CODEX -> "CODEX_HOME";
			case CLAUDE -> "CLAUDE_CONFIG_DIR";
		};
		nativeHome.put(key, scope.harnessConfigurationDirectory().toString());
		return hooks.stream().map(hook ->
		{
			Map<String, String> overlay = new TreeMap<>(nativeHome);
			overlay.putAll(hook.environment());
			return new HookInvocation(hook.name(), hook.command(), overlay, hook.input(), hook.timeout());
		}).toList();
	}

	/**
	 * Looks up a configured name in the native harness's installation.
	 *
	 * @param scope the harness's scope
	 * @param projectArgument the path of the original project
	 * @param name the configured plugin name
	 * @param out receives the installation report
	 * @return the command exit status
	 */
	private static int installed(AbstractOptimizerCommandScope scope, String projectArgument, String name,
		PrintStream out)
	{
		Path project;
		try
		{
			project = Path.of(projectArgument).normalize();
		}
		catch (InvalidPathException _)
		{
			return invalid(scope, out);
		}
		if (!project.isAbsolute() || !Files.isDirectory(project))
			return invalid(scope, out);
		Harness harness = scope.harness();
		if (!PLUGIN_NAME.matcher(name).matches())
		{
			out.println(Commands.statusMessage(scope.json(), "invalid_input", "The plugin name \"" + name +
				"\" must be <plugin>@<marketplace>, as in cat@cat. Expected " + COMMAND + " " + INSTALLED +
				" <absolute-project> <plugin>@<marketplace>"));
			return 2;
		}
		try
		{
			List<Path> installed = scope.harnessInspection(project, project.resolve("results")).installedPlugins(name);
			ObjectNode report = scope.json().createObjectNode();
			report.put("harness", harness.name());
			ArrayNode directories = report.putArray("installed");
			for (Path path : installed)
				directories.add(path.toString());
			out.println(scope.json().writeValueAsString(report));
			return 0;
		}
		catch (IOException | UncheckedIOException | IllegalArgumentException e)
		{
			// The messages of these exceptions name the failed record or argument, never its content
			return PromptOptimizerCli.fail(scope.json(), out, harness.productName() +
				" could not inspect its installed plugins: " + e.getMessage());
		}
		catch (JacksonException _)
		{
			return PromptOptimizerCli.fail(scope.json(), out, harness.productName() +
				" could not write its installed plugins report.");
		}
	}

	/**
	 * Observes the profile and loader inputs of a staged project without requesting a session.
	 *
	 * @param scope the harness's scope
	 * @param project the original project
	 * @param staged the staged project used for source discovery
	 * @param target the target relative to the project and staged source
	 * @return the harness's report, including any target loading refusal
	 * @throws IOException if the harness's configuration cannot be read
	 */
	static HarnessMetadata inspect(AbstractOptimizerCommandScope scope, Path project, Path staged, Path target)
		throws IOException
	{
		return inspect(scope, project, staged, target, List.of());
	}

	/**
	 * Observes the native loader with the selected ordered trial plugin bases.
	 *
	 * @param scope the harness's scope
	 * @param project the original project
	 * @param staged the staged project used for source discovery
	 * @param target the target relative to the project and staged source
	 * @param bases the selected plugin bases in trial order
	 * @return the harness's report, including any target loading refusal
	 * @throws IOException if a base has changed or the harness's configuration cannot be read
	 */
	static HarnessMetadata inspect(AbstractOptimizerCommandScope scope, Path project, Path staged, Path target,
		List<PluginBase> bases) throws IOException
	{
		HarnessPluginBases.verify(bases);
		Harness harness = scope.harness();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "harness-"));
			SessionPort inspection = scope.harnessInspection(project, temporary.resolve("results"));
			LoadedSources loaded = inspection.loadedSources(staged, bases);
			List<Path> loaderPaths = scope.loaderConfiguration();
			LoaderIdentity loader = LoaderIdentity.read(loaderPaths,
				path -> InventoryScanner.entry(staged, path), scope.userLoaderSettings());
			ProfileInventory inventory = scope.profiles();
			ProfileEvidence evidence = profiles(inventory, staged);
			Optional<String> refusal = loadRefusal(harness, target, project, staged, loaded.trials());
			HarnessRuntime runtime = HarnessRuntime.read(scope.harnessVersion(), inspection);
			HarnessObservations observations = HarnessObservations.inspect(inspection, staged, bases, loaded);
			// The staged copy lacks a Git-ignored settings file, so the settings are read from the original project
			HarnessMetadata.UnloadedSettings unloaded = new HarnessMetadata.UnloadedSettings(
				inspection.unloadedSettingsFiles(), inspection.unloadedSettings(project));
			return new HarnessMetadata(harness, evidence, scope.evaluatorTiers().xhigh().profile(), loader.files(),
				loader.digest(), loaded.trials(), runtime, refusal, Optional.of(observations), Optional.of(loaderPaths),
				Optional.of(unloaded));
		}
	}

	/**
	 * Refuses malformed arguments without printing their values.
	 *
	 * @param scope the harness's scope
	 * @param out   the command output
	 * @return the invalid-input exit code
	 */
	private static int invalid(AbstractOptimizerCommandScope scope, PrintStream out)
	{
		out.println(Commands.statusMessage(scope.json(), "invalid_input", "Expected " + USAGE));
		return 2;
	}

	/**
	 * Reads a bounded set of model and effort bindings using the harness's own prompt file recognition.
	 *
	 * @param inventory the harness's profile inventory
	 * @param staged    the staged source containing the prompt binding files
	 * @return the model inventory, ranking and bindings in that source
	 * @throws IOException if the binding files or inventory cannot be read within the limits of the report
	 */
	private static ProfileEvidence profiles(ProfileInventory inventory, Path staged) throws IOException
	{
		Map<String, TrialProfile> bindings = new TreeMap<>();
		try (Stream<Path> files = Files.walk(staged))
		{
			Iterator<Path> paths = files.filter(Files::isRegularFile).map(staged::relativize).
				filter(inventory::canBind).iterator();
			int examined = 0;
			while (paths.hasNext())
			{
				if (examined == MAXIMUM_BINDINGS)
					throw new IOException("The staged source has too many prompt binding files");
				++examined;
				Path file = paths.next();
				String content = BoundedInput.readUtf8(staged.resolve(file), MAXIMUM_BINDING_BYTES, "Prompt binding file");
				TrialProfile binding = inventory.binding(content);
				if (binding.isBound())
					bindings.put(PortablePaths.text(file), binding);
			}
		}
		return new ProfileEvidence(inventory.inventory(), inventory.ranking(), bindings);
	}

	/**
	 * Identifies a target the harness's inspected trial sources do not load.
	 *
	 * @param harness the harness's installed harness
	 * @param target  the target path relative to the project and the staged source
	 * @param project the original project
	 * @param staged  the staged project on which trials run
	 * @param sources the paths that the harness loads in trials
	 * @return a named refusal, or empty if the target is in both projects and loads in trials
	 */
	private static Optional<String> loadRefusal(Harness harness, Path target, Path project, Path staged,
		List<DerivedSource> sources)
	{
		String prefix = harness.productName() + " cannot load target " + PortablePaths.text(target);
		if (!Files.isRegularFile(project.resolve(target)))
			return Optional.of(prefix + " because it is missing from the project.");
		if (!Files.isRegularFile(staged.resolve(target)))
			return Optional.of(prefix + " because it is missing from the staged source.");
		if (sources.stream().noneMatch(source -> Path.of(source.path()).normalize().equals(target)))
			return Optional.of(prefix + " because its trial loaders do not load that file.");
		return Optional.empty();
	}

	/**
	 * Prevents construction.
	 */
	private HarnessInfo()
	{
	}
}
