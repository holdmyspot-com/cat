package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.RequestLimits;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.SandboxCheckRequest;
import com.holdmyspot.cat.common.runner.SandboxProbes;
import com.holdmyspot.cat.common.runner.SandboxStatusRequest;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the sandbox probe that each command which sends a request to its session's request server runs, and the
 * server's reading of a probe file.
 */
public final class SandboxProbeRequestsTest
{
	private static final String SESSION_ID = "5c8e2a1f-9b3d-4e6a-8c7f-1d2e3f4a5b6c";
	private static final String RECORDS = "{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n";

	/**
	 * Creates the test.
	 */
	public SandboxProbeRequestsTest()
	{
	}

	/**
	 * Verifies that each runner launch, prompt optimizer launch and trial, {@code request-session} request, sandbox
	 * check and sandbox status request of a Claude Code session creates a probe file of its own, named by the request
	 * and holding the value that the request carries, and that every value differs.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void eachRequestCreatesItsOwnFile() throws IOException
	{
		// Requirement: R-I114
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Session session = new Session(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"probe-requests-")).toRealPath(), "claude");
			List<Probe> probes = new ArrayList<>();

			session.launch(probes);
			session.launch(probes, RunnerArguments.OPTIMIZER_SESSION_OPTION);
			session.trial(probes);
			session.requestSession(probes);
			JsonMapper json = JsonMapper.builder().build();
			probes.add(session.probe(SandboxCheckRequest.publish(json, session.requests)));
			probes.add(session.probe(SandboxStatusRequest.publish(json, session.requests)));

			requireThat(probes.size(), "probes").isEqualTo(6);
			Set<String> values = new HashSet<>();
			for (Probe probe : probes)
			{
				requireThat(probe.value(), "value").withContext(probe.id(), "id").isPresent();
				requireThat(probe.file(), "file").withContext(probe.id(), "id").isEqualTo(probe.value());
				values.add(probe.value().orElseThrow());
			}
			requireThat(values.size(), "distinctValues").isEqualTo(probes.size());
		}
	}

	/**
	 * Verifies that the prompt optimizer of a Codex session, whose launcher runs outside Codex's sandbox, sends its
	 * launches, trials and sandbox checks without a probe, so that the parent's configuration decides their sandbox,
	 * while the session's other launches still carry one.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void codexOptimizerSendsNoProbe() throws IOException
	{
		// Requirement: R-I115
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Session session = new Session(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"probe-requests-")).toRealPath(), "codex");
			List<Probe> optimizer = new ArrayList<>();
			session.launch(optimizer, RunnerArguments.OPTIMIZER_SESSION_OPTION);
			session.trial(optimizer);
			optimizer.add(session.probe(SandboxCheckRequest.publish(JsonMapper.builder().build(), session.requests)));
			for (Probe probe : optimizer)
			{
				requireThat(probe.value(), "value").withContext(probe.id(), "id").isEmpty();
				requireThat(probe.file(), "file").withContext(probe.id(), "id").isEmpty();
			}

			List<Probe> launches = new ArrayList<>();
			session.launch(launches);
			requireThat(launches.getFirst().value(), "launchValue").isPresent();
			requireThat(launches.getFirst().file(), "launchFile").isEqualTo(launches.getFirst().value());
		}
	}

	/**
	 * Verifies that a request whose command may not create its probe file still carries a value, so that the server
	 * finds no file that holds it, and that a request whose session directory has no marker carries none.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void deniedWriteStillCarriesValue() throws IOException
	{
		// Requirement: R-I114, R-I115
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "probe-requests-")).
				toRealPath();
			Session session = new Session(root, "claude");
			TemporaryDirectories.deleteRecursively(session.probes);
			JsonMapper json = JsonMapper.builder().build();
			ObjectNode manifest = json.createObjectNode();
			SandboxProbes.stamp(manifest, session.requests, "denied", false, json);
			requireThat(SandboxProbes.value(manifest), "deniedValue").isPresent();
			requireThat(Files.exists(session.probes), "probesExist").isFalse();

			Files.delete(session.directory.resolve("session.json"));
			ObjectNode unmarked = json.createObjectNode();
			SandboxProbes.stamp(unmarked, session.requests, "unmarked", false, json);
			requireThat(SandboxProbes.value(unmarked), "unmarkedValue").isEmpty();
		}
	}

	/**
	 * Verifies that the server counts a probe file only if it is a regular file named by the request that holds exactly
	 * the request's value, deletes the file whatever it holds, and treats a request without a value, or with one of
	 * another form, as one whose file is missing.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void serverCountsOnlyMatchingRegularFile() throws IOException
	{
		// Requirement: R-I114, R-I115
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = Files.createDirectories(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"probe-folder-")).toRealPath().resolve("probes"));
			String value = "0123456789abcdef".repeat(4);

			Files.writeString(folder.resolve("matching"), value);
			requireThat(SandboxProbes.take(folder, "matching", Optional.of(value)), "matching").
				isEqualTo(new CommandProbe(folder, true));
			requireThat(Files.exists(folder.resolve("matching")), "matchingExists").isFalse();

			Files.writeString(folder.resolve("longer"), value + "0");
			requireThat(SandboxProbes.take(folder, "longer", Optional.of(value)), "longer").
				isEqualTo(new CommandProbe(folder, false));
			requireThat(Files.exists(folder.resolve("longer")), "longerExists").isFalse();

			requireThat(SandboxProbes.take(folder, "missing", Optional.of(value)), "missing").
				isEqualTo(new CommandProbe(folder, false));

			Files.writeString(folder.resolve("unasked"), value);
			requireThat(SandboxProbes.take(folder, "unasked", Optional.empty()), "unasked").
				isEqualTo(new CommandProbe(folder, false));
			requireThat(Files.exists(folder.resolve("unasked")), "unaskedExists").isFalse();

			Path outside = Files.writeString(folder.resolveSibling("outside"), value);
			requireThat(SandboxProbes.take(folder, "../outside", Optional.of(value)), "escaping").
				isEqualTo(new CommandProbe(folder, false));
			requireThat(Files.readString(outside), "outside").isEqualTo(value);

			JsonMapper json = JsonMapper.builder().build();
			requireThat(SandboxProbes.value(json.createObjectNode().put(SandboxProbes.FIELD,
				value.toUpperCase(Locale.ROOT))), "upperCase").isEmpty();
			requireThat(SandboxProbes.value(json.createObjectNode().put(SandboxProbes.FIELD, 1)), "number").isEmpty();
			requireThat(SandboxProbes.value(json.createObjectNode().put(SandboxProbes.FIELD, value)), "valid").
				isEqualTo(Optional.of(value));
		}
	}

	/**
	 * A request that a command sent, with its probe value and the content of its probe file.
	 *
	 * @param id    the request's name
	 * @param value the probe value that the request carries, or empty if it carries none
	 * @param file  what the request's probe file holds, or empty if there is no file
	 */
	private record Probe(String id, Optional<String> value, Optional<String> file)
	{
	}

	/**
	 * The CAT session directory of a harness session whose commands send requests to its request server, and the probe
	 * folder that the server created.
	 */
	private static final class Session
	{
		private final Path root;
		private final Path project;
		private final Path directory;
		private final Path requests;
		private final Path probes;
		private final JsonMapper json = JsonMapper.builder().build();
		private final Set<String> answered = new HashSet<>();

		/**
		 * Creates the session.
		 *
		 * @param root    the folder that holds the fixture
		 * @param harness the identifier of the session's harness
		 * @throws IOException if the session's files cannot be created
		 */
		Session(Path root, String harness) throws IOException
		{
			this.root = root;
			this.project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project\n");
			this.directory = Files.createDirectories(project.resolve(SessionDirectory.ROOT).resolve(SESSION_ID));
			Path configuration = root.resolve("configuration");
			ObjectNode marker = json.createObjectNode().put("harness", harness).
				put("configuration_directory", configuration.toString()).put("created_at", Instant.EPOCH.toString());
			marker.putArray("transcripts").add(SESSION_ID + ".jsonl");
			Files.write(directory.resolve("session.json"), json.writeValueAsBytes(marker));
			this.requests = Files.createDirectory(directory.resolve(RequestServer.REQUESTS));
			Files.createDirectory(directory.resolve("responses"));
			this.probes = Files.createDirectories(SessionDirectory.sandboxProbes(configuration, SESSION_ID));
		}

		/**
		 * Sends a launch as a runner launcher does, and refuses it.
		 *
		 * @param probes receives the launch's probe
		 * @param extra  further options of the launch
		 * @throws IOException if the launch cannot be sent
		 */
		void launch(List<Probe> probes, String... extra) throws IOException
		{
			List<String> arguments = new ArrayList<>(List.of("--project", project.toString(), "--model", "haiku",
				"--effort", "low"));
			arguments.addAll(List.of(extra));
			try (FileChannel channel = openServerLock();
			     FileLock _ = channel.lock())
			{
				int status = SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, "claude",
					arguments.toArray(String[]::new), new StringReader(RECORDS), requests,
					Files.createDirectories(root.resolve("results")), refusing(probes), new ByteArrayOutputStream(),
					new PrintWriter(new StringWriter(), true));
				requireThat(status, "status").isNotEqualTo(0);
			}
		}

		/**
		 * Sends a trial as the prompt optimizer does, and refuses it.
		 *
		 * @param probes receives the trial's probe
		 * @throws IOException if the trial cannot be sent
		 */
		void trial(List<Probe> probes) throws IOException
		{
			Path artifact = Files.createDirectories(root.resolve("artifact"));
			try (FileChannel channel = openServerLock();
			     FileLock _ = channel.lock())
			{
				SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "The prompt optimizer", "claude",
					artifact, List.of("--project", project.toString(), "--results",
						root.resolve("trial-results").toString(), "--model", "haiku", "--effort", "low",
						RunnerArguments.OPTIMIZER_SESSION_OPTION), new StringReader(RECORDS), new StringWriter(),
					requests, refusing(probes));
				throw new AssertionError("The refused trial completed");
			}
			catch (IOException _)
			{
				// The fixture refuses every request
			}
		}

		/**
		 * Sends a request as {@code request-session} does outside a nested session, and refuses it.
		 *
		 * @param probes receives the request's probe
		 * @throws IOException if the request cannot be sent
		 */
		void requestSession(List<Probe> probes) throws IOException
		{
			Path prompt = Files.writeString(root.resolve("prompt"), "hello");
			int status = SessionRequestCli.execute(new String[]{"--harness", "claude", "--project", project.toString(),
					"--prompt", prompt.toString(), "--model", "haiku", "--effort", "low"}, requests,
				Path.of("/dev/null"), RequestLimits.UNBOUNDED, new ManualClock(Instant.EPOCH), refusing(probes),
				new PrintWriter(new StringWriter(), true));
			requireThat(status, "status").isEqualTo(2);
		}

		/**
		 * Returns a pause that reads the one request that waits, records its probe and refuses it.
		 *
		 * @param probes receives the request's probe
		 * @return the pause
		 */
		Pause refusing(List<Probe> probes)
		{
			return () ->
			{
				Optional<String> waiting = waiting();
				if (waiting.isEmpty())
					return;
				String id = waiting.get();
				probes.add(probe(id));
				Path response = Files.createDirectories(directory.resolve("responses").resolve(id));
				json.writeValue(response.resolve("response.json").toFile(), json.createObjectNode().
					put("status", "refused").put("reason", "The fixture refuses every request"));
			};
		}

		/**
		 * Opens the file that a session's request server locks while it serves the session.
		 *
		 * @return the channel on which a fake server takes the lock
		 * @throws IOException if the file cannot be opened
		 */
		private FileChannel openServerLock() throws IOException
		{
			return FileChannel.open(directory.resolve(RequestServer.LOCK_FILE), StandardOpenOption.CREATE,
				StandardOpenOption.WRITE);
		}

		/**
		 * Returns the name of the request that waits for a response: one that the fixture has not answered. A command
		 * removes its response once it reads it, while its archive stays because no server takes it.
		 *
		 * @return the request's name, or empty if no request waits
		 * @throws IOException if the directory cannot be listed
		 */
		private Optional<String> waiting() throws IOException
		{
			try (Stream<Path> files = Files.list(requests))
			{
				return files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".tar")).
					map(name -> name.substring(0, name.length() - ".tar".length())).
					filter(id -> !answered.contains(id)).findFirst();
			}
		}

		/**
		 * Reads the probe of a published request: the value in its manifest and the content of its probe file. The request
		 * no longer counts as waiting, since its archive stays where no server takes it.
		 *
		 * @param id the request's name
		 * @return the probe
		 * @throws IOException if the request cannot be read
		 */
		Probe probe(String id) throws IOException
		{
			answered.add(id);
			Map<String, String> entries = new HashMap<>();
			try (InputStream bytes = Files.newInputStream(requests.resolve(id + ".tar"));
			     TarArchiveInputStream archive = new TarArchiveInputStream(bytes))
			{
				for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
					entries.put(entry.getName(), new String(archive.readNBytes(65_536), StandardCharsets.UTF_8));
			}
			JsonNode manifest = json.readTree(entries.get("request.json"));
			Optional<String> value = SandboxProbes.value(manifest);
			Path file = probes.resolve(id);
			Optional<String> content = Optional.empty();
			if (Files.exists(file))
				content = Optional.of(Files.readString(file));
			return new Probe(id, value, content);
		}
	}
}
