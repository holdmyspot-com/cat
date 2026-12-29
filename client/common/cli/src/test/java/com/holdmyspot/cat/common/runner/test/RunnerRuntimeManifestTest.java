package com.holdmyspot.cat.common.runner.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.release.fakes.test.FakeRelease;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.RunnerRuntimeManifest;
import com.holdmyspot.cat.common.runner.RuntimeBinding;
import com.holdmyspot.cat.common.test.RootedPaths;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;


/**
 * Tests {@link RunnerRuntimeManifest}.
 */
public final class RunnerRuntimeManifestTest
{
	/**
	 * A release's template of the argument file.
	 */
	private static final String TEMPLATE = """
		# CAT launcher options for {bin}
		--module-path "{bin}/runtime/modules"
		""";
	/**
	 * An option that makes Java run an agent's code before the program.
	 */
	private static final String ADDED_OPTION = "-javaagent:/elsewhere/agent.jar\n";

	/**
	 * Creates a test instance.
	 */
	public RunnerRuntimeManifestTest()
	{
	}

	/**
	 * Verifies prompt content does not change the runner environment.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void separatesPromptContentFromRunnerRuntime() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-manifest"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "runtime v1\n");
			Path rule = write(artifact, "rules/include/common/rule.md", "rule v1\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));

			String baseline = RunnerRuntimeManifest.fingerprint(artifact);
			Files.writeString(rule, "rule v2\n");
			requireThat(RunnerRuntimeManifest.fingerprint(artifact), "promptOnlyFingerprint").isEqualTo(baseline);
		}
	}

	/**
	 * Rejects a package whose executable hook changed after its manifest was written.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*does not match.*")
	public void rejectsChangedExecutableHook() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-manifest"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "runtime v1\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));

			Files.writeString(artifact.resolve("hooks/session-start.sh"), "hook v2\n");
			RunnerRuntimeManifest.fingerprint(artifact);
		}
	}

	/**
	 * Rejects a package whose launcher in {@code bin/}, which agents run, changed after its manifest was written.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*does not match.*")
	public void rejectsChangedAgentLauncher() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-manifest"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "runtime v1\n");
			Path launcher = write(artifact, "bin/plugin-info", "launcher v1\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));

			Files.writeString(launcher, "launcher v2\n");
			RunnerRuntimeManifest.fingerprint(artifact);
		}
	}

	/**
	 * Verifies that the application modules of a plugin define both its packaged identity and its execution identity.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void identifiesApplicationModules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-modules"));
			Path runtime = runtime(root.resolve("runtime"), "runtime one\n");
			Path first = packagedArtifact(root.resolve("first"), "application one\n");
			Path second = packagedArtifact(root.resolve("second"), "application two\n");
			for (Path artifact : List.of(first, second))
			{
				RunnerRuntimeManifest.write(artifact);
				RuntimeBinding.write(artifact, runtime);
			}

			requireThat(RunnerRuntimeManifest.packagedFingerprint(second), "secondPackagedIdentity").isNotEqualTo(
				RunnerRuntimeManifest.packagedFingerprint(first), "firstPackagedIdentity");
			requireThat(RunnerRuntimeManifest.fingerprint(second), "secondExecutionIdentity").isNotEqualTo(
				RunnerRuntimeManifest.fingerprint(first), "firstExecutionIdentity");
		}
	}

	/**
	 * Verifies that the bundled Java and its application modules are covered by the same packaged entries.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void identifiesBundledRuntime() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-bundled"));
			Path artifact = root.resolve("artifact");
			Path java = write(artifact, "bin/runtime/bin/java", "runtime one\n");
			write(artifact, "bin/runtime/modules/example.jar", "application one\n");
			Files.createFile(artifact.resolve(RuntimeBinding.BUNDLED_PATH));
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, root.resolve("removed-runtime"));

			String identity = RunnerRuntimeManifest.fingerprint(artifact);
			requireThat(identity, "bundledRuntimeIdentity").
				isEqualTo(RunnerRuntimeManifest.packagedFingerprint(artifact));

			Files.writeString(java, "runtime two\n");
			Files.delete(artifact.resolve(RunnerRuntimeManifest.PATH));
			RunnerRuntimeManifest.write(artifact);
			requireThat(RunnerRuntimeManifest.fingerprint(artifact), "changedRuntimeIdentity").isNotEqualTo(identity);
		}
	}

	/**
	 * Verifies that binding a packaged plugin to another installation's runtime leaves its packaged identity unchanged,
	 * because the binding is written by the installation rather than packaged.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void excludesBindingFromPackagedIdentity() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-binding"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "application one\n");
			RuntimeBinding.write(artifact, runtime(root.resolve("first-installation"), "runtime one\n"));
			RunnerRuntimeManifest.write(artifact);
			String firstInstallation = RunnerRuntimeManifest.packagedFingerprint(artifact);

			RuntimeBinding.write(artifact, runtime(root.resolve("second-installation"), "runtime two\n"));

			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "secondInstallation").
				isEqualTo(firstInstallation, "firstInstallation");
		}
	}

	/**
	 * Verifies that the startup cache that an installation writes leaves the plugin's packaged and execution identities
	 * unchanged, because the cache is written by the installation rather than packaged.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void excludesStartupCacheFromIdentity() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-cache"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "application one\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));
			String packaged = RunnerRuntimeManifest.packagedFingerprint(artifact);
			String execution = RunnerRuntimeManifest.fingerprint(artifact);

			write(artifact, "bin/aot/session-start.aot", "cache\n");

			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "packagedWithCache").
				isEqualTo(packaged, "packagedWithoutCache");
			requireThat(RunnerRuntimeManifest.fingerprint(artifact), "executionWithCache").
				isEqualTo(execution, "executionWithoutCache");
		}
	}

	/**
	 * Verifies that the argument file that an installation writes leaves the plugin's packaged and execution identities
	 * unchanged, because the file holds the folder that the plugin was installed in.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void excludesArgumentFileFromIdentity() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "application one\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));
			String packaged = RunnerRuntimeManifest.packagedFingerprint(artifact);
			String execution = RunnerRuntimeManifest.fingerprint(artifact);

			write(artifact, "bin/launcher.args", "# options\n");

			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "packagedWithArgumentFile").
				isEqualTo(packaged, "packagedWithoutArgumentFile");
			requireThat(RunnerRuntimeManifest.fingerprint(artifact), "executionWithArgumentFile").
				isEqualTo(execution, "executionWithoutArgumentFile");
		}
	}

	/**
	 * Rejects an argument file that names this plugin's folder and passes Java an option that the release's template
	 * does not.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*launcher\\.args.*")
	public void rejectsAddedArgumentFileOption() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));

			write(artifact, "bin/launcher.args", argumentFile(artifact, false) + ADDED_OPTION);

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Verifies that both argument files that an installation writes for this plugin's folder, the one without a startup
	 * cache and the one with it, pass verification.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsWrittenArgumentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));
			String packaged = RunnerRuntimeManifest.packagedFingerprint(artifact);

			write(artifact, "bin/launcher.args", argumentFile(artifact, false));
			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "withoutCache").isEqualTo(packaged);

			write(artifact, "bin/launcher.args", argumentFile(artifact, true));
			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "withCache").isEqualTo(packaged);
		}
	}

	/**
	 * Verifies that the argument file that a session writes into its own copy of a plugin passes verification.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsArgumentFileThatSessionWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));
			String packaged = RunnerRuntimeManifest.packagedFingerprint(artifact);

			LauncherArgumentFile.write(artifact, Yielding.fileReplacer());

			requireThat(artifact.resolve(LauncherArgumentFile.PATH), "argumentFile").isRegularFile();
			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "packaged").isEqualTo(packaged);
		}
	}

	/**
	 * Verifies that an argument file that names another folder, which no launcher of this plugin passes to Java, passes
	 * verification whatever options it holds.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsArgumentFileOfAnotherFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));
			String packaged = RunnerRuntimeManifest.packagedFingerprint(artifact);
			Path other = templatedArtifact(root.resolve("other"));

			write(artifact, "bin/launcher.args", argumentFile(other, false) + ADDED_OPTION);

			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "packaged").isEqualTo(packaged);
		}
	}

	/**
	 * Rejects an argument file that is a symbolic link, even to the content that an installation writes, because its
	 * content can change without the plugin changing.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*regular file.*")
	public void rejectsLinkedArgumentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));
			Path target = write(root, "launcher.args", argumentFile(artifact, false));

			Files.createSymbolicLink(artifact.resolve("bin/launcher.args"), target);

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Rejects a folder where the argument file belongs.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*regular file.*")
	public void rejectsArgumentFileFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));

			Files.createDirectory(artifact.resolve("bin/launcher.args"));

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Changes to the argument file that an installation writes, after which a launcher may still pass the file to Java.
	 *
	 * @return the changes
	 */
	@DataProvider
	public Object[][] changesThatALauncherOverlooks()
	{
		// The batch launcher takes its first line from "for /f", which skips empty lines and lines that start with ;
		List<UnaryOperator<String>> skippedByBatch = List.of(
			content -> "\n" + content,
			content -> ";comment\n" + content);
		// A POSIX shell drops NUL bytes from the line that it reads
		List<UnaryOperator<String>> droppedByShell = List.of(content -> content.replace("options", "op\0tions"));

		return Stream.concat(skippedByBatch.stream(), droppedByShell.stream()).
			map(change -> new Object[]{change}).
			toArray(Object[][]::new);
	}

	/**
	 * Rejects an argument file with an added option whose first line differs from the one that an installation writes
	 * only in what a launcher overlooks.
	 *
	 * @param change changes the content that an installation writes
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "changesThatALauncherOverlooks", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*launcher\\.args.*")
	public void rejectsFileThatALauncherMayUse(UnaryOperator<String> change) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));

			write(artifact, "bin/launcher.args", change.apply(argumentFile(artifact, false)) + ADDED_OPTION);

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Rejects an argument file with an added option that names this plugin's folder by another path to it, as a launcher
	 * can that is started through that path.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*launcher\\.args.*")
	public void rejectsFileNamingFolderByAlias() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));
			Path alias = Files.createSymbolicLink(root.resolve("alias"), artifact);

			write(artifact, "bin/launcher.args", "# CAT launcher options for " +
				alias.resolve("bin").toString().replace('\\', '/') + "\n" + ADDED_OPTION);

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Rejects a Windows plugin's argument file that names a folder that is not ASCII, because the batch launcher reads
	 * the name in the console's code page, in which it can be this plugin's folder.
	 *
	 * @throws IOException   if fixture I/O fails
	 * @throws SkipException if the platform is not Windows
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*launcher\\.args.*")
	public void rejectsNonAsciiNameOnWindows() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only a Windows launcher reads the folder's name in a console's code page");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));

			write(artifact, "bin/launcher.args", "# CAT launcher options for C:/plug\u00efns/bin\n" + ADDED_OPTION);

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Rejects an argument file that is larger than any that an installation writes, without reading it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*larger.*")
	public void rejectsOversizedArgumentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-argument-file"));
			Path artifact = templatedArtifact(root.resolve("artifact"));

			write(artifact, "bin/launcher.args", "#".repeat((1 << 20) + 1));

			RunnerRuntimeManifest.packagedFingerprint(artifact);
		}
	}

	/**
	 * Verifies that replacing the Java runtime that a plugin is bound to changes its execution identity, so that
	 * results recorded with one runtime are not reused with another, while its packaged identity stays unchanged.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void includesBoundRuntimeInExecutionIdentity() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-identity"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "application one\n");
			Path runtime = runtime(root.resolve("runtime"), "runtime one\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime);
			String packaged = RunnerRuntimeManifest.packagedFingerprint(artifact);
			String withFirstRuntime = RunnerRuntimeManifest.fingerprint(artifact);

			// The setup of a newer release replaces the installation's runtime in place, at the same path
			TemporaryDirectories.deleteRecursively(runtime);
			runtime(runtime, "runtime two\n");

			requireThat(RunnerRuntimeManifest.fingerprint(artifact), "withSecondRuntime").
				isNotEqualTo(withFirstRuntime, "withFirstRuntime");
			requireThat(RunnerRuntimeManifest.packagedFingerprint(artifact), "packagedWithSecondRuntime").
				isEqualTo(packaged, "packagedWithFirstRuntime");
		}
	}

	/**
	 * Rejects an execution identity for a plugin that is bound to no runtime, naming the missing binding.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*bin[/\\\\]runtime-binding.*")
	public void rejectsMissingBinding() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-unbound"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "application one\n");
			RunnerRuntimeManifest.write(artifact);

			RunnerRuntimeManifest.fingerprint(artifact);
		}
	}

	/**
	 * Rejects an execution identity for a plugin whose bound runtime no longer matches its manifest, naming that
	 * manifest.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*cat-runtime\\.manifest.*")
	public void rejectsChangedRuntime() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-changed"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "application one\n");
			Path runtime = runtime(root.resolve("runtime"), "runtime one\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime);

			Files.writeString(runtime.resolve("lib/modules"), "tampered runtime\n");
			RunnerRuntimeManifest.fingerprint(artifact);
		}
	}

	/**
	 * Creates the packaged portion of one plugin fixture: an application module, a launcher, a hook and a harness
	 * registration.
	 *
	 * @param artifact    the artifact root
	 * @param application the content of the application module
	 * @return {@code artifact}
	 * @throws IOException if fixture I/O fails
	 */
	private static Path packagedArtifact(Path artifact, String application) throws IOException
	{
		write(artifact, "bin/modules/application.jar", application);
		write(artifact, "bin/runner", "runtime v1\n");
		write(artifact, "hooks/session-start.sh", "hook v1\n");
		write(artifact, ".codex-plugin/plugin.json", "{}\n");
		return artifact;
	}

	/**
	 * Creates the packaged portion of a plugin fixture whose release holds the argument file's template, with its
	 * manifest.
	 *
	 * @param artifact the artifact root
	 * @return {@code artifact}
	 * @throws IOException if fixture I/O fails
	 */
	private static Path templatedArtifact(Path artifact) throws IOException
	{
		packagedArtifact(artifact, "application one\n");
		write(artifact, "bin/launcher.args.template", TEMPLATE);
		RunnerRuntimeManifest.write(artifact);
		return artifact;
	}

	/**
	 * Returns the argument file that an installation writes for a plugin fixture's folder.
	 *
	 * @param artifact        the artifact root
	 * @param hasStartupCache indicates whether the file passes Java the startup cache
	 * @return the file's content
	 * @throws IOException if the folder cannot be resolved
	 */
	private static String argumentFile(Path artifact, boolean hasStartupCache) throws IOException
	{
		return LauncherArgumentFile.content(TEMPLATE, artifact.resolve("bin").toRealPath(), hasStartupCache,
			Platform.current()).orElseThrow();
	}

	/**
	 * Creates an installation Java runtime with its manifest.
	 *
	 * @param directory the runtime's directory
	 * @param modules   the content of its module image, which distinguishes one runtime from another
	 * @return the runtime's absolute normalized directory
	 * @throws IOException if fixture I/O fails
	 */
	private static Path runtime(Path directory, String modules) throws IOException
	{
		write(directory, "lib/modules", modules);
		return FakeRelease.runtime(directory, Platform.current());
	}

	/**
	 * Writes one text fixture relative to an artifact root.
	 *
	 * @param artifact the artifact root
	 *
	 * @param relativePath the relative file path
	 *
	 * @param contents the UTF-8 fixture contents
	 *
	 * @return the written path
	 *
	 * @throws IOException if fixture I/O fails
	 */
	private static Path write(Path artifact, String relativePath, String contents) throws IOException
	{
		Path result = artifact.resolve(relativePath);
		Files.createDirectories(result.getParent());
		Files.writeString(result, contents);
		return result;
	}

	/**
	 * Rejects a manifest entry whose path starts at a root.
	 *
	 * @param text the entry path's text
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*Unsafe runner runtime manifest path.*")
	public void rejectsRootedManifestEntry(String text) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-runtime-manifest"));
			Path artifact = packagedArtifact(root.resolve("artifact"), "runtime v1\n");
			RunnerRuntimeManifest.write(artifact);
			RuntimeBinding.write(artifact, runtime(root.resolve("runtime"), "runtime one\n"));
			Path manifest = artifact.resolve(RunnerRuntimeManifest.PATH);
			Files.writeString(manifest, Files.readString(manifest) + "file\t" + "0".repeat(64) + "\t" + text + "\n");

			RunnerRuntimeManifest.fingerprint(artifact);
		}
	}
}
