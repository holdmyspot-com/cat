package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.PluginCopyRecords;
import com.holdmyspot.cat.common.runner.RequestArchive;
import com.holdmyspot.cat.common.runner.RequestLimits;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.test.WindowsJunctions;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.ServerSocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests file submission, bounded waiting, and resuming a request through {@link SessionRequestCli}.
 */
public final class SessionRequestCliTest
{
	/**
	 * Creates the test.
	 */
	public SessionRequestCliTest()
	{
	}

	/**
	 * Verifies that a submission becomes a versioned request and times out with an actionable await command, and that
	 * waiting again exits 0 for a completed session, 2 for a refused request and 1 for a failed session.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void submitsThenAwaits() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				// The launcher refuses a link anywhere in an input's path, and macOS reaches its temporary directory
				// through /var, a link to /private/var.
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "request-")).toRealPath();
				Path requests = Files.createDirectory(root.resolve("requests"));
				Path project = Files.createDirectory(root.resolve("project"));
				Files.writeString(project.resolve("marker"), "project bytes");
				Files.writeString(project.resolve("long".repeat(40)), "long path bytes");
				Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
				Path second = Files.writeString(root.resolve("second"), "second prompt");
				Path plugin = Files.createDirectory(root.resolve("plugin"));
				Files.writeString(plugin.resolve("plugin.txt"), "plugin bytes");
				ManualClock time = new ManualClock(Instant.EPOCH);
				StringWriter output = new StringWriter();
				int status = SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
					"--prompt", prompt.toString(), "--prompt", second.toString(), "--plugin", plugin.toString(),
					"--model", "model-a", "--effort", "effort-a", "--install-cat"}, requests, time,
					() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(output));
				requireThat(status, "status").isEqualTo(3);
				requireThat(output.toString(), "output").contains("\"$CAT_REQUEST_SESSION\" --await ");
				try (Stream<Path> files = Files.list(requests))
				{
					Path file = files.findFirst().orElseThrow();
					requireThat(file.getFileName().toString(), "archive").endsWith(".tar");
					Map<String, String> entries = new HashMap<>();
					try (InputStream bytes = Files.newInputStream(file);
						TarArchiveInputStream archive = new TarArchiveInputStream(bytes))
					{
						for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
							entries.put(entry.getName(), new String(archive.readNBytes(65_536), StandardCharsets.UTF_8));
					}
					requireThat(entries.get("project/marker"), "project").isEqualTo("project bytes");
					requireThat(entries.get("project/" + "long".repeat(40)), "longPath").isEqualTo("long path bytes");
					requireThat(entries.get("prompts/0"), "first").isEqualTo("prompt bytes");
					requireThat(entries.get("prompts/1"), "second").isEqualTo("second prompt");
					requireThat(entries.get("plugins/0/plugin.txt"), "plugin").isEqualTo("plugin bytes");
					JsonNode request = JsonMapper.builder().build().readTree(entries.get("request.json"));
					requireThat(request.path("format_version").intValue(), "version").isEqualTo(3);
					requireThat(request.path("prompts").get(1).asString(), "promptEntry").isEqualTo("prompts/1");
					requireThat(request.path("install_cat").asBoolean(false), "installCat").isTrue();
					requireThat(request.path("model").asString(), "model").isEqualTo("model-a");
					requireThat(request.path("effort").asString(), "effort").isEqualTo("effort-a");
					String id = file.getFileName().toString().replace(".tar", "");
					Path response = Files.createDirectories(root.resolve("responses").resolve(id)).resolve("response.json");
					Files.writeString(response, "{\"status\":\"completed\"}");
					StringWriter resumed = new StringWriter();
					requireThat(SessionRequestCli.execute(new String[]{"--await", id}, requests, time,
						() ->
						{
							throw new AssertionError("Response exists");
						}, new PrintWriter(resumed)), "resumed").isEqualTo(0);
					requireThat(resumed.toString().strip(), "response").isEqualTo(response.toString());
					Files.writeString(response, "{\"status\":\"refused\"}");
					requireThat(SessionRequestCli.execute(new String[]{"--await", id}, requests, time,
						() ->
						{
							throw new AssertionError("Response exists");
						}, new PrintWriter(new StringWriter())),
						"refused").isEqualTo(2);
					Files.writeString(response, "{\"status\":\"failed\"}");
					requireThat(SessionRequestCli.execute(new String[]{"--await", id}, requests, time,
						() ->
						{
							throw new AssertionError("Response exists");
						}, new PrintWriter(new StringWriter())),
						"failed").isEqualTo(1);
				}
			}
		}
	}

	/**
	 * Verifies that a request names, for each plugin, the folder of its original files: the folder that the command
	 * names, or the folder that CAT recorded when it copied the named folder.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void namesOriginalFolderOfEachPlugin() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "originals-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
			Path own = Files.createDirectory(root.resolve("own-plugin"));
			Path installed = Files.createDirectory(root.resolve("installed-plugin"));
			Path copy = Files.createDirectory(root.resolve("copied-plugin"));
			PluginCopyRecords.recordOriginal(copy, installed);
			ManualClock time = new ManualClock(Instant.EPOCH);

			SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
				"--prompt", prompt.toString(), "--plugin", own.toString(), "--plugin", copy.toString(), "--model", "model-a",
				"--effort", "effort-a"}, requests, time, () -> time.advance(Duration.ofSeconds(300)),
				new PrintWriter(new StringWriter()));

			try (Stream<Path> files = Files.list(requests);
			     InputStream bytes = Files.newInputStream(files.findFirst().orElseThrow());
			     TarArchiveInputStream archive = new TarArchiveInputStream(bytes))
			{
				TarArchiveEntry entry = archive.getNextEntry();
				while (entry != null && !entry.getName().equals("request.json"))
					entry = archive.getNextEntry();
				JsonNode request = JsonMapper.builder().build().readTree(archive.readNBytes(65_536));
				requireThat(request.path("plugin_originals").get(0).asString(), "own").isEqualTo(own.toString());
				requireThat(request.path("plugin_originals").get(1).asString(), "copied").isEqualTo(installed.toString());
			}
		}
	}

	/**
	 * Verifies that a timed-out request prints the PowerShell command that waits for it again.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void printsPowerShellAwaitCommand() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "await-powershell-"));
				Path requests = Files.createDirectory(root.resolve("requests"));
				Files.createDirectories(root.resolve("responses/first/response.json"));
				ManualClock time = new ManualClock(Instant.EPOCH);
				StringWriter output = new StringWriter();
				int status = SessionRequestCli.execute(new String[]{"--await", "first"}, requests,
					SessionRequestAccess.Shell.POWERSHELL, time,
					() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(output));
				requireThat(status, "status").isEqualTo(3);
				requireThat(output.toString(), "output").contains("& $env:CAT_REQUEST_SESSION --await first");
			}
		}
	}

	/**
	 * Verifies that a request that names a file of extra permissions carries the file's writes and hosts, that a
	 * request without the option carries none, and that an invalid file refuses the request before it is published.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void carriesExtraPermissions() throws IOException
	{
		// Requirement: R-I11
		try (TestJvmScope jvm = new TestJvmScope())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "request-")).toRealPath();
				Path requests = Files.createDirectory(root.resolve("requests"));
				Path project = Files.createDirectory(root.resolve("project"));
				Files.writeString(project.resolve("marker"), "project bytes");
				Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
				Path cache = root.resolve("cache");
				Path needs = Files.writeString(root.resolve("needs.json"), "{\"format_version\": 1, \"writes\": [" +
					JsonMapper.builder().build().writeValueAsString(cache.toString()) +
					"], \"hosts\": [\"registry.example.com\"]}");
				Path invalid = Files.writeString(root.resolve("invalid.json"), "{\"format_version\": 1, \"logins\": []}");
				ManualClock time = new ManualClock(Instant.EPOCH);
				List<String> base = List.of("--harness", "harness-a", "--project", project.toString(), "--prompt",
					prompt.toString(), "--model", "model-a", "--effort", "effort-a");

				List<String> withFile = new ArrayList<>(base);
				withFile.addAll(List.of("--extra-permissions", needs.toString()));
				SessionRequestCli.execute(withFile.toArray(String[]::new), requests, time,
					() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(new StringWriter()));
				JsonNode request = manifest(requests);
				requireThat(request.path("extra_permissions").path("writes").get(0).asString(), "write").
					isEqualTo(cache.toString());
				requireThat(request.path("extra_permissions").path("hosts").get(0).asString(), "host").
					isEqualTo("registry.example.com");
				try (Stream<Path> files = Files.list(requests))
				{
					for (Path file : files.toList())
						Files.delete(file);
				}

				SessionRequestCli.execute(base.toArray(String[]::new), requests, time,
					() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(new StringWriter()));
				requireThat(manifest(requests).has("extra_permissions"), "plainHasExtra").isFalse();
				try (Stream<Path> files = Files.list(requests))
				{
					for (Path file : files.toList())
						Files.delete(file);
				}

				List<String> withInvalid = new ArrayList<>(base);
				withInvalid.addAll(List.of("--extra-permissions", invalid.toString()));
				try
				{
					SessionRequestCli.execute(withInvalid.toArray(String[]::new), requests, time,
						() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(new StringWriter()));
					requireThat(false, "invalidAccepted").isTrue();
				}
				catch (IllegalArgumentException e)
				{
					requireThat(e.getMessage(), "message").contains("logins").contains(invalid.toString());
				}
				try (Stream<Path> files = Files.list(requests))
				{
					requireThat(files.count(), "published").isEqualTo(0L);
				}
			}
		}
	}

	/**
	 * Reads the manifest of the only request in a directory.
	 *
	 * @param requests the directory
	 * @return the manifest
	 * @throws IOException if the request cannot be read
	 */
	private static JsonNode manifest(Path requests) throws IOException
	{
		try (Stream<Path> files = Files.list(requests))
		{
			Path file = files.findFirst().orElseThrow();
			try (InputStream bytes = Files.newInputStream(file);
				TarArchiveInputStream archive = new TarArchiveInputStream(bytes))
			{
				for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
				{
					if (entry.getName().equals("request.json"))
						return JsonMapper.builder().build().readTree(archive.readNBytes(65_536));
				}
			}
		}
		throw new AssertionError("The request has no manifest");
	}

	/**
	 * Verifies that a request carries the project as its session sees it, leaving out the null-device placeholders
	 * that the session's sandbox puts over files that it may not read and the empty files that nobody may write, which
	 * the sandbox leaves at absent protected paths while a command runs, and keeping an empty file that someone may
	 * write.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void omitsSandboxPlaceholders() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "placeholder-")).toRealPath();
				Path requests = Files.createDirectory(root.resolve("requests"));
				Path project = Files.createDirectory(root.resolve("project"));
				Files.writeString(project.resolve("marker"), "project bytes");
				// A sandbox mounts the null device itself over each protected file; a second name of one file stands in for
				// it, since creating a device requires administrator rights.
				Path nullDevice = Files.writeString(root.resolve("null-device"), "");
				Files.createLink(project.resolve(".credentials.json"), nullDevice);
				// Requirement: R-I123
				// Outside the sandbox, the sandbox leaves an empty file that nobody may write at an absent protected path
				Files.writeString(project.resolve("empty.md"), "");
				PortableFiles.setReadOnly(Files.writeString(project.resolve(".mcp.json"), ""));
				Path plugin = Files.createDirectory(root.resolve("plugin"));
				Files.writeString(plugin.resolve("plugin.txt"), "plugin bytes");
				PortableFiles.setReadOnly(Files.writeString(plugin.resolve(".bashrc"), ""));
				Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
				ManualClock time = new ManualClock(Instant.EPOCH);
				SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
					"--prompt", prompt.toString(), "--plugin", plugin.toString(), "--model", "model-a", "--effort",
					"effort-a"}, requests, nullDevice,
					RequestLimits.IN_NESTED_SESSION, time,
					() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(new StringWriter()));
				Map<String, String> entries = new HashMap<>();
				try (Stream<Path> files = Files.list(requests);
					InputStream bytes = Files.newInputStream(files.findFirst().orElseThrow());
					TarArchiveInputStream archive = new TarArchiveInputStream(bytes))
				{
					for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
						entries.put(entry.getName(), new String(archive.readNBytes(65_536), StandardCharsets.UTF_8));
				}
				requireThat(entries.get("project/marker"), "project").isEqualTo("project bytes");
				requireThat(entries.keySet(), "entries").doesNotContain("project/.credentials.json").
					contains("project/empty.md");
				requireThat(entries.get("plugins/0/plugin.txt"), "plugin").isEqualTo("plugin bytes");
				if (PortableFiles.hasModes(project))
				{
					requireThat(entries.keySet(), "entries").doesNotContain("project/.mcp.json").
						doesNotContain("plugins/0/.bashrc");
				}
			}
		}
	}

	/**
	 * Verifies that a request carries a project's symbolic link whose target lies inside the project as a link with the
	 * same target, which the receiver extracts as a link that resolves inside the extracted project, and a link whose
	 * target lies outside the project as a link to the real target, even when a link's target is longer than a tar
	 * header holds. The receiver's extracted project links to the targets themselves rather than to copies, the
	 * unpacking reports them, the nested session's copy of the extracted project keeps the links, and the targets stay
	 * unchanged, and the nested session and the extracted request still delete.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void carriesProjectLinks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Files.writeString(root.resolve("outside/notes.md"), "notes");
			Files.writeString(outside.resolve("a.md"), "a");
			Path project = Files.createDirectory(root.resolve("project"));
			Files.writeString(Files.createDirectory(project.resolve("shared")).resolve("guide.md"), "guide");
			Files.createSymbolicLink(Files.createDirectory(project.resolve("docs")).resolve("guide.md"),
				Path.of("../shared/guide.md"));
			Files.createSymbolicLink(project.resolve("alias"), Path.of("shared"));
			// A target longer than a tar header's 100-byte field travels in a long-link header
			Path deep = Path.of("shared", "d".repeat(60), "e".repeat(60));
			Files.writeString(Files.createDirectories(project.resolve(deep)).resolve("deep.md"), "deep");
			Files.createSymbolicLink(project.resolve("deep.md"), deep.resolve("deep.md"));
			Files.createSymbolicLink(project.resolve("notes.md"), Path.of("../outside/notes.md"));
			Files.createSymbolicLink(project.resolve("tree"), outside);
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
			ManualClock time = new ManualClock(Instant.EPOCH);
			SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
					"--prompt", prompt.toString(), "--model", "model-a", "--effort", "effort-a"}, requests,
				root.resolve("absent-null-device"), RequestLimits.IN_NESTED_SESSION, time,
				() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(new StringWriter()));
			Path inputs = Files.createDirectory(root.resolve("inputs"));
			List<Path> outsideTargets;
			try (Stream<Path> files = Files.list(requests))
			{
				outsideTargets = RequestArchive.unpack(files.findFirst().orElseThrow(), inputs,
					RequestLimits.IN_NESTED_SESSION);
			}
			Path notes = root.resolve("outside/notes.md").toRealPath();
			Path tree = outside.toRealPath();
			requireThat(outsideTargets, "outsideTargets").containsExactly(List.of(notes, tree));

			Path copy = inputs.resolve("project");
			for (String name : List.of("docs/guide.md", "alias", "deep.md"))
			{
				requireThat(Files.readSymbolicLink(copy.resolve(name)), name).
					isEqualTo(Files.readSymbolicLink(project.resolve(name)));
				requireThat(copy.resolve(name).toRealPath().startsWith(copy), name + "ResolvesInsideCopy").isTrue();
			}
			requireThat(Files.readString(copy.resolve("alias/guide.md")), "alias").isEqualTo("guide");
			requireThat(Files.readString(copy.resolve("deep.md")), "deep").isEqualTo("deep");
			// The project links to the targets outside it, and the request carries no copy of them
			requireThat(Files.readSymbolicLink(copy.resolve("notes.md")), "notesLink").isEqualTo(notes);
			requireThat(Files.readSymbolicLink(copy.resolve("tree")), "treeLink").isEqualTo(tree);
			requireThat(Files.readString(copy.resolve("notes.md")), "notes").isEqualTo("notes");
			requireThat(Files.readString(copy.resolve("tree/a.md")), "a").isEqualTo("a");
			requireThat(Files.exists(inputs.resolve("link-targets")), "linkTargets").isFalse();

			// The runner copies the extracted project into the nested session, whose project links to the same targets
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(copy, nestedSession);
			Path sessionProject = nestedSession.directory().resolve("project");
			requireThat(Files.readSymbolicLink(sessionProject.resolve("notes.md")), "notesInSession").isEqualTo(notes);
			requireThat(Files.readSymbolicLink(sessionProject.resolve("tree")), "treeInSession").isEqualTo(tree);
			requireThat(NestedSessionManager.outsideLinkTargets(sessionProject), "sandboxTargets").
				containsExactly(List.of(notes, tree));
			requireThat(Files.exists(nestedSession.directory().resolve("link-targets")), "sessionLinkTargets").isFalse();
			requireThat(Files.readString(root.resolve("outside/notes.md")), "target").isEqualTo("notes");
			requireThat(Files.readString(outside.resolve("a.md")), "treeTarget").isEqualTo("a");
			manager.fail(nestedSession, "test cleanup");
			manager.deleteSession(nestedSession);
			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
			requireThat(Files.readString(root.resolve("outside/notes.md")), "targetAfterDelete").isEqualTo("notes");
			TemporaryDirectories.deleteRecursively(inputs);
			requireThat(Files.exists(inputs), "inputs").isFalse();
			requireThat(Files.readString(outside.resolve("a.md")), "treeAfterDelete").isEqualTo("a");
		}
	}

	/**
	 * Verifies that a request that denies reading a path is not packed when its project or its workspace holds a
	 * junction.
	 *
	 * @param folder the packed folder that holds the junction
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "packedFolders")
	public void refusesToPackJunctionWhileReadingDenied(String folder) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "junction-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path workspace = Files.createDirectory(root.resolve("workspace"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path junction = root.resolve(folder).resolve("linked");
			WindowsJunctions.create(junction, outside);
			String records = """
				{"type":"turn","prompt":"task"}
				{"type":"complete"}
				""";
			Pause pause = () ->
			{
				throw new AssertionError("The request was published instead of refused");
			};

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> SessionRequestForwarder.forward("harness-a", new String[]{"--project", project.toString(),
						"--workspace", workspace.toString(), "--deny-read", outside.toString(), "--model", "model-a",
						"--effort", "effort-a"}, new StringReader(records), requests, pause, new ByteArrayOutputStream(),
					new PrintWriter(new StringWriter())));

			requireThat(refusal.getMessage(), "message").contains(junction.toString());
		}
	}

	/**
	 * Returns the folders that a request carries from the requesting session.
	 *
	 * @return their names
	 */
	@DataProvider
	public Object[][] packedFolders()
	{
		return new Object[][]{{"project"}, {"workspace"}};
	}

	/**
	 * Verifies that a request carries the mode of each of the project's own files, so that the requested session's
	 * project and run hold each file with the mode that it has in the requesting session's project: a read-only file
	 * stays a read-only file of the project rather than becoming a copy of a link's target, and an editable file keeps
	 * the permissions of its group and of others.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void carriesFileModes() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "modes-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			Map<String, String> modes = Map.of(
				"shared.md", "rw-r--r--",
				"private.md", "rw-------",
				"read-only.md", "r--------",
				"docs/read-only-shared.md", "r--r--r--",
				"run.sh", "rwxr-x---");
			Files.createDirectory(project.resolve("docs"));
			for (Map.Entry<String, String> file : modes.entrySet())
			{
				Path path = Files.writeString(project.resolve(file.getKey()), file.getKey());
				PortableFiles.setMode(path, PosixFilePermissions.fromString(file.getValue()));
			}
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
			ManualClock time = new ManualClock(Instant.EPOCH);
			SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
					"--prompt", prompt.toString(), "--model", "model-a", "--effort", "effort-a"}, requests,
				root.resolve("absent-null-device"), RequestLimits.IN_NESTED_SESSION, time,
				() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(new StringWriter()));
			Path inputs = Files.createDirectory(root.resolve("inputs"));
			try (Stream<Path> files = Files.list(requests))
			{
				RequestArchive.unpack(files.findFirst().orElseThrow(), inputs, RequestLimits.IN_NESTED_SESSION);
			}
			Path copy = inputs.resolve("project");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(copy, nestedSession);
			Path sessionProject = nestedSession.directory().resolve("project");
			for (String name : modes.keySet())
			{
				Set<PosixFilePermission> expected = PortableFiles.mode(project.resolve(name));
				for (Path received : List.of(copy.resolve(name), sessionProject.resolve(name)))
				{
					requireThat(Files.isRegularFile(received, LinkOption.NOFOLLOW_LINKS), received + "IsFile").isTrue();
					requireThat(PortableFiles.mode(received), received + "Mode").isEqualTo(expected);
					requireThat(Files.readString(received), received + "Content").isEqualTo(name);
				}
			}
			requireThat(Files.exists(inputs.resolve("link-targets")), "linkTargets").isFalse();
			manager.fail(nestedSession, "test cleanup");
			manager.deleteSession(nestedSession);
			TemporaryDirectories.deleteRecursively(inputs);
		}
	}

	/**
	 * Supplies project links that a request refuses to carry.
	 *
	 * @return the name of the link
	 */
	@DataProvider
	public Object[][] refusedProjectLinks()
	{
		return new Object[][]{{"missing"}, {"hidden"}};
	}

	/**
	 * Verifies that packing refuses, naming it, a project's symbolic link whose target does not exist, and one whose
	 * target the session's sandbox hides behind the null device, and publishes no request.
	 *
	 * @param name the name of the link
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "refusedProjectLinks")
	public void refusesUnusableProjectLink(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			// A sandbox mounts the null device itself over each protected file; a regular file stands in for it, since
			// creating a device requires administrator rights.
			Path nullDevice = Files.writeString(root.resolve("null-device"), "");
			Path target = root.resolve("absent.md");
			if (name.equals("hidden"))
				target = nullDevice;
			Files.createSymbolicLink(project.resolve(name), target);
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");

			try
			{
				SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
						"--prompt", prompt.toString(), "--model", "model-a", "--effort", "effort-a"}, requests, nullDevice,
					RequestLimits.IN_NESTED_SESSION, new ManualClock(Instant.EPOCH), Thread::yield,
					new PrintWriter(new StringWriter()));
				throw new AssertionError("The request was published");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("symbolic link " + name + " ").
					contains(target.toString());
			}
			try (Stream<Path> files = Files.list(requests))
			{
				requireThat(files.count(), "publishedOrTemporaryFiles").isEqualTo(0);
			}
		}
	}

	/**
	 * Supplies launcher inputs that must fail before an archive is published.
	 *
	 * @return unsafe or oversized input categories
	 */
	@DataProvider
	public Object[][] unsafeInputs()
	{
		return new Object[][]{{"prompt_link"}, {"ancestor_link"}, {"prompt_size"}, {"file_size"}, {"entry_count"},
			{"total_size"}, {"special_file"}};
	}

	/**
	 * Verifies that packing rejects links anywhere in an input path and special files other than the null device, and
	 * enforces prompt and tree-file bounds.
	 * <p>
	 * The entry-count and total-size cases pack under bounds of 10 entries and 1,000 bytes, so that a few small files
	 * cross them; the per-file and prompt cases use the bounds of every request.
	 *
	 * @param kind the unsafe input category
	 * @throws IOException          if fixture I/O fails or packing rejects the input
	 * @throws InterruptedException if the thread is interrupted while creating a named pipe
	 */
	@Test(dataProvider = "unsafeInputs", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*(symbolic link|special types|bounds).*", timeOut = 30_000)
	public void refusesUnsafeInputs(String kind) throws IOException, InterruptedException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "pack-"));
				Path requests = Files.createDirectory(root.resolve("requests"));
				Path project = Files.createDirectory(root.resolve("project"));
				Path prompt = Files.writeString(root.resolve("prompt"), "prompt");
				if (kind.equals("prompt_link"))
					prompt = Files.createSymbolicLink(root.resolve("linked"), prompt);
				if (kind.equals("ancestor_link"))
					project = Files.createSymbolicLink(root.resolve("linked"), project);
				if (kind.equals("prompt_size") || kind.equals("file_size"))
				{
					Path oversized = prompt;
					long size = 1_048_576;
					if (kind.equals("file_size"))
					{
						oversized = Files.createFile(project.resolve("large"));
						size = 67_108_864;
					}
					try (FileChannel channel = FileChannel.open(oversized, StandardOpenOption.WRITE))
					{
						channel.position(size);
						channel.write(ByteBuffer.wrap(new byte[]{0}));
					}
				}
				if (kind.equals("special_file"))
				{
					// Windows has no named pipes in its file system, and a sandbox may refuse to bind a Unix socket.
					if (Platform.current().isWindows())
					{
						try (ServerSocketChannel socket = ServerSocketChannel.open(StandardProtocolFamily.UNIX))
						{
							socket.bind(UnixDomainSocketAddress.of(project.resolve("socket")));
						}
					}
					else
					{
						try (Process mkfifo = new ProcessBuilder("mkfifo", project.resolve("pipe").toString()).
							redirectErrorStream(true).start())
						{
							requireThat(mkfifo.waitFor(), "mkfifo").isEqualTo(0);
						}
					}
				}
				RequestLimits limits = RequestLimits.IN_NESTED_SESSION;
				if (kind.equals("entry_count"))
				{
					limits = new RequestLimits(10, limits.entryBytes(), limits.totalBytes(), limits.archiveBytes());
					// With the project directory itself, the tree holds one entry more than the bound
					for (int index = 0; index < limits.entries(); ++index)
						Files.createDirectory(project.resolve("empty" + index));
				}
				if (kind.equals("total_size"))
				{
					limits = new RequestLimits(limits.entries(), limits.entryBytes(), 1000, limits.archiveBytes());
					// Each file is within the per-file bound, but together they exceed the total
					for (int index = 0; index < 2; ++index)
						Files.write(project.resolve("large" + index), new byte[600]);
				}

				try
				{
					// The null device is the one a sandbox mounts over each file that the session may not read
					SessionRequestCli.execute(new String[]{"--harness", "harness-a", "--project", project.toString(),
						"--prompt", prompt.toString(), "--model", "model-a", "--effort", "effort-a"}, requests,
						Path.of("/dev/null"), limits,
						new ManualClock(Instant.EPOCH), Thread::yield, new PrintWriter(new StringWriter()));
				}
				finally
				{
					try (Stream<Path> files = Files.list(requests))
					{
						requireThat(files.count(), "publishedOrTemporaryFiles").isEqualTo(0);
					}
				}
			}
		}
	}

	/**
	 * Returns requests that lack a model, an effort or both, each with the start of the refusal.
	 *
	 * @return the profile options of each request and the refusal's expected start
	 */
	@DataProvider
	public Object[][] incompleteProfiles()
	{
		return new Object[][]{{List.of("--effort", "low"), "Missing --model."},
			{List.of("--model", "gpt-6-luna"), "Missing --effort."},
			{List.of(), "Missing --model and --effort."}};
	}

	/**
	 * Verifies that a session request without {@code --model} or {@code --effort} is refused with a message that names
	 * the missing option and where to list the supported values, and publishes no request.
	 *
	 * @param profile  the request's profile options
	 * @param expected the start of the refusal
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "incompleteProfiles")
	public void refusesRequestWithoutProfile(List<String> profile, String expected) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "profile-")).toRealPath();
				Path requests = Files.createDirectory(root.resolve("requests"));
				Path project = Files.createDirectory(root.resolve("project"));
				Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
				List<String> arguments = new ArrayList<>(List.of("--harness", "codex", "--project", project.toString(),
					"--prompt", prompt.toString()));
				arguments.addAll(profile);
				try
				{
					SessionRequestCli.execute(arguments.toArray(String[]::new), requests, new ManualClock(Instant.EPOCH),
						() ->
						{
							throw new AssertionError("The request was published");
						}, new PrintWriter(new StringWriter()));
					throw new AssertionError("The request was not refused");
				}
				catch (IllegalArgumentException e)
				{
					requireThat(e.getMessage(), "message").startsWith(expected).contains("`codex debug models`");
				}
				try (Stream<Path> files = Files.list(requests))
				{
					requireThat(files.count(), "requests").isEqualTo(0);
				}
			}
		}
	}

	/**
	 * Verifies that a request inside a nested session that names the source home or the harness home is refused with
	 * the refusal status before it packs a request, naming the option: the
	 * nested session's runner chooses them for the sessions that it starts.
	 *
	 * @param option the option and its argument
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "sourceHomeOptions")
	public void refusesSourceHomeOptions(List<String> option) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			// Requirement: R-I14
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "source-home-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
			List<String> arguments = new ArrayList<>(List.of("--harness", "harness-a", "--project", project.toString(),
				"--prompt", prompt.toString(), "--model", "model-a", "--effort", "effort-a"));
			arguments.addAll(option);
			StringWriter errors = new StringWriter();

			int status = HarnessRunnerOptions.refusingInvalidArguments(() -> SessionRequestCli.execute(
				arguments.toArray(String[]::new), requests, new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("The request was published");
				}, new PrintWriter(new StringWriter())), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(option.getFirst()).contains("parent runner");
			try (Stream<Path> files = Files.list(requests))
			{
				requireThat(files.count(), "requests").isEqualTo(0);
			}
		}
	}

	/**
	 * Supplies the options that choose a session's credential or harness home, which the parent runner chooses inside a
	 * nested session.
	 *
	 * @return each option with its argument
	 */
	@DataProvider
	public Object[][] sourceHomeOptions()
	{
		return new Object[][]{{List.of("--home", "/home/alice")}, {List.of("--harness-home", "/home/alice/.claude")}};
	}

	/**
	 * Verifies that a request that names the retired option that declared a gateway's class of login is refused with
	 * the refusal status before it packs a request, as any unknown option is, inside a nested session and outside one.
	 *
	 * @param limits the bounds that tell a request inside a nested session from an unbounded one
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "requestLimits")
	public void refusesGatewayLoginClassAsUnknownOption(RequestLimits limits) throws IOException
	{
		// Requirement: R-I118
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "retired-option-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
			String retired = RetiredNames.OPTION;
			String[] arguments = {"--harness", "harness-a", "--project", project.toString(), "--prompt",
				prompt.toString(), "--model", "model-a", "--effort", "effort-a", retired, "subscription"};
			StringWriter errors = new StringWriter();

			int status = HarnessRunnerOptions.refusingInvalidArguments(() -> SessionRequestCli.execute(arguments,
				requests, root.resolve("null-device"), limits, new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("The request was published");
				}, new PrintWriter(new StringWriter())), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("Unsupported option: " + retired);
			try (Stream<Path> files = Files.list(requests))
			{
				requireThat(files.count(), "requests").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a request outside a nested session that names an option that only a runner launcher takes to let
	 * the requested session request sessions is refused before it packs a request, with a message that says that the
	 * launcher starts a session that requests none and names the runner launchers that take the option.
	 *
	 * @param option the option that lets the requested session request sessions
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "sessionRequestOptions")
	public void namesRunnerForSessionRequestOptions(String option) throws IOException
	{
		String message = refusalOf(RequestLimits.UNBOUNDED, option);

		requireThat(message, "message").contains("Unsupported option: " + option).contains("request-session").
			contains("claude-runner").contains("codex-runner").contains("--session-requests <count>");
	}

	/**
	 * Verifies that a request inside a nested session that names such an option is refused before it packs a request,
	 * with a message that says that the parent runner chooses what the requested session may request.
	 *
	 * @param option the option that lets the requested session request sessions
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "sessionRequestOptions")
	public void refusesNestedSessionRequestOptions(String option) throws IOException
	{
		String message = refusalOf(RequestLimits.IN_NESTED_SESSION, option);

		requireThat(message, "message").contains("parent runner chooses").
			contains("Run the request again without " + option);
	}

	/**
	 * Supplies the options that let a requested session request sessions of its own.
	 *
	 * @return each option
	 */
	@DataProvider
	public Object[][] sessionRequestOptions()
	{
		return new Object[][]{{"--session-requests"}, {"--request-depth"}};
	}

	/**
	 * Submits a request that names an option with a value and returns why it is refused.
	 *
	 * @param limits the bounds that tell a request inside a nested session from an unbounded one
	 * @param option the option
	 * @return the message that explains the refusal
	 * @throws IOException if fixture I/O fails
	 */
	private static String refusalOf(RequestLimits limits, String option) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-option-")).toRealPath();
			Path requests = Files.createDirectory(root.resolve("requests"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path prompt = Files.writeString(root.resolve("prompt"), "prompt bytes");
			String[] arguments = {"--harness", "harness-a", "--project", project.toString(), "--prompt",
				prompt.toString(), "--model", "model-a", "--effort", "effort-a", option, "3"};
			StringWriter errors = new StringWriter();

			int status = HarnessRunnerOptions.refusingInvalidArguments(() -> SessionRequestCli.execute(arguments,
				requests, root.resolve("null-device"), limits, new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("The request was published");
				}, new PrintWriter(new StringWriter())), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			try (Stream<Path> files = Files.list(requests))
			{
				requireThat(files.count(), "requests").isEqualTo(0);
			}
			return errors.toString();
		}
	}

	/**
	 * Supplies the bounds of a request inside a nested session and of an unbounded request.
	 *
	 * @return each bound
	 */
	@DataProvider
	public Object[][] requestLimits()
	{
		return new Object[][]{{RequestLimits.IN_NESTED_SESSION}, {RequestLimits.UNBOUNDED}};
	}

	/**
	 * Verifies that awaiting a request returns its response when the response file exists but cannot be read at the
	 * first check and can be read at a later check before the deadline.
	 * <p>
	 * On Windows the broker's freshly moved {@code response.json} can be held open briefly by another process, so the
	 * awaiting session's read fails; some file systems can also briefly show an incomplete document. In the
	 * {@code locked} case a directory at the response path stands for the held file: it exists, and reading it fails.
	 * In the {@code incomplete} case the file holds a truncated document. Between checks, the pause replaces either one
	 * with the broker's response, as the other process releasing the file would.
	 *
	 * @param kind the way the first read fails
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "unreadableResponses")
	public void retriesUnreadableResponse(String kind) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "await-"));
				Path requests = Files.createDirectory(root.resolve("requests"));
				Path response = root.resolve("responses/first/response.json");
				if (kind.equals("locked"))
					Files.createDirectories(response);
				else
					Files.writeString(Files.createDirectories(response.getParent()).resolve("response.json"), "{\"status\":");
				StringWriter output = new StringWriter();
				int status = SessionRequestCli.execute(new String[]{"--await", "first"}, requests,
					new ManualClock(Instant.EPOCH), () ->
					{
						Files.delete(response);
						Files.writeString(response, "{\"status\":\"completed\"}");
					}, new PrintWriter(output));
				requireThat(status, "status").isEqualTo(0);
				requireThat(output.toString().strip(), "output").isEqualTo(response.toString());
			}
		}
	}

	/**
	 * Returns the ways that the first read of an existing response can fail.
	 *
	 * @return {@code locked} for a file that another process holds, {@code incomplete} for a truncated document
	 */
	@DataProvider
	public Object[][] unreadableResponses()
	{
		return new Object[][]{{"locked"}, {"incomplete"}};
	}

	/**
	 * Verifies that awaiting a request whose response file still cannot be read at the deadline times out with the
	 * follow-up command and names the file that could not be read.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void reportsUnreadableResponseAtDeadline() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "await-"));
				Path requests = Files.createDirectory(root.resolve("requests"));
				// A directory at the response path exists, and reading it fails, like a file that another process keeps
				// open.
				Path response = Files.createDirectories(root.resolve("responses/first/response.json"));
				ManualClock time = new ManualClock(Instant.EPOCH);
				StringWriter output = new StringWriter();
				int status = SessionRequestCli.execute(new String[]{"--await", "first"}, requests, time,
					() -> time.advance(Duration.ofSeconds(300)), new PrintWriter(output));
				requireThat(status, "status").isEqualTo(3);
				requireThat(output.toString(), "output").contains("id=first").
					contains("\"$CAT_REQUEST_SESSION\" --await first").contains("unreadable=" + response);
			}
		}
	}

	/**
	 * Verifies that awaiting an existing request rejects submission options.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*--await.*")
	public void rejectsMixedAwaitOptions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "await-"));
				Path requests = Files.createDirectory(root.resolve("requests"));
				Files.writeString(Files.createDirectories(root.resolve("responses/first")).resolve("response.json"),
					"{\"status\":\"completed\"}");
				SessionRequestCli.execute(new String[]{"--await", "first", "--project", root.toString()}, requests,
					new ManualClock(Instant.EPOCH), Thread::yield, new PrintWriter(new StringWriter()));
			}
		}
	}
}
