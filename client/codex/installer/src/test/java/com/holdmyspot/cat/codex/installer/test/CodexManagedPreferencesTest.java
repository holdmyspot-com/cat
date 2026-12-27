package com.holdmyspot.cat.codex.installer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Launch;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Session;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WriteGrant;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Verifies that the grants and denials that Codex's managed layer holds on macOS, a property list that carries the
 * layer's TOML as base64 text, are read as part of the session's configuration, and that a property list that cannot
 * be read is a problem that names the file.
 */
public final class CodexManagedPreferencesTest
{
	/**
	 * The TOML that {@link #RECORDED_BINARY} and {@link #RECORDED_XML} hold under {@code config_toml_base64}: the
	 * workspace-write mode without the {@code /tmp} and {@code TMPDIR} grants.
	 */
	private static final String RECORDED_TOML = """
		sandbox_mode = "workspace-write"
		[sandbox_workspace_write]
		exclude_slash_tmp = true
		exclude_tmpdir_env_var = true
		""";
	/**
	 * A binary property list as Python's {@code plistlib} writes it, with the key of the managed layer between values
	 * of every type that a property list holds, a nested dictionary that repeats the key, and a non-ASCII string.
	 */
	private static final String RECORDED_BINARY =
		"YnBsaXN0MDDaAQIDBAUGBwgJCgsMDRASExQVFhdUQmxvYldFbmFibGVkVU5hbWVzVk5lc3RlZFVSYXRpb1VTdGFtcFdWZXJzaW9u" +
		"VFdpZGVfEBJjb25maWdfdG9tbF9iYXNlNjRfEBhyZXF1aXJlbWVudHNfdG9tbF9iYXNlNjRCAAEJog4PUWFRYtEJEVxub3QgdGhp" +
		"cyBvbmUjP/gAAAAAAAAzQcheJaAAAAAQAWYAYwBhAGYA6QAgJxNfEJhjMkZ1WkdKdmVGOXRiMlJsSUQwZ0luZHZjbXR6Y0dGalpT" +
		"MTNjbWwwWlNJS1czTmhibVJpYjNoZmQyOXlhM053WVdObFgzZHlhWFJsWFFwbGVHTnNkV1JsWDNOc1lYTm9YM1J0Y0NBOUlIUnlk" +
		"V1VLWlhoamJIVmtaVjkwYlhCa2FYSmZaVzUyWDNaaGNpQTlJSFJ5ZFdVS18QTFlXeHNiM2RsWkY5ellXNWtZbTk0WDIxdlpHVnpJ" +
		"RDBnV3lKeVpXRmtMVzl1YkhraUxDQWlkMjl5YTNOd1lXTmxMWGR5YVhSbElsMEsACAAdACIAKgAwADcAPQBDAEsAUABlAIAAgwCE" +
		"AIcAiQCLAI4AmwCkAK0ArwC8AVcAAAAAAAACAQAAAAAAAAAYAAAAAAAAAAAAAAAAAAABpg==";
	/**
	 * An XML property list as Python's {@code plistlib} writes it, with the same content as {@link #RECORDED_BINARY}.
	 */
	private static final String RECORDED_XML = """
		<?xml version="1.0" encoding="UTF-8"?>
		<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
		<plist version="1.0">
		<dict>
			<key>Blob</key>
			<data>
			AAE=
			</data>
			<key>Enabled</key>
			<true/>
			<key>Names</key>
			<array>
				<string>a</string>
				<string>b</string>
			</array>
			<key>Nested</key>
			<dict>
				<key>config_toml_base64</key>
				<string>not this one</string>
			</dict>
			<key>Ratio</key>
			<real>1.5</real>
			<key>Stamp</key>
			<date>2026-11-29T12:00:00Z</date>
			<key>Version</key>
			<integer>1</integer>
			<key>Wide</key>
			<string>café ✓</string>
			<key>config_toml_base64</key>
			<string>c2FuZGJveF9tb2RlID0gIndvcmtzcGFjZS13cml0ZSIKW3NhbmRib3hfd29ya3NwYWNlX3dyaXRlXQpleGNs\
		dWRlX3NsYXNoX3RtcCA9IHRydWUKZXhjbHVkZV90bXBkaXJfZW52X3ZhciA9IHRydWUK</string>
			<key>requirements_toml_base64</key>
			<string>YWxsb3dlZF9zYW5kYm94X21vZGVzID0gWyJyZWFkLW9ubHkiLCAid29ya3NwYWNlLXdyaXRlIl0K</string>
		</dict>
		</plist>
		""";

	/**
	 * Creates the test.
	 */
	public CodexManagedPreferencesTest()
	{
	}

	/**
	 * A recorded binary property list gives the layer that it holds: the session gets no {@code /tmp} or {@code TMPDIR}
	 * grant that it gets without the file, and the problems are empty.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsARecordedBinaryPropertyList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Path preferences = fixture.preferences.resolve("com.openai.codex.plist");

			SandboxWrites without = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(fixture.hasGrantAt(without, fixture.slashTmp), "slashTmpWithout").isTrue();
			requireThat(fixture.hasGrantAt(without, fixture.tmpdir), "tmpdirWithout").isTrue();

			Files.write(preferences, Base64.getDecoder().decode(RECORDED_BINARY));

			SandboxWrites with = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(fixture.grantAt(with, fixture.project).possible(), "project").isFalse();
			requireThat(fixture.hasGrantAt(with, fixture.slashTmp), "slashTmp").isFalse();
			requireThat(fixture.hasGrantAt(with, fixture.tmpdir), "tmpdir").isFalse();
			requireThat(with.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A recorded XML property list, with its document type declaration and values of every type, gives the layer that
	 * it holds, and a dictionary nested in it that repeats the key is not the layer.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsARecordedXmlPropertyList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Path preferences = fixture.write(fixture.preferences.resolve("com.openai.codex.plist"), RECORDED_XML);

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
			requireThat(fixture.hasGrantAt(writes, fixture.slashTmp), "slashTmp").isFalse();
			requireThat(fixture.hasGrantAt(writes, fixture.tmpdir), "tmpdir").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The recorded property lists hold the TOML that the tests expect, so that the expectations above follow from the
	 * file and not from the reader.
	 */
	@Test
	public void recordedListsHoldTheSameLayer()
	{
		// Requirement: R-I55
		String encoded = base64(RECORDED_TOML);
		requireThat(RECORDED_XML, "xml").contains("<string>" + encoded + "</string>");
		String binary = new String(Base64.getDecoder().decode(RECORDED_BINARY), StandardCharsets.ISO_8859_1);
		requireThat(binary, "binary").contains(encoded);
	}

	/**
	 * The managed layer holds the highest precedence: it replaces the {@code writable_roots} of the machine-wide
	 * {@code managed_config.toml}, of the user's configuration and of a {@code -c} override, and its grant names the
	 * property list.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void managedPreferencesOutrankEveryOtherLayer() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path user = fixture.root.resolve("user-tools");
			Path managedFile = fixture.root.resolve("managed-file-tools");
			Path flagged = fixture.root.resolve("flagged-tools");
			Path preferencesRoot = fixture.root.resolve("preferences-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + toml(user) + "]\n");
			fixture.write(fixture.systemFolder.resolve("managed_config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + toml(managedFile) + "]\n");
			Path preferences = fixture.writePlist("com.openai.codex.plist", "[sandbox_workspace_write]\n" +
				"writable_roots = [" + toml(preferencesRoot) + "]\n");
			Launch launch = new Launch(List.of("sandbox_workspace_write.writable_roots=[" + toml(flagged) + "]"),
				Optional.empty(), Optional.empty(), false, List.of(), false);

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences), launch));

			WriteGrant grant = fixture.grantAt(writes, preferencesRoot);
			requireThat(grant.possible(), "possible").isFalse();
			requireThat(grant.setting(), "setting").contains("writable_roots").contains(preferences.toString());
			requireThat(fixture.hasGrantAt(writes, user), "user").isFalse();
			requireThat(fixture.hasGrantAt(writes, managedFile), "managedFile").isFalse();
			requireThat(fixture.hasGrantAt(writes, flagged), "flagged").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The managed layer's sandbox mode outranks the user's: a {@code read-only} mode in the property list leaves no
	 * grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void managedModeDecidesTheSandbox() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Path preferences = fixture.writePlist("com.openai.codex.plist", "sandbox_mode = \"read-only\"\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(writes.grants(), "grants").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The managed layer's permissions profile gives its grants and its denials, and a profile that it selects with
	 * {@code default_permissions} outranks the user's selection.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsGrantsAndDenialsOfAManagedProfile() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("managed-profile-tools");
			Path secret = tools.resolve("secret");
			Path userTools = fixture.root.resolve("user-profile-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \"user\"\n" +
				"[permissions.user.filesystem]\n\":root\" = \"read\"\n" + toml(userTools) + " = \"write\"\n");
			Path preferences = fixture.writePlist("com.openai.codex.plist", "default_permissions = \"managed\"\n" +
				"[permissions.managed.filesystem]\n\":root\" = \"read\"\n" + toml(tools) + " = \"write\"\n" +
				toml(secret) + " = \"none\"\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isFalse();
			requireThat(grant.setting(), "setting").contains("permissions.managed.filesystem").
				contains(preferences.toString());
			requireThat(writes.denials().contains(secret), "secretDenied").isTrue();
			requireThat(fixture.hasGrantAt(writes, userTools), "user").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * When CAT cannot read the session's command line, the property list's grants are still reported, as possible
	 * grants that name the file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsManagedGrantsWithoutLaunch() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("managed-tools");
			Path preferences = fixture.writePlist("com.openai.codex.plist", "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + toml(tools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(List.of(preferences), Optional.empty()));

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isTrue();
			requireThat(grant.setting(), "setting").contains(preferences.toString());
		}
	}

	/**
	 * A relative {@code writable_roots} entry of the property list is relative to Codex's home, as Codex resolves it,
	 * and a {@code ~/} entry is relative to the user's home, and both are certain grants.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void relativeManagedRootIsRelativeToCodexHome() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path preferences = fixture.writePlist("com.openai.codex.plist", "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [\"relative-tools\", \"~/home-tools\"]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(fixture.grantAt(writes, fixture.codexHome.resolve("relative-tools")).possible(), "relative").
				isFalse();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("home-tools")).possible(), "home").isFalse();
			requireThat(fixture.hasGrantAt(writes, fixture.project.resolve("relative-tools")), "workingDirectory").
				isFalse();
		}
	}

	/**
	 * A property list that CAT cannot read, whether the file is not a property list, the value is not base64 text, the
	 * text is not TOML, the key holds another type, or the file is not a dictionary, is a problem that says CAT could
	 * not read the file and names it, and the grants that CAT can read are still reported.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesAPropertyListThatCannotBeRead() throws IOException
	{
		// Requirement: R-I55
		String xmlHead = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\">\n";
		List<String> malformed = List.of(
			"not a property list",
			"",
			xmlHead + "<dict><key>config_toml_base64</key><string>***</string></dict>\n</plist>\n",
			xmlHead + "<dict><key>config_toml_base64</key><string>" + base64("this is = = not toml") +
				"</string></dict>\n</plist>\n",
			xmlHead + "<dict><key>config_toml_base64</key><integer>7</integer></dict>\n</plist>\n",
			xmlHead + "<dict><key>config_toml_base64</key><data>AAE=</data></dict>\n</plist>\n",
			xmlHead + "<array><string>x</string></array>\n</plist>\n",
			xmlHead + "<dict><key>config_toml_base64</key>\n</plist>\n",
			"bplist00" + "\u0000".repeat(8));
		for (String content : malformed)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = new Fixture(cleanup);
				Path tools = fixture.root.resolve("user-tools");
				fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
					"[sandbox_workspace_write]\nwritable_roots = [" + toml(tools) + "]\n");
				Path preferences = fixture.write(fixture.preferences.resolve("com.openai.codex.plist"), content);

				SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

				String problems = String.join("\n", writes.problems());
				requireThat(problems, "problems").contains("could not read").contains(preferences.toString());
				requireThat(fixture.hasGrantAt(writes, tools), "tools").isTrue();
			}
		}
	}

	/**
	 * A property list does not make CAT read another file: an external entity that names a file whose content is a
	 * managed layer grants nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void doesNotResolveExternalEntities() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("entity-tools");
			Path layer = fixture.write(fixture.root.resolve("layer.txt"), base64("sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + toml(tools) + "]\n"));
			Path preferences = fixture.write(fixture.preferences.resolve("com.openai.codex.plist"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist [<!ENTITY layer SYSTEM \"" +
					layer.toUri() + "\">]>\n<plist version=\"1.0\"><dict><key>config_toml_base64</key>" +
					"<string>&layer;</string></dict></plist>\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(fixture.hasGrantAt(writes, tools), "tools").isFalse();
		}
	}

	/**
	 * A file that does not exist, and a property list that holds no managed configuration, are no layer and no problem,
	 * because most Macs hold neither.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void absentLayerIsNoProblem() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("user-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + toml(tools) + "]\n");
			Path absent = fixture.preferences.resolve("com.openai.codex.plist");
			Path other = fixture.write(fixture.preferences.resolve("other.plist"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict><key>Version</key>" +
					"<integer>1</integer></dict></plist>\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(absent, other)));

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Codex reads the layer with {@code CFPreferencesCopyAppValue}, which takes the first file in macOS's search order
	 * that holds the key: a file that holds none passes to the next one, a file that holds a layer hides the later
	 * ones, and a later file is not read once an earlier one answers.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void firstFileThatHoldsTheLayerWins() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path first = fixture.root.resolve("first-tools");
			Path second = fixture.root.resolve("second-tools");
			Path empty = fixture.write(fixture.preferences.resolve("empty.plist"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict/></plist>\n");
			Path absent = fixture.preferences.resolve("absent.plist");
			Path machine = fixture.writePlist("com.openai.codex.plist", "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + toml(first) + "]\n");
			Path user = fixture.writePlist("user/com.openai.codex.plist", "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + toml(second) + "]\n");
			Path malformed = fixture.write(fixture.preferences.resolve("malformed.plist"), "not a property list");

			SandboxWrites winner = CodexWriteGrants.read(fixture.known(List.of(absent, empty, machine, user, malformed)));

			requireThat(fixture.grantAt(winner, first).possible(), "first").isFalse();
			requireThat(fixture.hasGrantAt(winner, second), "second").isFalse();
			requireThat(winner.problems(), "problems").isEmpty();

			SandboxWrites fallback = CodexWriteGrants.read(fixture.known(List.of(absent, empty, user, machine)));

			requireThat(fixture.grantAt(fallback, second).possible(), "fallbackSecond").isFalse();
			requireThat(fixture.hasGrantAt(fallback, first), "fallbackFirst").isFalse();
		}
	}

	/**
	 * The files that Codex's preference lookup reads, in the order that macOS searches them: the user's managed
	 * preferences, the machine's managed preferences, the user's per-host preferences, the user's preferences and the
	 * machine's preferences.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listsPreferenceFilesInSearchOrder() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path byHost = fixture.userHome.resolve("Library/Preferences/ByHost");
			Files.createDirectories(byHost);
			Path hostB = Files.createFile(byHost.resolve("com.openai.codex.B0B0.plist"));
			Path hostA = Files.createFile(byHost.resolve("com.openai.codex.A0A0.plist"));
			Files.createFile(byHost.resolve("com.example.other.A0A0.plist"));

			List<Path> files = CodexWriteGrants.managedPreferences("someone", fixture.userHome);

			if (Platform.current().isWindows())
			{
				requireThat(files, "files").isEmpty();
				return;
			}
			requireThat(files, "files").isEqualTo(List.of(
				Path.of("/Library/Managed Preferences/someone/com.openai.codex.plist"),
				Path.of("/Library/Managed Preferences/com.openai.codex.plist"),
				hostA, hostB,
				fixture.userHome.resolve("Library/Preferences/com.openai.codex.plist"),
				Path.of("/Library/Preferences/com.openai.codex.plist")));
		}
	}

	/**
	 * Whitespace around the base64 text, as an administrator's tool may leave in the value, is ignored, as Codex trims
	 * the value before it decodes it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void ignoresWhitespaceAroundTheEncodedLayer() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Path preferences = fixture.write(fixture.preferences.resolve("com.openai.codex.plist"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict>" +
					"<key>config_toml_base64</key><string>\n\t  " + base64(RECORDED_TOML) + " \r\n</string>" +
					"</dict></plist>\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(List.of(preferences)));

			requireThat(fixture.hasGrantAt(writes, fixture.slashTmp), "slashTmp").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Quotes a path as a TOML string.
	 *
	 * @param path the path
	 * @return the quoted path
	 */
	private static String toml(Path path)
	{
		return "\"" + path.toString().replace("\\", "\\\\") + "\"";
	}

	/**
	 * Encodes text as base64.
	 *
	 * @param text the text
	 * @return the encoded text
	 */
	private static String base64(String text)
	{
		return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * The folders of one session.
	 */
	private static final class Fixture
	{
		private final Path root;
		private final Path userHome;
		private final Path codexHome;
		private final Path systemFolder;
		private final Path preferences;
		private final Path project;
		private final Path slashTmp;
		private final Path tmpdir;

		/**
		 * Creates the folders.
		 *
		 * @param cleanup removes the temporary folder
		 * @throws IOException if the folders cannot be created
		 */
		private Fixture(TemporaryDirectories cleanup) throws IOException
		{
			this.root = cleanup.add(Files.createTempDirectory("codex-managed-preferences-")).toRealPath();
			this.userHome = Files.createDirectories(root.resolve("home/user"));
			this.codexHome = Files.createDirectories(userHome.resolve(".codex"));
			this.systemFolder = Files.createDirectories(root.resolve("etc-codex"));
			this.preferences = Files.createDirectories(root.resolve("Library/Managed Preferences"));
			this.project = Files.createDirectories(root.resolve("project"));
			this.slashTmp = Files.createDirectories(root.resolve("slash-tmp"));
			this.tmpdir = Files.createDirectories(root.resolve("tmpdir"));
		}

		/**
		 * Writes a file, creating its folder.
		 *
		 * @param file    the file
		 * @param content the content
		 * @return the file
		 * @throws IOException if the file cannot be written
		 */
		private Path write(Path file, String content) throws IOException
		{
			Files.createDirectories(file.getParent());
			Files.writeString(file, content);
			return file;
		}

		/**
		 * Writes an XML property list that holds a managed layer.
		 *
		 * @param name the file's path below the preferences folder
		 * @param toml the layer's TOML
		 * @return the file
		 * @throws IOException if the file cannot be written
		 */
		private Path writePlist(String name, String toml) throws IOException
		{
			return write(preferences.resolve(name), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
				"<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" " +
				"\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\">\n<dict>\n" +
				"\t<key>config_toml_base64</key>\n\t<string>" + base64(toml) + "</string>\n</dict>\n</plist>\n");
		}

		/**
		 * Returns a session whose command line is known.
		 *
		 * @param files the files of the managed preferences
		 * @return the session
		 */
		private Session known(List<Path> files)
		{
			return session(files, Optional.of(new Launch(List.of(), Optional.empty(), Optional.empty(), false, List.of(),
				false)));
		}

		/**
		 * Returns a session that was started with options.
		 *
		 * @param files  the files of the managed preferences
		 * @param launch the options
		 * @return the session
		 */
		private Session known(List<Path> files, Launch launch)
		{
			return session(files, Optional.of(launch));
		}

		/**
		 * Returns a session.
		 *
		 * @param files  the files of the managed preferences
		 * @param launch the command line options, or empty if CAT cannot read them
		 * @return the session
		 */
		private Session session(List<Path> files, Optional<Launch> launch)
		{
			return new Session(CodexSystemFolder.at(systemFolder), files, codexHome, userHome, project,
				Map.of("TMPDIR", tmpdir.toString()), Optional.of(slashTmp), launch, List.of(),
				CodexReleaseFacts.select(null));
		}

		/**
		 * Indicates whether a grant names exactly a folder.
		 *
		 * @param writes the writes
		 * @param folder the folder
		 * @return {@code true} if a grant's path is the folder
		 */
		private boolean hasGrantAt(SandboxWrites writes, Path folder)
		{
			return writes.grants().stream().anyMatch(grant -> grant.path().equals(folder));
		}

		/**
		 * Returns the grant at a folder, requiring it to exist.
		 *
		 * @param writes the writes
		 * @param folder the folder
		 * @return the grant whose path is the folder
		 */
		private WriteGrant grantAt(SandboxWrites writes, Path folder)
		{
			return writes.grants().stream().filter(grant -> grant.path().equals(folder)).findFirst().
				orElseThrow(() -> new AssertionError("No grant at " + folder + " among " + writes.grants()));
		}
	}
}
