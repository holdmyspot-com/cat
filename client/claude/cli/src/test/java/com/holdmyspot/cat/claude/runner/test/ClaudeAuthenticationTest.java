package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.credential.ClaudeCredentialFile;
import com.holdmyspot.cat.claude.runner.ClaudeAuthentication;
import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.test.OtherUsersFiles;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link ClaudeAuthentication}.
 */
public final class ClaudeAuthenticationTest
{
	/**
	 * Reads the fixtures' settings files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public ClaudeAuthenticationTest()
	{
	}

	/**
	 * Verifies that a source home whose CAT credential file, {@code .cat/claude/.credentials.json}, its group may read is
	 * refused, naming the file and the permission to clear, without quoting the file.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksCatCredentialFile() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Path file = SourceHomes.catCredential(source, SourceHomes.SECRET);
			SourceHomes.readableByOthers(file);

			requireRefusal(source, file);
		}
	}

	/**
	 * Verifies that a source home is refused when its group and other users may read a key file that an argument of the
	 * source's {@code apiKeyHelper} names by an absolute path, or by a path under {@code ~/}, which names the source
	 * home.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesReadableFilesThatKeyHelperNames() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();

			Path absoluteSource = SourceHomes.create(root, "absolute");
			Path absoluteKey = SourceHomes.secret(root.resolve("keys/absolute-key"));
			SourceHomes.readableByOthers(absoluteKey);
			SourceHomes.settings(absoluteSource, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString("cat " + absoluteKey.toString().replace('\\', '/'))));
			requireRefusal(absoluteSource, absoluteKey);

			Path tildeSource = SourceHomes.create(root, "tilde");
			Path tildeKey = SourceHomes.secret(tildeSource.resolve("secrets/key"));
			SourceHomes.readableByOthers(tildeKey);
			SourceHomes.settings(tildeSource, """
				{"apiKeyHelper": "cat ~/secrets/key"}
				""");
			requireRefusal(tildeSource, tildeKey);
		}
	}

	/**
	 * Verifies that a file that the {@code apiKeyHelper} names, that another user owns and that every user may read, here
	 * {@code /etc/passwd}, is accepted and is not denied to the session's reads, while a key file that the user owns is,
	 * and that both stay among the files that the runner reads and that a requesting session must not be able to change.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void leavesAnotherUsersPublicFileReadable() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows checks the access list of a file whoever owns it");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path systemFile = Path.of("/etc/passwd");
			if (Files.getOwner(systemFile).equals(Files.getOwner(root)))
				throw new SkipException("The user who runs this test owns " + systemFile);
			Path source = SourceHomes.create(root, "system");
			Path key = SourceHomes.secret(source.resolve("key"));
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat /etc/passwd ~/key"}
				""");

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment(root),
				Platform.current(), SourceHomes.PLUGIN);

			HarnessRunnerOptions options = authentication.withDeniedReads(ClaudeRunnerCli.options(new String[]{
				"--artifact", root.resolve("artifact").toString(), "--results", root.resolve("results").toString(),
				"--model", "haiku", "--effort", "low"}, HarnessTemporaryRoot.withoutSession("no session")));
			requireThat(options.deniedReads(), "deniedReads").contains(key).doesNotContain(systemFile);
			requireThat(authentication.secretFiles(), "secretFiles").contains(key).doesNotContain(systemFile);
			requireThat(authentication.sourceFiles(), "sourceFiles").contains(systemFile);
			requireThat(authentication.sourceHomeFiles(), "sourceHomeFiles").contains(systemFile);
		}
	}

	/**
	 * Verifies that a file that the {@code apiKeyHelper} names, that another user owns and that not every user may read,
	 * is accepted, although the user cannot change who may read it, and is kept from the session.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void keepsAnotherUsersPrivateFileFromSession() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows checks the access list of a file whoever owns it");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path privateFile = OtherUsersFiles.findPrivateFile(root).orElseThrow(() ->
				new SkipException("This system has no file of another user that not every user may read"));
			Path source = SourceHomes.create(root, "system");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(privateFile));

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment(root),
				Platform.current(), SourceHomes.PLUGIN);

			HarnessRunnerOptions options = authentication.withDeniedReads(ClaudeRunnerCli.options(new String[]{
				"--artifact", root.resolve("artifact").toString(), "--results", root.resolve("results").toString(),
				"--model", "haiku", "--effort", "low"}, HarnessTemporaryRoot.withoutSession("no session")));
			requireThat(options.deniedReads(), "deniedReads").contains(privateFile);
			requireThat(authentication.secretFiles(), "secretFiles").contains(privateFile);
		}
	}

	/**
	 * Verifies that a source home is refused when its {@code apiKeyHelper} names a symbolic link to a key file, because
	 * anyone who may write the link's folder can change which file holds the key.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesLinkedKeyFileThatKeyHelperNames() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "linked");
			Path link = Files.createSymbolicLink(root.resolve("key-link"), SourceHomes.secret(root.resolve("keys/key")));
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString("cat " + link.toString().replace('\\', '/'))));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				ClaudeAuthentication.read(JSON, named(source), environment(root), Platform.current(), SourceHomes.PLUGIN));

			requireThat(refusal.getMessage(), "message").contains(link + " is a symbolic link").
				doesNotContain(SourceHomes.SECRET);
		}
	}

	/**
	 * Returns helper commands that run a program or a script file: by its path, through an interpreter, or by sourcing
	 * it.
	 *
	 * @return each command, with {@code %s} in place of the file's path
	 */
	@DataProvider
	public static Object[][] helpersThatRunFile()
	{
		return new Object[][]{{"%s"}, {"%s --key"}, {"sh %s"}, {"python3 -u %s"}, {". %s"}, {"env LANG=C %s"}};
	}

	/**
	 * Verifies that a source home is accepted when other users may read the program or script file that its
	 * {@code apiKeyHelper} runs.
	 *
	 * @param helper the command, with {@code %s} in place of the file's path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "helpersThatRunFile")
	public void acceptsReadableFileThatKeyHelperRuns(String helper) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "runs");
			Path script = SourceHomes.secret(root.resolve("bin/print-key"));
			SourceHomes.readableByOthers(script);
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(helper.formatted(script.toString().replace('\\', '/')))));

			ClaudeAuthentication.read(JSON, named(source), environment(root), Platform.current(), SourceHomes.PLUGIN);
		}
	}

	/**
	 * Verifies that a program that the {@code apiKeyHelper} runs by its path is not one of the files that hold a secret
	 * when other users may read it, so that the session's commands may still run it, while one that only its owner may
	 * read is.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void leavesPublicProgramsReadable() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "programs");
			Path publicProgram = SourceHomes.secret(root.resolve("bin/public-program"));
			SourceHomes.readableByOthers(publicProgram);
			Path privateProgram = SourceHomes.secret(root.resolve("bin/private-program"));
			Path key = SourceHomes.secret(root.resolve("keys/key"));
			String helper = "%s %s; %s".formatted(publicProgram, key, privateProgram).replace('\\', '/');
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(helper)));

			requireThat(ClaudeAuthentication.read(JSON, named(source), environment(root), Platform.current(),
				SourceHomes.PLUGIN).secretFiles(), "secretFiles").isEqualTo(List.of(key, privateProgram));
		}
	}

	/**
	 * Verifies that a source {@code settings.json} whose {@code env} holds a token is checked and refused when its group
	 * may read it, while one that holds no token, here only an {@code apiKeyHelper} whose key file only its owner may
	 * read, is accepted at mode {@code 0644}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksSettingsThatHoldToken() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();

			Path tokenSource = SourceHomes.create(root, "token");
			Path tokenSettings = SourceHomes.settings(tokenSource, """
				{"env": {"ANTHROPIC_API_KEY": "%s"}}
				""".formatted(SourceHomes.SECRET));
			SourceHomes.readableByOthers(tokenSettings);
			requireRefusal(tokenSource, tokenSettings);

			Path helperSource = SourceHomes.create(root, "helper");
			SourceHomes.secret(helperSource.resolve("key"));
			Path helperSettings = SourceHomes.settings(helperSource, """
				{"apiKeyHelper": "cat ~/key"}
				""");
			PortableFiles.setMode(helperSettings, PosixFilePermissions.fromString("rw-r--r--"));
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(helperSource),
				environment(root), Platform.current(), SourceHomes.PLUGIN);
			requireThat(authentication.secretFiles(), "secretFiles").isEqualTo(List.of(
				helperSource.resolve("key")));
		}
	}

	/**
	 * Verifies that a source home is refused when its group and other users may read a file under the home folder that
	 * the helper names with a {@code ~} that the shell passes to the program unchanged, because the program may itself
	 * read that {@code ~} as the home folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesReadableFileOfQuotedTilde() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "quoted");
			Path homeFile = SourceHomes.secret(source.resolve("key"));
			SourceHomes.readableByOthers(homeFile);
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat \\"~/key\\""}
				""");

			requireRefusal(source, homeFile);
		}
	}

	/**
	 * Verifies that a file under the home folder that the helper names with a {@code ~} that the shell passes to the
	 * program unchanged is kept from the session.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void hidesHomeFileOfQuotedTilde() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "quoted");
			Path homeFile = SourceHomes.secret(source.resolve("key"));
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat \\"~/key\\""}
				""");

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment(root),
				Platform.current(), SourceHomes.PLUGIN);

			requireThat(authentication.secretFiles(), "secretFiles").contains(homeFile);
		}
	}

	/**
	 * Returns helpers that attach the path of a key file to a short option.
	 *
	 * @return each helper, with {@code %s} in place of the key file's absolute path
	 */
	@DataProvider
	public static Object[][] attachedKeyFiles()
	{
		return new Object[][]{{"cat -F%s"}, {"cat -F~/key"}};
	}

	/**
	 * Verifies that a key file whose path the helper attaches to a short option is checked as one that others may not
	 * read and is kept from the session.
	 *
	 * @param command the helper's command, with {@code %s} in place of the key file's absolute path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "attachedKeyFiles")
	public void checksKeyFileAttachedToOption(String command) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "attached");
			Path key = SourceHomes.secret(source.resolve("key"));
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command.formatted(key.toString().replace('\\', '/')))));

			requireThat(ClaudeAuthentication.read(JSON, named(source), environment(root), Platform.current(),
				SourceHomes.PLUGIN).secretFiles(), "secretFiles").contains(key);

			SourceHomes.readableByOthers(key);
			requireRefusal(source, key);
		}
	}

	/**
	 * Returns helper commands that name a key file by a relative path, each with the file's path below the folder that
	 * the helper runs in.
	 *
	 * @return the commands and the files
	 */
	@DataProvider
	public static Object[][] relativeKeyFiles()
	{
		return new Object[][]
		{
			// A path below the folder that the helper runs in
			{"cat keys/api.key", "keys/api.key"},
			{"cat ./keys/api.key", "keys/api.key"},
			// A folder literally named ~, which the shell does not expand after ./ or inside quotes
			{"cat ./~/key", "~/key"},
			{"cat \"~/key\"", "~/key"}
		};
	}

	/**
	 * Verifies that a key file of the session's project that the helper names by a relative path is kept from the session
	 * when its owner alone may read it, and that the launch is refused when its group and other users may.
	 *
	 * @param command the helper's command
	 * @param file    the key file's path below the project
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativeKeyFiles")
	public void checksKeyFileNamedByRelativePath(String command, String file) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "relative");
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = SourceHomes.secret(project.resolve(file));
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));

			requireThat(trusted(root, source, project).secretFiles(), "secretFiles").contains(key);

			SourceHomes.readableByOthers(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> trusted(root, source, project));
			requireThat(refusal.getMessage(), "message").contains(key.toString()).doesNotContain(SourceHomes.SECRET);
			for (String reason : SourceHomes.readableByOthersReasons())
				requireThat(refusal.getMessage(), "message").contains(reason);
		}
	}

	/**
	 * Verifies that a relative word of the helper that names no file of the project, or that names a folder, adds no
	 * file that the session must keep from its commands.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void ignoresRelativeWordThatNamesNoFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "relative");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createDirectories(project.resolve("keys"));
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat keys/missing keys"}
				""");

			requireThat(trusted(root, source, project).secretFiles(), "secretFiles").isEmpty();
		}
	}

	/**
	 * Returns helper commands that read a value from a password store, each with a word by which the command names what
	 * it reads.
	 *
	 * @return the commands and the words
	 */
	@DataProvider
	public static Object[][] keyStoreItems()
	{
		return new Object[][]
		{
			{"security find-generic-password -s claude -w", "claude"},
			// A value written together with its option
			{"security find-generic-password -sclaude -w", "claude"},
			{"security find-internet-password -a me -s claude -w", "claude"},
			{"secret-tool lookup service client", "client"},
			{"op item get anthropic", "anthropic"},
			{"op read --account team op://vault/key", "team"}
		};
	}

	/**
	 * Verifies that a word by which a password store's command names what it reads is not read as a relative path, so
	 * that a file of the project with that name is neither checked nor kept from the session.
	 *
	 * @param command the helper's command
	 * @param item    the word
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyStoreItems")
	public void ignoresItemNameOfKeyStore(String command, String item) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "store");
			Path project = Files.createDirectories(root.resolve("project"));
			SourceHomes.readableByOthers(SourceHomes.secret(project.resolve(item)));
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));

			requireThat(trusted(root, source, project).secretFiles(), "secretFiles").isEmpty();
		}
	}

	/**
	 * Verifies that a sandboxed requesting session may write the project that holds a file named as what a password
	 * store's command reads, because the command does not read that file.
	 *
	 * @param command the helper's command
	 * @param item    the word
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyStoreItems")
	public void acceptsItemNameInWritableProject(String command, String item) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "store");
			Path project = Files.createDirectories(root.resolve("project"));
			SourceHomes.secret(project.resolve(item));
			Path programs = helperPrograms(root.resolve("programs"));
			// The zero byte makes the file read as a native program rather than a script that starts another one
			Path program = Files.writeString(program(programs, command.substring(0, command.indexOf(' '))), "native\0");
			requireThat(program.toFile().setExecutable(true), "executable").isTrue();
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));
			ParentPolicy requester = new ParentWrites(List.of(project), List.of(), List.of(), Set.of()).asParentPolicy();

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source),
				environment(root, programs), Platform.current(), SourceHomes.PLUGIN).
				withTrustedHelper(JSON, List.of(requester), List.of(project));

			requireThat(authentication.secretFiles(), "secretFiles").isEmpty();
		}
	}

	/**
	 * Returns password store commands that also name a file by a relative path, each with the file's path below the
	 * folder that the helper runs in.
	 *
	 * @return the commands and the files
	 */
	@DataProvider
	public static Object[][] keyStoreFileArguments()
	{
		return new Object[][]
		{
			// The configuration that op reads, as a word of its own and after =
			{"op item get anthropic --config settings", "settings"},
			{"op read --config=settings op://vault/key", "settings"},
			// A keychain that security searches, which it takes after its options
			{"security find-generic-password -s claude -w login.keychain", "login.keychain"},
			{"security find-generic-password -gw -- login.keychain", "login.keychain"},
			// A word with a folder separator
			{"secret-tool lookup service ./client", "client"}
		};
	}

	/**
	 * Verifies that a file that a password store's command names by an option that takes a file, or by a path, is kept
	 * from the session.
	 *
	 * @param command the helper's command
	 * @param file    the file's path below the project
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyStoreFileArguments")
	public void checksFileThatKeyStoreCommandNames(String command, String file) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "store");
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = SourceHomes.secret(project.resolve(file));
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));

			requireThat(trusted(root, source, project).secretFiles(), "secretFiles").contains(key);
		}
	}

	/**
	 * Verifies that a script file under a password store's name, which holds the user's own logic, may read a file that
	 * any of its arguments names, so that the file is kept from the session.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksArgumentsOfKeyStoreScript() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "store");
			Path project = Files.createDirectories(root.resolve("project"));
			Path script = Files.writeString(Files.createDirectories(root.resolve("tools")).resolve("op"), "#!/bin/sh\n");
			Path key = SourceHomes.secret(project.resolve("anthropic"));
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString("'" + script + "' item get anthropic")));

			requireThat(trusted(root, source, project).secretFiles(), "secretFiles").contains(key);
		}
	}

	/**
	 * Returns Windows helpers that name a file by a path that starts with {@code /} and names no drive.
	 *
	 * @return the helpers
	 */
	@DataProvider
	public static Object[][] helpersNamingPathWithoutDrive()
	{
		return new Object[][]{{"cat /tmp/key"}, {"cat -F/tmp/key"}, {"cat --file=/tmp/key"}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the helper names a file by
	 * a path that only the shell of Git for Windows can map to a file, while a session without a sandbox goes on.
	 *
	 * @param command the helper's command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "helpersNamingPathWithoutDrive")
	public void refusesPathWithoutDriveOnWindows(String command) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));
			Path programs = Files.createDirectories(root.resolve("programs"));
			// The .exe names are what Windows starts and the others what this test's platform starts
			for (String name : List.of("env.exe", "sh.exe", "cat.exe", "env", "sh", "cat"))
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment,
				Platform.WINDOWS_X64, SourceHomes.PLUGIN);

			authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of());
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of()));

			requireThat(refusal.getMessage(), "message").contains("/tmp/key").contains("names no drive");
		}
	}

	/**
	 * Verifies that on Windows, a launch is refused when the helper names a file by a drive-relative path of another
	 * drive than the project's.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesKeyOnOtherDrive() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat Q:key"}
				""");
			Path project = Files.createDirectories(root.resolve("project"));
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source),
				windowsEnvironment(root), Platform.WINDOWS_X64, SourceHomes.PLUGIN);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project)));

			requireThat(refusal.getMessage(), "message").contains("Q:key").contains("Q:/Keys/key");
		}
	}

	/**
	 * Verifies that on Windows, a source home is refused when its helper names a file by a name that Java reads as no
	 * path while Windows may open it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesUnreadableNameOnWindows() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat '\\\\\\\\.\\\\C:\\\\keys\\\\key'"}
				""");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				ClaudeAuthentication.read(JSON, named(source), windowsEnvironment(root), Platform.WINDOWS_X64,
					SourceHomes.PLUGIN));

			requireThat(refusal.getMessage(), "message").contains("C:/Keys/key");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the helper names a file on
	 * a share by two backslashes, while a session without a sandbox goes on.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesUncArgumentUnderSandbox() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString("cat '\\\\localhost\\share\\key'")));
			Path programs = Files.createDirectories(root.resolve("programs"));
			// The .exe names are what Windows starts and the others what this test's platform starts
			for (String name : List.of("env.exe", "sh.exe", "cat.exe", "env", "sh", "cat"))
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment,
				Platform.WINDOWS_X64, SourceHomes.PLUGIN);

			authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of());
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of()));

			requireThat(refusal.getMessage(), "message").contains("starts with two separators");
		}
	}

	/**
	 * Verifies that on Windows, a launch is refused when other users may read a key file of the project that the helper
	 * names by a drive-relative path of the project's drive.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksDriveRelativeKeyOnWindows() throws IOException
	{
		// Requirement: R-I300
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows reads C:key as a path of drive C");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			Path project = Files.createDirectories(root.resolve("project"));
			SourceHomes.readableByOthers(SourceHomes.secret(project.resolve("key")));
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat %skey"}
				""".formatted(project.toString().substring(0, 2)));
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment(root),
				Platform.current(), SourceHomes.PLUGIN);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project)));

			requireThat(refusal.getMessage(), "message").contains(project.resolve("key").toString());
		}
	}

	/**
	 * Verifies that on Windows, a source home is refused when other users may read a key file of it that the helper
	 * names by a path that starts with {@code ~\}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksHomeBackslashKeyOnWindows() throws IOException
	{
		// Requirement: R-I300
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows reads ~\\key as a path under the home folder");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			Path key = SourceHomes.readableByOthers(SourceHomes.secret(source.resolve("key")));
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat '~\\\\key'"}
				""");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				ClaudeAuthentication.read(JSON, named(source), environment(root), Platform.current(),
					SourceHomes.PLUGIN));

			requireThat(refusal.getMessage(), "message").contains(key.toString());
		}
	}

	/**
	 * Returns helpers that name files by a name that CAT must read as Windows does, each with a part of the refusal.
	 *
	 * @return each helper and the part
	 */
	@DataProvider
	public static Object[][] helpersNamingFilesAsWindowsDoes()
	{
		return new Object[][]{
			{"cat 'keys\\key::$DATA'", "keys\\key"},
			{"cat 'keys\\key:token'", "keys\\key"},
			{"cat 'keys/*'", "a pattern of file names that may match"},
			{"cat '~/keys/*'", "a pattern of file names that may match"},
			{"cat 'C:/keys/*'", "a pattern of file names on a drive or a share"}};
	}

	/**
	 * Verifies that on Windows, a launch is refused when the helper names a key file that other users may read by one of
	 * its streams, or names files by a pattern that CAT cannot check.
	 *
	 * @param command the helper
	 * @param reason  a part of the refusal
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "helpersNamingFilesAsWindowsDoes")
	public void readsHelperNamesAsWindowsDoes(String command, String reason) throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));
			Path project = Files.createDirectories(root.resolve("project"));
			// Windows reads the backslash as a separator, and this test's platform may read it as a letter of the name
			for (Path key : List.of(project.resolve("keys\\key"), project.resolve("keys/key"), source.resolve("keys/key")))
			{
				Files.createDirectories(key.getParent());
				SourceHomes.readableByOthers(SourceHomes.secret(key));
			}

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				ClaudeAuthentication.read(JSON, named(source), windowsEnvironment(root), Platform.WINDOWS_X64,
					SourceHomes.PLUGIN).withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project)));

			requireThat(refusal.getMessage(), "message").contains(reason).doesNotContain(SourceHomes.SECRET);
		}
	}

	/**
	 * Returns helpers that a launch under a sandboxed requesting session refuses on Windows, each with whether
	 * {@code PATH} names a folder on a share ahead of the programs and a part of the refusal.
	 *
	 * @return each helper, whether {@code PATH} names a share, and the part
	 */
	@DataProvider
	public static Object[][] helpersRefusedUnderSandbox()
	{
		return new Object[][]{
			{"cat '../written/*'", false, "holds a pattern of file names"},
			{"cat", true, "starts with two separators"}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when that session may create a
	 * file that a pattern of the helper matches, or {@code PATH} names a folder on a share, while a session without a
	 * sandbox goes on.
	 *
	 * @param command        the helper
	 * @param pathNamesShare indicates whether {@code PATH} names a folder on a share ahead of the programs
	 * @param reason         a part of the refusal
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "helpersRefusedUnderSandbox")
	public void refusesHelperUnderSandboxOnWindows(String command, boolean pathNamesShare, String reason)
		throws IOException
	{
		// Requirement: R-I300
		if (pathNamesShare && Platform.current().isWindows())
			throw new SkipException("No folder of this machine has a path that starts with two separators on every setup");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));
			Path programs = Files.createDirectories(root.resolve("programs"));
			// The .exe names are what Windows starts and the others what this test's platform starts
			for (String name : List.of("env.exe", "sh.exe", "cat.exe", "env", "sh", "cat"))
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			Path project = Files.createDirectories(root.resolve("project"));
			String searchPath = programs.toString();
			// A folder spelled with two separators stands for a share: Claude Code receives only the folders that exist
			if (pathNamesShare)
				searchPath = "/" + Files.createDirectories(root.resolve("share")) + File.pathSeparator + searchPath;
			Map<String, String> environment = Map.of("PATH", searchPath, Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment,
				Platform.WINDOWS_X64, SourceHomes.PLUGIN);

			authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of(project)));

			requireThat(refusal.getMessage(), "message").contains(reason);
		}
	}

	/**
	 * Returns source settings whose session runs a helper: the source's own, and the one that reads the key file of a
	 * selected token.
	 *
	 * @return the settings
	 */
	@DataProvider
	public static Object[][] settingsWithHelper()
	{
		return new Object[][]{
			{"{\"apiKeyHelper\": \"cat\"}"},
			{"{\"env\": {\"ANTHROPIC_AUTH_TOKEN\": \"" + SourceHomes.SECRET + "\"}}"}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the project is a folder on
	 * a share, while a session without a sandbox goes on.
	 *
	 * @param settings the source's settings
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "settingsWithHelper")
	public void refusesProjectOnShareOnWindows(String settings) throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			SourceHomes.settings(source, settings);
			Path programs = Files.createDirectories(root.resolve("programs"));
			// The .exe names are what Windows starts and the others what this test's platform starts
			for (String name : List.of("env.exe", "sh.exe", "cat.exe", "env", "sh", "cat"))
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment,
				Platform.WINDOWS_X64, SourceHomes.PLUGIN);
			// Every platform keeps the two backslashes of this path, while a Unix platform reads two slashes as one
			Path project = Path.of("\\\\server\\share");

			authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of(project)));

			requireThat(refusal.getMessage(), "message").contains("\\\\server\\share").
				contains("starts with two separators");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the source home lies on a
	 * share, whose {@code apiKeyHelper} the session's commands could change.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesSourceHomeOnShare() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			Path share = WindowsShares.adminShare(source);
			SourceHomes.settings(source, """
				{"apiKeyHelper": "~/x.cmd"}
				""");
			Files.writeString(source.resolve("x.cmd"), "@echo key\r\n");
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(share), environment(root),
				Platform.WINDOWS_X64, SourceHomes.PLUGIN);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of(root)));

			requireThat(refusal.getMessage(), "message").contains(share.toString()).
				contains("starts with two separators");
		}
	}

	/**
	 * Verifies that the release measurement's check refuses a source home whose evidence names CAT's credential file
	 * when the file holds an Anthropic API key, without quoting the key, and accepts a file that holds a setup token or
	 * a token that the user's Claude account issued for sessions, and evidence that does not name the file.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesApiKeyInCatCredentialFile() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path keyHome = SourceHomes.create(root, "key");
			SourceHomes.ownerOnly(SourceHomes.catCredential(keyHome, SourceHomes.SECRET));
			Path setupHome = SourceHomes.create(root, "setup");
			SourceHomes.ownerOnly(SourceHomes.catCredential(setupHome, SourceHomes.SETUP_TOKEN));
			Path sessionHome = SourceHomes.create(root, "session");
			SourceHomes.ownerOnly(SourceHomes.catCredential(sessionHome, SourceHomes.SESSION_TOKEN));
			List<String> parts = List.of(ClaudeCredentialFile.RELATIVE_NAME);

			Optional<String> refusal = ClaudeAuthentication.apiKeyFileRefusal(JSON,
				new AuthenticationEvidence(keyHome, parts));

			requireThat(refusal, "refusal").isPresent();
			requireThat(refusal.orElseThrow(), "refusal").contains(ClaudeCredentialFile.RELATIVE_NAME).
				contains(keyHome.toString()).doesNotContain(SourceHomes.SECRET);
			requireThat(ClaudeAuthentication.apiKeyFileRefusal(JSON, new AuthenticationEvidence(setupHome, parts)),
				"setupToken").isEmpty();
			requireThat(ClaudeAuthentication.apiKeyFileRefusal(JSON, new AuthenticationEvidence(sessionHome, parts)),
				"sessionToken").isEmpty();
			requireThat(ClaudeAuthentication.apiKeyFileRefusal(JSON, new AuthenticationEvidence(keyHome,
				List.of("settings.json"))), "otherPart").isEmpty();
		}
	}

	/**
	 * Verifies that a source home whose CAT credential file holds a token that the user's Claude account issued for
	 * sessions is used as one that holds a setup token is: the session's key file receives the token, and the session's
	 * variables hold none.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void deliversSessionTokenThroughKeyFile() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-session-token-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			SourceHomes.catCredential(source, SourceHomes.SESSION_TOKEN);
			Path claudeFolder = Files.createDirectories(root.resolve("session/.claude"));

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment(root),
				Platform.current(), SourceHomes.PLUGIN);
			authentication.writeKeyFile(claudeFolder);

			requireThat(Files.readString(claudeFolder.resolve("cat-api-key")), "keyFile").
				isEqualTo(SourceHomes.SESSION_TOKEN);
			requireThat(authentication.environment().toString(), "environment").
				doesNotContain(SourceHomes.SESSION_TOKEN);
		}
	}

	/**
	 * Verifies that, under a sandboxed requesting session, the helper that hands a session a token runs {@code cat} by
	 * the absolute path at which the runner's {@code PATH} holds it, so that a {@code cat} that the session's
	 * {@code PATH} names first, such as one of a stub folder, does not receive the key file.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void tokenHelperIgnoresStubOfCat() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("key-helper-")).toRealPath();
			Path programs = helperPrograms(root.resolve("programs"));
			Path source = SourceHomes.create(root, "source");
			SourceHomes.catCredential(source, SourceHomes.SETUP_TOKEN);
			Path claudeFolder = root.resolve("session/.claude");

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source),
				environment(root, programs), Platform.current(), SourceHomes.PLUGIN).
				withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of());

			requireThat(helper(authentication, claudeFolder), "helper").isEqualTo("'" +
				program(programs, "cat") + "' '" + claudeFolder.resolve("cat-api-key") + "'");
		}
	}

	/**
	 * Verifies that, with no sandboxed requesting session, the helper that hands a session a token names {@code cat}
	 * bare.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void unsandboxedTokenHelperNamesBareCat() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("key-helper-")).toRealPath();
			Path programs = helperPrograms(root.resolve("programs"));
			Path source = SourceHomes.create(root, "source");
			SourceHomes.catCredential(source, SourceHomes.SETUP_TOKEN);
			Path claudeFolder = root.resolve("session/.claude");

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source),
				environment(root, programs), Platform.current(), SourceHomes.PLUGIN).
				withTrustedHelper(JSON, List.of(), List.of());

			requireThat(helper(authentication, claudeFolder), "helper").isEqualTo(
				"cat '" + claudeFolder.resolve("cat-api-key") + "'");
		}
	}

	/**
	 * Verifies that, with no sandboxed requesting session, the wrapper of the source's {@code apiKeyHelper} names
	 * {@code env} and {@code sh} bare and sets no {@code PATH}.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void unsandboxedKeyHelperNamesBareWrapper() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("key-helper-")).toRealPath();
			Path programs = helperPrograms(root.resolve("programs"));
			Path source = SourceHomes.create(root, "source");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "print-key"}
				""");

			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source),
				environment(root, programs), Platform.current(), SourceHomes.PLUGIN).
				withTrustedHelper(JSON, List.of(), List.of());

			requireThat(helper(authentication, root.resolve("session/.claude")), "helper").isEqualTo(
				"env HOME='" + source + "' sh -c 'print-key'");
		}
	}

	/**
	 * Verifies that, under a sandboxed requesting session, the wrapper of the source's {@code apiKeyHelper} gives the
	 * helper the runner's {@code PATH}, so that the helper's bare program names never lead to a program that the
	 * session's {@code PATH} names first, such as one of a stub folder.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void keyHelperRunsWithPathWithoutStubs() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("key-helper-")).toRealPath();
			Path programs = helperPrograms(root.resolve("programs"));
			Path source = SourceHomes.create(root, "source");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat key"}
				""");
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source),
				environment(root, programs), Platform.current(), SourceHomes.PLUGIN).
				withTrustedHelper(JSON, List.of(sandboxedRequester(root)), List.of());

			String searchPath = programs.toString();
			// The shell of Git for Windows reads a PATH of its own form, such as /c/tools
			if (Platform.current().isWindows())
				searchPath = "/" + searchPath.charAt(0) + searchPath.substring(2).replace('\\', '/');
			requireThat(helper(authentication, root.resolve("session/.claude")), "helper").isEqualTo("'" +
				program(programs, "env") + "' HOME='" + source + "' PATH='" + searchPath + "' '" + program(programs, "sh") +
				"' -c 'cat key'");
		}
	}

	/**
	 * Requires a source home's authentication to be refused because of one secret file.
	 *
	 * @param source the source home
	 * @param file   the file whose permissions the refusal must name
	 * @throws IOException if the source home cannot be read
	 */
	private static void requireRefusal(Path source, Path file) throws IOException
	{
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
			ClaudeAuthentication.read(JSON, named(source), environment(source.getParent()), Platform.current(),
				SourceHomes.PLUGIN));
		requireThat(refusal.getMessage(), "message").contains(file.toString()).doesNotContain(SourceHomes.SECRET);
		for (String reason : SourceHomes.readableByOthersReasons())
			requireThat(refusal.getMessage(), "message").contains(reason);
	}

	/**
	 * Reads a source home's authentication and checks its helper for a launch that a session with no sandbox requests.
	 *
	 * @param root    the test's folder
	 * @param source  the source home
	 * @param project the folder of which the new session's project is a copy
	 * @return the authentication that the launch uses
	 * @throws IOException if the source home cannot be read
	 */
	private static ClaudeAuthentication trusted(Path root, Path source, Path project) throws IOException
	{
		return ClaudeAuthentication.read(JSON, named(source), environment(root), Platform.current(), SourceHomes.PLUGIN).
			withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project));
	}

	/**
	 * Creates a folder that holds stand-ins for the programs that the helper that CAT writes runs. No test runs them.
	 *
	 * @param folder the folder to create
	 * @return the folder
	 * @throws IOException if a program cannot be written
	 */
	private static Path helperPrograms(Path folder) throws IOException
	{
		Files.createDirectories(folder);
		for (String name : List.of("env", "sh", "cat"))
		{
			// The zero byte makes the file read as a native program rather than a script that starts another one
			Path program = Files.writeString(program(folder, name), "native\0");
			requireThat(program.toFile().setExecutable(true), "executable").isTrue();
		}
		return folder;
	}

	/**
	 * Returns the file that starts a program of a folder on this platform.
	 *
	 * @param folder the folder
	 * @param name   the program's name
	 * @return the file
	 */
	private static Path program(Path folder, String name)
	{
		if (Platform.current().isWindows())
			return folder.resolve(name + ".exe");
		return folder.resolve(name);
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the helper names its
	 * program by a path without an extension and the file that Windows runs for it, {@code print-key.exe}, is a link to a
	 * program that runs other code.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesLinkedHelperNamedWithoutExtension() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			Path target = Files.writeString(Files.createDirectories(root.resolve("programs")).resolve("python3.exe"),
				"native\0");
			Files.createSymbolicLink(Files.createDirectories(source.resolve("bin")).resolve("print-key.exe"), target);

			String refusal = findExtensionlessHelperRefusal(root, source, "~/bin/print-key",
				root.resolve("written")).orElseThrow();

			requireThat(refusal, "refusal").contains("which links to " + target);
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the helper names its
	 * program by a path without an extension and the session's commands may write the file that Windows runs for it,
	 * {@code print-key.exe}, although they may not write its folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesWritableHelperWithoutExtension() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			// A script file that the helper names by its path passes as a program, so only its being writable refuses it
			Path program = Files.writeString(Files.createDirectories(source.resolve("bin")).resolve("print-key.exe"),
				"#!/bin/sh\n");

			String refusal = findExtensionlessHelperRefusal(root, source, "~/bin/print-key", program).orElseThrow();

			requireThat(refusal, "refusal").contains(program.toString());
		}
	}

	/**
	 * Returns which of the files {@code print-key} and {@code print-key.exe} links to a program that runs other code and
	 * which the requesting session's commands may write.
	 *
	 * @return the linked file and the writable file, a blank name standing for none, and whether the launch is refused
	 */
	@DataProvider
	public static Object[][] helpersWithAndWithoutExtension()
	{
		return new Object[][]{
			{"", "", false},
			{"print-key", "", true},
			{"print-key.exe", "", false},
			{"", "print-key", true},
			{"", "print-key.exe", false}};
	}

	/**
	 * Verifies that on Windows, when both {@code print-key} and {@code print-key.exe} exist, the file under the exact
	 * path decides a launch under a sandboxed requesting session, because the shell of Git for Windows that runs the
	 * helper takes it.
	 *
	 * @param linked   the file that is a link to a program that runs other code, or blank for none
	 * @param writable the file that the requesting session's commands may write, or blank for none
	 * @param refused  whether the launch is refused
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "helpersWithAndWithoutExtension")
	public void checksExactHelperFile(String linked, String writable, boolean refused) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			Path target = Files.writeString(Files.createDirectories(root.resolve("programs")).resolve("python3.exe"),
				"native\0");
			Path folder = Files.createDirectories(source.resolve("bin"));
			for (String name : List.of("print-key", "print-key.exe"))
			{
				if (name.equals(linked))
					Files.createSymbolicLink(folder.resolve(name), target);
				else
					Files.writeString(folder.resolve(name), "#!/bin/sh\n");
			}
			// A blank name leads to a folder that holds none of the helper's files
			Path written = root.resolve("written");
			if (!writable.isEmpty())
				written = folder.resolve(writable);

			Optional<String> refusal = findExtensionlessHelperRefusal(root, source, "~/bin/print-key", written);

			requireThat(refusal.isPresent(), "refused").withContext(refusal, "refusal").isEqualTo(refused);
			if (refused && !linked.isEmpty())
				requireThat(refusal.orElseThrow(), "refusal").contains("which links to " + target);
			if (refused && !writable.isEmpty())
				requireThat(refusal.orElseThrow(), "refusal").contains(written.toString());
		}
	}

	/**
	 * Returns why a launch on Windows under a sandboxed requesting session refuses the helper {@code ~/bin/print-key}.
	 *
	 * @param root     the test's folder
	 * @param source   the source home, whose {@code bin} folder holds the helper's program
	 * @param helper   the command of the source home\'s {@code apiKeyHelper}
	 * @param writable the folder or file that the requesting session's commands may write
	 * @return the refusal's message, or empty if the launch is accepted
	 * @throws IOException if the fixture cannot be written
	 */
	private static Optional<String> findExtensionlessHelperRefusal(Path root, Path source, String helper, Path writable)
		throws IOException
	{
		SourceHomes.settings(source, """
			{"apiKeyHelper": "%s"}
			""".formatted(helper));
		Path programs = Files.createDirectories(root.resolve("programs"));
		// The .exe names are what Windows starts and the others what this test's platform starts
		for (String name : List.of("env.exe", "sh.exe", "cat.exe", "powershell.exe", "env", "sh", "cat", "powershell"))
			requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
				"executable").isTrue();
		Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
			root.resolve("runner").toString());
		ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment,
			Platform.WINDOWS_X64, SourceHomes.PLUGIN);
		ParentPolicy requester = new ParentWrites(List.of(writable), List.of(), List.of(), Set.of()).asParentPolicy();

		authentication.withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of());
		try
		{
			authentication.withTrustedHelper(JSON, List.of(requester), List.of());
			return Optional.empty();
		}
		catch (SessionRefusedException e)
		{
			return Optional.of(e.getMessage());
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the {@code apiKeyHelper}
	 * names a program to PowerShell by a path without an extension, both {@code print-key} and {@code print-key.exe}
	 * exist, and the session's commands may write only {@code print-key.exe}. It runs on Windows alone, because CAT reads
	 * the user's approval of {@code powershell} from the home that only Windows' environment keeps.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksExeFileOfPowerShellProgram() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows' environment keeps the home that holds the user's approval");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path source = SourceHomes.create(root, "windows");
			Path folder = Files.createDirectories(source.resolve("bin"));
			// The exact file is no program word of PowerShell, so it must not look like a secret that others may read
			for (String name : List.of("print-key", "print-key.exe"))
				SourceHomes.ownerOnly(Files.writeString(folder.resolve(name), "#!/bin/sh\n"));
			Path written = folder.resolve("print-key.exe");
			Files.writeString(Files.createDirectories(root.resolve("runner").resolve(".cat")).
				resolve("key_helper_programs.json"), """
				{"format_version": 1, "programs": ["powershell"]}
				""");

			Optional<String> refusal = findExtensionlessHelperRefusal(root, source, "powershell -c ~/bin/print-key",
				written);

			requireThat(refusal.orElse(""), "refusal").contains(written.toString());
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the helper names
	 * {@code /dev/null} and the session's commands may create that file on the drive of the results folder alone. It
	 * runs on a Windows machine with a second drive, on which it creates nothing.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksNullDeviceOfResultsDrive() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows has drives");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-secrets-")).toRealPath();
			Path otherDrive = null;
			for (Path drive : FileSystems.getDefault().getRootDirectories())
			{
				if (!drive.equals(root.getRoot()) && Files.isDirectory(drive))
					otherDrive = drive;
			}
			if (otherDrive == null)
				throw new SkipException("This machine has one drive");
			Path second = otherDrive;
			Path source = SourceHomes.create(root, "windows");
			Path script = Files.createDirectories(source.resolve("bin")).resolve("print-key");
			SourceHomes.ownerOnly(Files.writeString(script, "#!/bin/sh\n"));
			SourceHomes.settings(source, """
				{"apiKeyHelper": "~/bin/print-key /dev/null"}
				""");
			Path programs = Files.createDirectories(root.resolve("programs"));
			for (String name : List.of("env.exe", "sh.exe"))
				Files.writeString(programs.resolve(name), "native\0");
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());
			ClaudeAuthentication authentication = ClaudeAuthentication.read(JSON, named(source), environment,
				Platform.WINDOWS_X64, SourceHomes.PLUGIN);
			ParentPolicy requester = new ParentWrites(List.of(second.resolve("dev")), List.of(), List.of(), Set.of()).
				asParentPolicy();

			authentication.withTrustedHelper(JSON, List.of(requester), List.of(), root.resolve("results"));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedHelper(JSON, List.of(requester), List.of(), second.resolve("results")));

			requireThat(refusal.getMessage(), "refusal").contains(second.resolve("dev").resolve("null").toString());
		}
	}

	/**
	 * Returns a sandboxed requesting session whose commands may write one folder of the test's.
	 *
	 * @param root the test's folder
	 * @return the session
	 */
	private static ParentPolicy sandboxedRequester(Path root)
	{
		return new ParentWrites(List.of(root.resolve("written")), List.of(), List.of(), Set.of()).asParentPolicy();
	}

	/**
	 * Returns the {@code apiKeyHelper} that an authentication adds to a session's settings.
	 *
	 * @param authentication the authentication
	 * @param claudeFolder   the session's Claude folder
	 * @return the helper's command
	 */
	private static String helper(ClaudeAuthentication authentication, Path claudeFolder)
	{
		ObjectNode settings = JSON.createObjectNode();
		authentication.addTo(settings, claudeFolder);
		return settings.path("apiKeyHelper").asString();
	}

	/**
	 * Returns the choice of a launch that names a source home and declares no class of login.
	 *
	 * @param source the source home
	 * @return the choice
	 */
	private static AuthenticationOptions named(Path source)
	{
		return new AuthenticationOptions(Optional.of(source), false);
	}

	/**
	 * Returns a runner's environment whose home folder holds no Claude authentication.
	 *
	 * @param root the test's folder
	 * @return the environment
	 */
	private static Map<String, String> environment(Path root)
	{
		return Map.of("PATH", "", Platform.current().homeVariable(), root.resolve("runner").toString());
	}

	/**
	 * Returns the environment of a Windows runner whose home folder holds no Claude authentication and whose
	 * {@code PATH} names no program.
	 *
	 * @param root the test's folder
	 * @return the environment
	 */
	private static Map<String, String> windowsEnvironment(Path root)
	{
		return Map.of("PATH", root.toString(), Platform.WINDOWS_X64.homeVariable(), root.resolve("runner").toString());
	}

	/**
	 * Returns a runner's environment whose home folder holds no Claude authentication and whose {@code PATH} names one
	 * folder.
	 *
	 * @param root     the test's folder
	 * @param programs the folder that {@code PATH} names
	 * @return the environment
	 */
	private static Map<String, String> environment(Path root, Path programs)
	{
		return Map.of("PATH", programs.toString(), Platform.current().homeVariable(),
			root.resolve("runner").toString());
	}
}
