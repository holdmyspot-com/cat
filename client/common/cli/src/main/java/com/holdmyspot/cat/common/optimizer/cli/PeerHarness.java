package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads harness metadata from a selected installed artifact in the caller's process sandbox.
 */
final class PeerHarness
{
	private static final long TIMEOUT_SECONDS = 60;
	private static final int MAXIMUM_INSTALLATION_BYTES = 1_048_576;

	/**
	 * Runs the selected artifact's fixed metadata command under the current process's sandbox.
	 *
	 * @param json       the report mapper
	 * @param executable the caller's executable process starter
	 * @param artifact   the installed peer artifact selected by the calling harness
	 * @param harness  the requested peer
	 * @param project    the absolute project directory, which becomes the child's working directory
	 * @param staged     the absolute existing staged source
	 * @param target     the target path relative to the project and staged source
	 * @param authentication the caller's source home, which the peer takes for the trials that it will run
	 * @return the peer's report
	 * @throws IOException          if the process cannot start, does not report by its timeout, or fails. When the peer
	 *                              reports a project configuration file that it cannot read, the message is the peer's,
	 *                              which names the file by its path in the project.
	 * @throws InterruptedException if the caller is interrupted while waiting
	 */
	static HarnessMetadata read(JsonMapper json, ExecutableFiles executable, Path artifact, Harness harness,
		Path project, Path staged, Path target, AuthenticationOptions authentication)
		throws IOException, InterruptedException
	{
		List<String> arguments = new ArrayList<>(List.of(HarnessInfo.COMMAND, project.toString(), staged.toString(),
			target.toString()));
		arguments.addAll(authentication.arguments());
		return inspect(json, executable, artifact, harness, project, arguments);
	}

	/**
	 * Inspects only the selected plugin bases in the peer's own loader.
	 *
	 * @param json the protocol mapper
	 * @param executable the caller's executable process starter
	 * @param artifact the installed peer artifact
	 * @param harness the requested peer
	 * @param project the original project
	 * @param staged the staged source
	 * @param target the relative target
	 * @param plugins the selected plugin bases in trial order
	 * @param temporary the caller's temporary directory
	 * @param authentication the caller's source home, which the peer takes for the trials that it will run
	 * @return the peer's metadata report
	 * @throws IOException if the input cannot be written or the peer does not produce a report. When the peer reports a
	 *   project configuration file that it cannot read, the message is the peer's, which names the file by its path in
	 *   the project.
	 * @throws InterruptedException if the caller is interrupted
	 */
	static HarnessMetadata read(JsonMapper json, ExecutableFiles executable, Path artifact, Harness harness,
		Path project, Path staged, Path target, List<PluginBase> plugins, Path temporary,
		AuthenticationOptions authentication) throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path exchange = cleanup.add(Files.createTempDirectory(temporary, "harness-input-"));
			Path input = exchange.resolve("plugins.json");
			HarnessPluginBases.write(json, input, plugins);
			List<String> arguments = new ArrayList<>(List.of(HarnessInfo.COMMAND, project.toString(),
				staged.toString(), target.toString(), input.toString()));
			arguments.addAll(authentication.arguments());
			return inspect(json, executable, artifact, harness, project, arguments);
		}
	}

	/**
	 * Prepares read-only startup-hook descriptors in the installed harness's metadata process.
	 *
	 * @param scope the campaign owner's scope
	 * @param harness the installed peer
	 * @param project the original project directory
	 * @param staged the already staged project shape used for the comparison
	 * @param plugins the digest-checked plugin bases in trial order
	 * @param trialHome the prepared fresh process home, or empty for the harness's native home
	 * @return the descriptors in declaration order
	 * @throws IOException if peer inspection fails or returns an invalid report
	 * @throws InterruptedException if the caller is interrupted
	 */
	static List<HookInvocation> earlyHooks(AbstractOptimizerCommandScope scope, Harness harness, Path project,
		Path staged, List<PluginBase> plugins, Optional<Path> trialHome) throws IOException, InterruptedException
	{
		JsonMapper json = scope.json();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path exchange = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "harness-input-"));
			Path input = exchange.resolve("plugins.json");
			HarnessPluginBases.write(json, input, plugins);
			List<String> arguments = new ArrayList<>(List.of(HarnessInfo.COMMAND, HarnessInfo.EARLY_HOOKS,
				project.toString(), staged.toString(), input.toString()));
			trialHome.ifPresent(home -> arguments.add(home.toString()));
			return launch(scope.executableFiles(), scope.peerHarnessArtifact(harness), harness, project,
				arguments, response -> HarnessHookInvocations.read(json, response, harness));
		}
	}

	/**
	 * Queries the peer harness's installation using a configured name.
	 *
	 * @param json the protocol mapper
	 * @param executable the caller's executable process starter
	 * @param artifact the installed peer artifact
	 * @param harness the requested peer
	 * @param project the original project
	 * @param name the configured plugin name
	 * @return the installed directories
	 * @throws IOException if the peer does not produce its installation report
	 * @throws InterruptedException if the caller is interrupted
	 */
	static List<Path> installed(JsonMapper json, ExecutableFiles executable, Path artifact, Harness harness,
		Path project, String name) throws IOException, InterruptedException
	{
		return launch(executable, artifact, harness, project,
			List.of(HarnessInfo.COMMAND, HarnessInfo.INSTALLED, project.toString(), name),
			input -> readInstallation(json, harness, input));
	}

	/**
	 * Asks the installed harness to expand evaluator trial stories into the activities that it records, in one launch of
	 * its own process.
	 *
	 * @param json the protocol mapper
	 * @param executable the caller's executable process starter
	 * @param artifact the installed peer artifact
	 * @param harness the requested peer
	 * @param project the working directory
	 * @param temporary the caller's temporary directory
	 * @param stories the stories to expand
	 * @return the expansion, which carries the peer's form of story and its refusals
	 * @throws IOException if the peer does not supply a valid expansion
	 * @throws InterruptedException if the caller is interrupted
	 */
	static StoryExpansion expandStories(JsonMapper json, ExecutableFiles executable, Path artifact,
		Harness harness, Path project, Path temporary, List<IdentifiedStory> stories)
		throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path exchange = cleanup.add(Files.createTempDirectory(temporary, "harness-input-"));
			Path input = exchange.resolve("stories.json");
			Path output = exchange.resolve("expansion.json");
			PeerStories.writeInput(json, input, stories);
			List<String> arguments = List.of(HarnessInfo.COMMAND, HarnessInfo.EXPAND_TRIAL_STORIES, input.toString(),
				output.toString());
			return launch(executable, artifact, harness, project, arguments, report ->
			{
				BoundedInput.readUtf8(report, harness.productName(), MAXIMUM_INSTALLATION_BYTES,
					"Evaluator trial story report");
				return PeerStories.readOutput(json, output);
			});
		}
	}

	/**
	 * Runs the fixed metadata command and validates its harness identity.
	 *
	 * @param json the report mapper
	 * @param executable the caller's executable process starter
	 * @param artifact the installed peer artifact
	 * @param harness the requested peer
	 * @param project the working directory
	 * @param arguments the fixed metadata command arguments
	 * @return the peer's metadata report
	 * @throws IOException if the peer does not supply a valid report
	 * @throws InterruptedException if the caller is interrupted
	 */
	private static HarnessMetadata inspect(JsonMapper json, ExecutableFiles executable, Path artifact,
		Harness harness, Path project, List<String> arguments) throws IOException, InterruptedException
	{
		HarnessMetadata metadata = launch(executable, artifact, harness, project, arguments,
			input -> readInspection(json, harness, input));
		requireHarness(harness, metadata.harness());
		return metadata;
	}

	/**
	 * Reads what the peer's inspection command printed.
	 *
	 * @param json the report mapper
	 * @param harness the requested peer
	 * @param input the process output
	 * @return the peer's metadata report
	 * @throws UnreadableConfigurationException if the peer printed that it cannot read a project configuration file
	 * @throws IOException if the output holds neither a valid report nor that failure
	 */
	private static HarnessMetadata readInspection(JsonMapper json, Harness harness, InputStream input)
		throws IOException
	{
		byte[] output = BoundedInput.readBytes(input, harness.productName(), HarnessMetadata.MAXIMUM_REPORT_BYTES,
			"The harness metadata report");
		JsonNode result = json.readTree(output);
		if (result.path("reason").asString("").equals(HarnessInfo.CONFIGURATION_FILE_REASON))
			throw new UnreadableConfigurationException(HarnessPluginBases.text(result, "message"));
		return HarnessMetadata.read(json, new ByteArrayInputStream(output));
	}

	/**
	 * Reads the native paths and verifies the response's harness.
	 *
	 * @param json the report mapper
	 * @param harness the requested peer
	 * @param input the process report
	 * @return the installed directories
	 * @throws IOException if the report is invalid
	 */
	private static List<Path> readInstallation(JsonMapper json, Harness harness, InputStream input)
		throws IOException
	{
		String report = BoundedInput.readUtf8(input, harness.productName(), MAXIMUM_INSTALLATION_BYTES,
			"Harness installation report");
		JsonNode result = json.readTree(report);
		requireHarness(harness, Harness.valueOf(HarnessPluginBases.text(result, "harness")));
		JsonNode installed = result.path("installed");
		if (!installed.isArray())
			throw new IOException("Expected harness installation paths");
		List<Path> paths = new ArrayList<>();
		for (JsonNode node : installed)
		{
			if (!node.isString())
				throw new IOException("Expected harness installation path text");
			Path path = Path.of(node.stringValue());
			if (!path.isAbsolute())
				throw new IOException("Expected an absolute harness installation path");
			paths.add(path.normalize());
		}
		return List.copyOf(paths);
	}

	/**
	 * Requires the harness identity requested by the owner.
	 *
	 * @param harness the requested peer
	 * @param reported the peer identified in its report
	 * @throws IOException if the peer identifies a different harness
	 */
	private static void requireHarness(Harness harness, Harness reported) throws IOException
	{
		if (reported != harness)
		{
			throw new IOException("Requested " + harness.productName() + " metadata, but the process reported " +
				"harness " + reported.productName() + ".");
		}
	}

	/**
	 * Runs the fixed installed launcher under the current caller's sandbox.
	 *
	 * @param <T> the report type
	 * @param executable the caller's executable process starter
	 * @param artifact the installed peer artifact
	 * @param harness the requested peer
	 * @param project the working directory
	 * @param arguments the metadata command arguments
	 * @param reader reads the report
	 * @return the peer report
	 * @throws IOException if the peer does not supply a valid report
	 * @throws InterruptedException if the caller is interrupted
	 */
	private static <T> T launch(ExecutableFiles executable, Path artifact, Harness harness, Path project,
		List<String> arguments, Reader<T> reader) throws IOException, InterruptedException
	{
		String name = "prompt-optimizer";
		if (Platform.current().isWindows())
			name += ".cmd";
		Path launcher = artifact.resolve(PluginDirectory.BIN).resolve(name);
		List<String> command = new ArrayList<>();
		command.add(launcher.toString());
		command.addAll(arguments);
		ProcessBuilder builder = new ProcessBuilder(command).directory(project.toFile()).
			redirectError(ProcessBuilder.Redirect.DISCARD);
		builder.environment().remove(SessionRequestAccess.REQUESTS_VARIABLE);
		builder.environment().remove(SessionRequestAccess.LAUNCHER_VARIABLE);
		builder.environment().remove(SessionRequestAccess.SHELL_VARIABLE);
		Git.passProgramTo(builder.environment());
		CheckedHarnessPrograms.passTo(builder.environment());

		try (Process process = executable.run(builder))
		{
			return await(harness, process, reader);
		}
	}

	/**
	 * Reads the process report and its exit status within one deadline.
	 *
	 * @param <T> the report type
	 * @param harness the requested peer
	 * @param process the process writing the report
	 * @param reader reads the report
	 * @return the peer's report
	 * @throws IOException          if the process fails to supply a report before the deadline
	 * @throws InterruptedException if the caller is interrupted while waiting
	 */
	private static <T> T await(Harness harness, Process process, Reader<T> reader)
		throws IOException, InterruptedException
	{
		FutureTask<T> response = new FutureTask<>(() ->
		{
			T metadata = reader.read(process.getInputStream());
			if (process.waitFor() != 0)
				throw new IOException("The metadata process returned a failure exit status");
			return metadata;
		});
		try
		{
			process.getOutputStream().close();
			Thread.startVirtualThread(response);
			return response.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
		}
		catch (ExecutionException e)
		{
			// Another failure can quote the user's configuration or command output, so only this one is passed on
			if (e.getCause() instanceof UnreadableConfigurationException configuration)
				throw new IOException(configuration.getMessage(), configuration);
			throw new IOException(harness.productName() + " did not return harness metadata.", e.getCause());
		}
		catch (TimeoutException e)
		{
			throw new IOException(harness.productName() + " did not finish the harness metadata command in " +
				TIMEOUT_SECONDS + " seconds.", e);
		}
		finally
		{
			if (process.isAlive())
				HarnessProcessTermination.terminateImmediately(process);
			response.cancel(true);
		}
	}

	/**
	 * The peer's failure to read a project configuration file. The message names the file by its path in the project and
	 * quotes nothing that the file holds.
	 */
	private static final class UnreadableConfigurationException extends IOException
	{
		@Serial
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the failure that the peer printed.
		 *
		 * @param message the peer's message
		 */
		private UnreadableConfigurationException(String message)
		{
			super(message);
		}
	}

	/**
	 * Decodes a bounded response from the installed harness.
	 *
	 * @param <T> the report type
	 */
	@FunctionalInterface
	private interface Reader<T>
	{
		/**
		 * Reads the report.
		 *
		 * @param input the process output
		 * @return the report
		 * @throws IOException if the report cannot be read
		 */
		T read(InputStream input) throws IOException;
	}

	/**
	 * Prevents construction.
	 */
	private PeerHarness()
	{
	}
}
