package com.holdmyspot.cat.codex.installer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Launch;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Recorded;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Session;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WriteGrant;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies that {@link CodexWriteGrants} overestimates where Codex's sandbox lets commands write: it reports every
 * grant that it cannot rule out, marks the grants that it cannot be sure of as possible, applies only the denials that
 * it is sure of, and lists what it cannot read.
 */
public final class CodexWriteGrantsTest
{
	/**
	 * Creates the test.
	 */
	public CodexWriteGrantsTest()
	{
	}

	/**
	 * A {@code writable_roots} entry of the user's configuration in workspace-write mode is a certain grant that names
	 * the setting and the file, and the working directory and the temporary folders are certain grants too.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsConfiguredRootsAsCertainGrants() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isFalse();
			requireThat(grant.setting(), "setting").contains("sandbox_workspace_write.writable_roots").
				contains(fixture.codexHome.resolve("config.toml").toString());
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
			requireThat(fixture.grantAt(writes, fixture.slashTmp).possible(), "slashTmp").isFalse();
			requireThat(fixture.grantAt(writes, fixture.tmpdir).possible(), "tmpdir").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Read-only mode, the sandbox-free mode and the bypass flag give a session no grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNothingWhenNoSandboxWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			for (String mode : List.of("read-only", "danger-full-access"))
			{
				fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"" + mode + "\"\n" +
					"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
				requireThat(CodexWriteGrants.read(fixture.known()).grants(), "grants").withContext(mode, "mode").isEmpty();
			}
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			Launch bypass = new Launch(List.of(), Optional.empty(), Optional.empty(), true, List.of(), false);
			requireThat(CodexWriteGrants.read(fixture.known(bypass)).grants(), "bypass").isEmpty();
		}
	}

	/**
	 * A session whose command line CAT cannot read might run in any mode, so every configured grant is possible, and
	 * the working directory is possible too.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksGrantsPossibleWhenLaunchUnknown() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"read-only\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isTrue();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isTrue();
		}
	}

	/**
	 * A session that no layer and no flag gives a sandbox mode has no sandbox, so none of its configured roots, and
	 * neither the working directory nor the temporary folders, are reported, whether or not CAT can read its command
	 * line, while what CAT cannot read still is.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNothingWhenNoModeIsSet() throws IOException
	{
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(tools) + "]\n");
			Path broken = fixture.write(fixture.project.resolve(".codex/config.toml"), "writable_roots = [");

			SandboxWrites known = CodexWriteGrants.read(fixture.known());
			SandboxWrites unknown = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			requireThat(known.grants(), "knownGrants").isEmpty();
			requireThat(unknown.grants(), "unknownGrants").isEmpty();
			requireThat(String.join("\n", known.problems()), "knownProblems").contains(broken.toString());
			requireThat(String.join("\n", unknown.problems()), "unknownProblems").contains(broken.toString());
		}
	}

	/**
	 * A session that sets no sandbox mode and no permissions profile gets Codex's default sandbox, which is the
	 * workspace-write access when the user's configuration trusts the project and none otherwise: the working
	 * directory and the temporary folders are certain grants for a trusted project, and a project that the user
	 * distrusts or has not decided gets none, with the command line known or not.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void givesTrustedProjectDefaultWorkspaceWrite() throws IOException
	{
		// Requirement: R-I26
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Files.createDirectories(fixture.project.resolve(".git"));
			String project = "[projects." + Fixture.toml(fixture.project) + "]\ntrust_level = ";

			fixture.write(fixture.codexHome.resolve("config.toml"), project + "\"trusted\"\n");
			SandboxWrites trusted = CodexWriteGrants.read(fixture.known());
			SandboxWrites trustedUnknown = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));
			fixture.write(fixture.codexHome.resolve("config.toml"), project + "\"untrusted\"\n");
			SandboxWrites untrusted = CodexWriteGrants.read(fixture.known());
			SandboxWrites untrustedUnknown = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));
			fixture.write(fixture.codexHome.resolve("config.toml"), "");
			SandboxWrites undecided = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(trusted, fixture.project).possible(), "trustedProject").isFalse();
			requireThat(fixture.grantAt(trusted, fixture.project).setting(), "setting").contains("working directory");
			requireThat(trusted.denials().contains(fixture.project.resolve(".git")), "trustedGit").isTrue();
			requireThat(fixture.grantAt(trustedUnknown, fixture.project).possible(), "trustedUnknown").isTrue();
			requireThat(untrusted.grants(), "untrusted").isEmpty();
			requireThat(untrustedUnknown.grants(), "untrustedUnknown").isEmpty();
			requireThat(undecided.grants(), "undecided").isEmpty();
		}
	}

	/**
	 * The sandbox-free mode gives no grant even when CAT cannot read the session's command line, because the setting
	 * says that the session has no sandbox.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNothingForUnrestrictedMode() throws IOException
	{
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"danger-full-access\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			requireThat(writes.grants(), "grants").isEmpty();
		}
	}

	/**
	 * A mode that a command line option gives is a sandbox, so a session with no mode in its configuration but a
	 * {@code --sandbox workspace-write} option reports its grants.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsModeOfCommandLine() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(tools) + "]\n");
			Launch launch = new Launch(List.of(), Optional.empty(), Optional.of("workspace-write"), false, List.of(),
				false);

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isFalse();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
		}
	}

	/**
	 * Layers that disagree on whether the sandbox is on leave the session possibly sandboxed, so the grants stay
	 * possible: one layer gives the sandbox-free mode and another gives workspace-write.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksGrantsPossibleOnSandboxSplit() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"danger-full-access\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			fixture.write(fixture.project.resolve(".codex/config.toml"), "sandbox_mode = \"workspace-write\"\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isTrue();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isTrue();
		}
	}

	/**
	 * A profile that sets another mode than the top level makes the effective mode uncertain, so the grants are
	 * possible.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksGrantsPossibleOnModeDisagreement() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"read-only\"\n" +
				"[profiles.dev]\nsandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(tools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isTrue();
		}
	}

	/**
	 * The machine-wide configuration, the file of the named profile and the managed configuration are read like the
	 * user's, each replaces the {@code writable_roots} of the layers below it, and the grant names the file of the layer
	 * that wins.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsSystemManagedAndProfileFiles() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I26
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path system = fixture.root.resolve("system-tools");
			Path managed = fixture.root.resolve("managed-tools");
			Path profile = fixture.root.resolve("profile-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Path systemFile = fixture.write(fixture.systemFolder.resolve("config.toml"),
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(system) + "]\n");
			Launch launch = new Launch(List.of(), Optional.of("dev"), Optional.empty(), false, List.of(), false);

			SandboxWrites bySystem = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(bySystem, system).setting(), "system").contains(systemFile.toString());
			Path profileFile = fixture.write(fixture.codexHome.resolve("dev.config.toml"),
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(profile) + "]\n");

			SandboxWrites byProfile = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(byProfile, profile).setting(), "profile").contains(profileFile.toString());
			requireThat(fixture.hasGrantAt(byProfile, system), "systemReplaced").isFalse();
			Path managedFile = fixture.write(fixture.systemFolder.resolve("managed_config.toml"),
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(managed) + "]\n");

			SandboxWrites byManaged = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(byManaged, managed).setting(), "managed").contains(managedFile.toString());
			requireThat(fixture.hasGrantAt(byManaged, profile), "profileReplaced").isFalse();
			requireThat(fixture.hasGrantAt(byManaged, system), "systemReplacedAgain").isFalse();
		}
	}

	/**
	 * When CAT cannot read the session's command line it cannot tell whether Codex applies a project's
	 * {@code .codex/config.toml}, so every one of its grants is possible, whichever ancestor of the working directory
	 * holds it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksProjectConfigurationGrantsPossible() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("project-tools");
			Path parentTools = fixture.root.resolve("parent-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			fixture.write(fixture.project.resolve(".codex/config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(tools) + "]\n");
			fixture.write(fixture.root.resolve(".codex/config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(parentTools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isTrue();
			requireThat(grant.setting(), "setting").contains(fixture.project.resolve(".codex/config.toml").toString());
			requireThat(fixture.grantAt(writes, parentTools).possible(), "parent").isTrue();
		}
	}

	/**
	 * A {@code -c} override of the roots and an {@code --add-dir} folder are grants, and a relative one is resolved
	 * against the working directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsOverridesAndAddedFolders() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path flagged = fixture.root.resolve("flagged");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Launch launch = new Launch(List.of("sandbox_workspace_write.writable_roots=[" + Fixture.toml(flagged) + "]"),
				Optional.empty(), Optional.empty(), false, List.of("extra", fixture.root.resolve("added").toString()),
				false);

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(writes, flagged).setting(), "override").contains("-c");
			requireThat(fixture.grantAt(writes, fixture.project.resolve("extra")).setting(), "relative").
				contains("--add-dir");
			requireThat(fixture.grantAt(writes, fixture.root.resolve("added")).setting(), "absolute").
				contains("--add-dir");
		}
	}

	/**
	 * When CAT cannot read the session's command line, a relative root might be relative to the working directory or to
	 * the file that holds it, so CAT reports both candidates of a relative root as possible grants and expands the
	 * {@code ~}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksRelativeRootsPossible() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [\"rel\", \"~/bin\"]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			requireThat(fixture.grantAt(writes, fixture.project.resolve("rel")).possible(), "cwd").isTrue();
			requireThat(fixture.grantAt(writes, fixture.codexHome.resolve("rel")).possible(), "file").isTrue();
			requireThat(fixture.hasGrantAt(writes, fixture.userHome.resolve("bin")), "home").isTrue();
		}
	}

	/**
	 * When CAT cannot read the session's command line it cannot tell which permission profile the session selects, so
	 * the write entries of every profile are possible grants: the special {@code :root} entry grants the whole
	 * filesystem.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksPermissionProfileGrantsPossible() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("profile-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \"dev\"\n" +
				"[permissions.dev.filesystem]\n" + Fixture.toml(tools) + " = \"write\"\n" +
				"\":project_roots\" = { \"sub\" = \"write\", \".\" = \"read\" }\n" +
				"[permissions.other.filesystem]\n\":root\" = \"write\"\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isTrue();
			requireThat(grant.setting(), "setting").contains("permissions.dev.filesystem");
			requireThat(fixture.grantAt(writes, fixture.project.resolve("sub")).possible(), "sub").isTrue();
			requireThat(fixture.grantAt(writes, fixture.root.getRoot()).possible(), "root").isTrue();
		}
	}

	/**
	 * A policy that a rollout records is a certain grant, and a configured grant that the recorded policy does not
	 * cover might be one that the intersection of the two hides, so it is reported as possible.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksUncoveredGrantsPossible() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path recorded = fixture.root.resolve("recorded");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			Session session = fixture.session(Optional.of(Fixture.NO_OPTIONS),
				List.of(new Recorded(true, List.of(fixture.project, recorded))));

			SandboxWrites writes = CodexWriteGrants.read(session);

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isTrue();
			requireThat(fixture.grantAt(writes, recorded).possible(), "recorded").isFalse();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
		}
	}

	/**
	 * A recorded policy without a sandbox does not stop the configured grants from being reported, because the
	 * recorded turn may not be the one that applies to the hook's commands.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsGrantsOnUnsandboxedRecord() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			Session session = fixture.session(Optional.of(Fixture.NO_OPTIONS),
				List.of(new Recorded(false, List.of())));

			SandboxWrites writes = CodexWriteGrants.read(session);

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isTrue();
		}
	}

	/**
	 * When CAT cannot read the session's command line, a grant that excludes {@code /tmp} or the temporary folder cannot
	 * be trusted to remove them, so they are reported as possible when any layer mentions the exclusion.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksExcludedTmpFoldersPossible() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nexclude_slash_tmp = true\nexclude_tmpdir_env_var = true\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(Optional.empty(), List.of()));

			requireThat(fixture.grantAt(writes, fixture.slashTmp).possible(), "slashTmp").isTrue();
			requireThat(fixture.grantAt(writes, fixture.tmpdir).possible(), "tmpdir").isTrue();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isTrue();
		}
	}

	/**
	 * The names that Codex protects inside a write root are denials, but only under a root that CAT is sure of.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deniesProtectedNamesUnderCertainRoots() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			fixture.write(fixture.project.resolve(".codex/config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(fixture.root.resolve("maybe")) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			requireThat(writes.denials().contains(tools.resolve(".git")), "git").isTrue();
			requireThat(writes.denials().contains(fixture.project.resolve(".codex")), "codex").isTrue();
			requireThat(writes.denials().contains(fixture.root.resolve("maybe/.git")), "maybe").isFalse();
		}
	}

	/**
	 * A file that is not valid TOML and managed preferences that CAT cannot parse are listed as problems that name the
	 * file, and the grants that CAT can read are still reported.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listsUnreadableSettingsAsProblems() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path preferences = fixture.write(fixture.root.resolve("managed.plist"), "x");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			fixture.write(fixture.systemFolder.resolve("config.toml"), "this is = = not toml");
			Session session = new Session(CodexSystemFolder.at(fixture.systemFolder), List.of(preferences), fixture.codexHome,
				fixture.userHome, fixture.project, fixture.environment(), Optional.of(fixture.slashTmp),
				Optional.of(Fixture.NO_OPTIONS), List.of(), CodexReleaseFacts.select(null));

			SandboxWrites writes = CodexWriteGrants.read(session);

			requireThat(fixture.grantAt(writes, tools).setting(), "tools").contains("writable_roots");
			String problems = String.join("\n", writes.problems());
			requireThat(problems, "problems").contains(fixture.systemFolder.resolve("config.toml").toString()).
				contains(preferences.toString());
		}
	}

	/**
	 * A setting that grants folders and holds a value of the wrong type, or a list with an element of the wrong type, is
	 * one that Codex 0.172.0 rejects at load, so the session would not start and the setting grants no folder: the
	 * root of the file system is no grant, and the setting is not listed as something that CAT could not read, whether
	 * or not CAT can read the session's command line.
	 *
	 * @param configuration the content of the configuration file
	 * @param setting       the setting that holds the value of the wrong type
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "grantsOfTheWrongType")
	public void reportsNoGrantForAValueOfTheWrongType(String configuration, String setting) throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"),
				"sandbox_mode = \"workspace-write\"\n" + configuration);

			for (Session session : List.of(fixture.known(), fixture.session(Optional.empty(), List.of())))
			{
				SandboxWrites writes = CodexWriteGrants.read(session);

				requireThat(fixture.hasGrantAt(writes, fixture.root.getRoot()), "anyFolder").
					withContext(configuration, "configuration").isFalse();
				requireThat(String.join("\n", writes.problems()), "problems").withContext(configuration, "configuration").
					doesNotContain(setting);
			}
		}
	}

	/**
	 * A writable root that holds a pattern may name any folder that the pattern matches, so the folder that the pattern
	 * spells out before its first wildcard is a possible grant, which names the setting and the file.
	 *
	 * @param glob the character of the pattern
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "globCharacters")
	public void reportsWritableRootPatternAsPossible(String glob) throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path file = fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools + File.separator + "b" + glob) +
				"]\n" + "[profiles.dev.sandbox_workspace_write]\nwritable_roots = [" +
				Fixture.toml(fixture.root + File.separator + "other" + File.separator + glob + File.separator + "bin") +
				"]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			List<WriteGrant> atTools = writes.grants().stream().filter(grant -> grant.path().equals(tools)).toList();
			requireThat(atTools, "atTools").withContext(glob, "glob").size().isEqualTo(1);
			requireThat(atTools.getFirst().possible(), "possible").withContext(glob, "glob").isTrue();
			requireThat(atTools.getFirst().setting(), "setting").contains("sandbox_workspace_write.writable_roots").
				contains(file.toString());
			WriteGrant other = fixture.grantAt(writes, fixture.root.resolve("other"));
			requireThat(other.possible(), "otherPossible").withContext(glob, "glob").isTrue();
			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().toString().contains(glob)),
				"literalGrant").withContext(writes, "writes").isFalse();
		}
	}

	/**
	 * Returns the characters that make a path a pattern.
	 *
	 * @return each character
	 */
	@DataProvider
	public static Object[][] globCharacters()
	{
		return new Object[][]{{"*"}, {"?"}, {"["}, {"{"}};
	}

	/**
	 * Returns the configurations that give a grant a value of the wrong type.
	 *
	 * @return each content of a configuration file, and the setting that holds the value
	 */
	@DataProvider
	public static Object[][] grantsOfTheWrongType()
	{
		return new Object[][]
			{
				{"[sandbox_workspace_write]\nwritable_roots = \"/a\"\n", "sandbox_workspace_write.writable_roots"},
				{"[sandbox_workspace_write]\nwritable_roots = [\"/a\", 7]\n", "sandbox_workspace_write.writable_roots"},
				{"[permissions.dev]\nfilesystem = \"write\"\n", "permissions.dev.filesystem"},
				{"[permissions.dev]\nworkspace_roots = 5\n[permissions.dev.filesystem]\n\":workspace_roots\" = " +
					"\"write\"\n", "permissions.dev.workspace_roots"}
			};
	}

	/**
	 * On Windows, Codex reads {@code config.toml} from the program data folder, and reads no machine-wide
	 * {@code managed_config.toml}, though the folder holds a file of that name: the grants of the first are reported and
	 * those of the second are not.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsWindowsConfigNotManagedFile() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path programData = fixture.root.resolve("ProgramData");
			CodexSystemFolder windows = CodexSystemFolder.of(Platform.WINDOWS_X64,
				Map.of("ProgramData", programData.toString()),
				(key, name) -> Optional.empty());
			Path system = fixture.root.resolve("system-tools");
			Path managed = fixture.root.resolve("managed-tools");
			fixture.write(windows.config(), "sandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(system) + "]\n");
			fixture.write(windows.folder().resolve("managed_config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(managed) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(windows));

			requireThat(fixture.grantAt(writes, system).setting(), "system").contains(windows.config().toString());
			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().equals(managed)), "managedGranted").
				isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A Codex session on Windows that selects any sandbox implementation, {@code elevated}, {@code unelevated} or
	 * {@code mxc}, in its configuration has the grants of its workspace-write mode reported as on Linux, with no
	 * problem listed, and none of its grants is dropped for the implementation.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsGrantsOnEveryWindowsSandbox() throws IOException
	{
		// Requirement: R-I39, R-I45
		for (String implementation : List.of("elevated", "unelevated", "mxc"))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = new Fixture(cleanup);
				Path programData = fixture.root.resolve("ProgramData");
				CodexSystemFolder windows = CodexSystemFolder.of(Platform.WINDOWS_X64,
					Map.of("ProgramData", programData.toString()),
					(key, name) -> Optional.empty());
				Path tools = fixture.root.resolve("tools");
				fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
					"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n" +
					"[windows]\nsandbox = \"" + implementation + "\"\n");

				SandboxWrites writes = CodexWriteGrants.read(fixture.session(windows));

				requireThat(fixture.grantAt(writes, tools).possible(), "possible").
					withContext(implementation, "implementation").isFalse();
				requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").
					withContext(implementation, "implementation").isFalse();
				requireThat(writes.problems(), "problems").withContext(implementation, "implementation").isEmpty();
			}
		}
	}

	/**
	 * A Codex session on Windows whose implementation CAT cannot tell, because a layer sets {@code [windows]
	 * allow_mxc} or {@code features.prefer_mxc}, or the requirements set {@code allow_mxc} or list the implementations
	 * that Codex may choose among, has the grants of its workspace-write mode reported as on Linux, with no problem
	 * listed.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsGrantsWhenImplementationIsUnknown() throws IOException
	{
		// Requirement: R-I38
		List<String[]> configurations = List.of(
			new String[]{"[windows]\nsandbox = \"mxc\"\nallow_mxc = true\n", ""},
			new String[]{"[windows]\nsandbox = \"mxc\"\n[features]\nprefer_mxc = true\n", ""},
			new String[]{"[windows]\nsandbox = \"elevated\"\n", "[windows]\nallow_mxc = true\n"},
			new String[]{"[windows]\nsandbox = \"mxc\"\n",
				"[windows]\nallowed_sandbox_implementations = [\"elevated\", \"unelevated\"]\n"});
		for (String[] configuration : configurations)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = new Fixture(cleanup);
				Path programData = fixture.root.resolve("ProgramData");
				CodexSystemFolder windows = CodexSystemFolder.of(Platform.WINDOWS_X64,
					Map.of("ProgramData", programData.toString()),
					(key, name) -> Optional.empty());
				Path tools = fixture.root.resolve("tools");
				Files.createDirectories(windows.folder());
				fixture.write(windows.requirements(), configuration[1]);
				fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
					"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n" + configuration[0]);

				SandboxWrites writes = CodexWriteGrants.read(fixture.session(windows));

				requireThat(fixture.grantAt(writes, tools).possible(), "possible").
					withContext(configuration[0], "configuration").isFalse();
				requireThat(writes.problems(), "problems").withContext(configuration[0], "configuration").isEmpty();
			}
		}
	}

	/**
	 * Without a {@code ProgramData} variable on Windows, the reading uses the folder that Codex falls back to, and lists
	 * the cause among its problems, so that the user is told that CAT may have read the wrong folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listsWhyWindowsFolderIsAFallback() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			CodexSystemFolder windows = CodexSystemFolder.of(Platform.WINDOWS_X64, Map.of(),
				(key, name) -> Optional.empty());

			SandboxWrites writes = CodexWriteGrants.read(fixture.session(windows));

			requireThat(String.join("\n", writes.problems()), "problems").contains("ProgramData environment variable").
				contains(windows.folder().toString());
		}
	}

	/**
	 * Verifies that the files of the managed preferences, which only macOS delivers, are absolute paths that a session
	 * can hold, so that the check runs on every platform: Windows has none.
	 */
	@Test
	public void managedPreferencesSuitThisPlatform()
	{
		List<Path> files = CodexWriteGrants.managedPreferences("someone", Path.of(System.getProperty("java.io.tmpdir")));

		for (Path file : files)
			requireThat(file, "file").isAbsolute();
		if (Platform.current().isWindows())
			requireThat(files, "files").isEmpty();
		else
			requireThat(files, "files").isNotEmpty();
	}

	/**
	 * The highest layer that sets {@code writable_roots} replaces the roots of the lower layers, as Codex merges them,
	 * so a root that only a lower layer lists is not a grant, and the roots of the winning layer are certain.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void highestLayerReplacesWritableRoots() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path lower = fixture.root.resolve("lower");
			Path higher = fixture.root.resolve("higher");
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(lower) + "]\n");
			Launch launch = new Launch(List.of("sandbox_workspace_write.writable_roots=[" + Fixture.toml(higher) + "]"),
				Optional.empty(), Optional.empty(), false, List.of(), false);

			SandboxWrites writes = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(writes, higher).possible(), "higher").isFalse();
			requireThat(fixture.hasGrantAt(writes, lower), "lower").isFalse();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The highest layer that sets {@code sandbox_mode} decides the mode, so a {@code -c} override of
	 * {@code workspace-write} over a user configuration of the sandbox-free mode gives certain grants, and a managed
	 * configuration of {@code read-only}, which outranks the override, gives none.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void highestLayerDecidesTheSandboxMode() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"danger-full-access\"\n");
			Launch launch = new Launch(List.of("sandbox_mode=\"workspace-write\""), Optional.empty(), Optional.empty(),
				false, List.of(), false);

			SandboxWrites overridden = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(overridden, fixture.project).possible(), "overridden").isFalse();

			fixture.write(fixture.systemFolder.resolve("managed_config.toml"), "sandbox_mode = \"read-only\"\n");

			SandboxWrites managed = CodexWriteGrants.read(fixture.known(launch));

			requireThat(managed.grants(), "managed").isEmpty();
		}
	}

	/**
	 * A project's {@code .codex/config.toml} applies only when the user's configuration trusts the project: a trusted
	 * project gives certain grants that name its file, an untrusted project and one that the configuration does not
	 * mention give none, and a configuration in a folder above the project root is never read.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void appliesProjectLayerOnlyWhenTrusted() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("project-tools");
			Path aboveRoot = fixture.root.resolve("above-root-tools");
			Path projectFile = fixture.write(fixture.project.resolve(".codex/config.toml"),
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(tools) + "]\n");
			fixture.write(fixture.root.resolve(".codex/config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(aboveRoot) + "]\n");
			Files.createDirectories(fixture.project.resolve(".git"));
			String user = "sandbox_mode = \"workspace-write\"\n";
			String trusted = user + "[projects." + Fixture.toml(fixture.project) + "]\ntrust_level = \"trusted\"\n";
			String untrusted = user + "[projects." + Fixture.toml(fixture.project) + "]\ntrust_level = \"untrusted\"\n";

			fixture.write(fixture.codexHome.resolve("config.toml"), trusted);
			SandboxWrites whenTrusted = CodexWriteGrants.read(fixture.known());
			fixture.write(fixture.codexHome.resolve("config.toml"), untrusted);
			SandboxWrites whenUntrusted = CodexWriteGrants.read(fixture.known());
			fixture.write(fixture.codexHome.resolve("config.toml"), user);
			SandboxWrites whenUndecided = CodexWriteGrants.read(fixture.known());

			WriteGrant grant = fixture.grantAt(whenTrusted, tools);
			requireThat(grant.possible(), "trustedPossible").isFalse();
			requireThat(grant.setting(), "trustedSetting").contains(projectFile.toString());
			requireThat(fixture.hasGrantAt(whenTrusted, aboveRoot), "trustedAboveRoot").isFalse();
			requireThat(fixture.hasGrantAt(whenUntrusted, tools), "untrusted").isFalse();
			requireThat(fixture.hasGrantAt(whenUndecided, tools), "undecided").isFalse();
			requireThat(fixture.grantAt(whenUndecided, fixture.project).possible(), "workingDirectory").isFalse();
		}
	}

	/**
	 * A trusted project layer outranks the user's configuration, and the layer of a folder between the project root
	 * and the working directory applies too, the nearer folder's {@code writable_roots} replacing the farther one's.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void nearestTrustedProjectLayerWins() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path userTools = fixture.root.resolve("user-tools");
			Path rootTools = fixture.root.resolve("root-tools");
			Path nearTools = fixture.root.resolve("near-tools");
			Files.createDirectories(fixture.root.resolve(".git"));
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(userTools) + "]\n" +
				"[projects." + Fixture.toml(fixture.root) + "]\ntrust_level = \"trusted\"\n");
			fixture.write(fixture.root.resolve(".codex/config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(rootTools) + "]\n");
			fixture.write(fixture.project.resolve(".codex/config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + Fixture.toml(nearTools) + "]\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, nearTools).possible(), "near").isFalse();
			requireThat(fixture.hasGrantAt(writes, rootTools), "root").isFalse();
			requireThat(fixture.hasGrantAt(writes, userTools), "user").isFalse();
		}
	}

	/**
	 * A session that selects a permissions profile with {@code default_permissions} has the grants of that profile
	 * only, certain, and a {@code -c} override of {@code default_permissions} outranks the file's selection.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsOnlyTheSelectedPermissionsProfile() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path devTools = fixture.root.resolve("dev-tools");
			Path otherTools = fixture.root.resolve("other-tools");
			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \"dev\"\n" +
				"[permissions.dev.filesystem]\n\":root\" = \"read\"\n" + Fixture.toml(devTools) + " = \"write\"\n" +
				"[permissions.other.filesystem]\n\":root\" = \"read\"\n" + Fixture.toml(otherTools) + " = \"write\"\n");

			SandboxWrites selected = CodexWriteGrants.read(fixture.known());
			Launch override = new Launch(List.of("default_permissions=\"other\""), Optional.empty(), Optional.empty(),
				false, List.of(), false);
			SandboxWrites overridden = CodexWriteGrants.read(fixture.known(override));

			requireThat(fixture.grantAt(selected, devTools).possible(), "devPossible").isFalse();
			requireThat(fixture.grantAt(selected, devTools).setting(), "devSetting").contains("permissions.dev.filesystem");
			requireThat(fixture.hasGrantAt(selected, otherTools), "otherSelected").isFalse();
			requireThat(fixture.grantAt(overridden, otherTools).possible(), "otherPossible").isFalse();
			requireThat(fixture.hasGrantAt(overridden, devTools), "devOverridden").isFalse();
			requireThat(selected.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A profile that extends another has the parent's grants, and the profile syntax does not read
	 * {@code [sandbox_workspace_write]}, so a root that it lists is no grant of the built-in {@code :workspace}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void followsExtendedAndBuiltInProfiles() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path baseTools = fixture.root.resolve("base-tools");
			Path devTools = fixture.root.resolve("dev-tools");
			Path legacyRoot = fixture.root.resolve("legacy-root");
			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \"dev\"\n" +
				"[permissions.base.filesystem]\n\":root\" = \"read\"\n" + Fixture.toml(baseTools) + " = \"write\"\n" +
				"[permissions.dev]\nextends = \"base\"\n[permissions.dev.filesystem]\n" + Fixture.toml(devTools) +
				" = \"write\"\n[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(legacyRoot) + "]\n");

			SandboxWrites extended = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(extended, baseTools).possible(), "base").isFalse();
			requireThat(fixture.grantAt(extended, devTools).possible(), "dev").isFalse();
			requireThat(fixture.hasGrantAt(extended, legacyRoot), "legacyInProfile").isFalse();

			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \":workspace\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + Fixture.toml(legacyRoot) + "]\n");

			SandboxWrites builtIn = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(builtIn, fixture.project).possible(), "workspace").isFalse();
			requireThat(fixture.grantAt(builtIn, fixture.slashTmp).possible(), "slashTmp").isFalse();
			requireThat(fixture.hasGrantAt(builtIn, legacyRoot), "legacyInBuiltIn").isFalse();

			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \":read-only\"\n");

			requireThat(CodexWriteGrants.read(fixture.known()).grants(), "readOnly").isEmpty();
		}
	}

	/**
	 * The merged {@code exclude_slash_tmp} and {@code exclude_tmpdir_env_var} decide the temporary folders: a value of
	 * {@code true} drops the grant for certain, and a value of {@code false} keeps it as a certain grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void excludeValuesDecideTheTemporaryFolders() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nexclude_slash_tmp = true\nexclude_tmpdir_env_var = false\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.hasGrantAt(writes, fixture.slashTmp), "slashTmp").isFalse();
			requireThat(fixture.grantAt(writes, fixture.tmpdir).possible(), "tmpdir").isFalse();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
		}
	}

	/**
	 * A relative root is relative to the folder of the configuration that holds it, a {@code -c} override's to the
	 * working directory, and {@code ~user} and {@code $VAR} are ordinary relative text, so each root is one certain
	 * grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesRelativeRootsAgainstTheirLayer() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [\"rel\", \"~other/bin\", \"$HOME/bin\"]\n");

			SandboxWrites fromFile = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(fromFile, fixture.codexHome.resolve("rel")).possible(), "rel").isFalse();
			requireThat(fixture.grantAt(fromFile, fixture.codexHome.resolve("~other/bin")).possible(), "user").
				isFalse();
			requireThat(fixture.grantAt(fromFile, fixture.codexHome.resolve("$HOME/bin")).possible(), "variable").
				isFalse();
			requireThat(fixture.hasGrantAt(fromFile, fixture.project.resolve("rel")), "projectRel").isFalse();

			Launch launch = new Launch(List.of("sandbox_workspace_write.writable_roots=[\"rel\"]"), Optional.empty(),
				Optional.empty(), false, List.of(), false);

			SandboxWrites fromOverride = CodexWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(fromOverride, fixture.project.resolve("rel")).possible(), "override").isFalse();
			requireThat(fixture.hasGrantAt(fromOverride, fixture.codexHome.resolve("rel")), "overrideFile").isFalse();
		}
	}

	/**
	 * A permissions profile's {@code workspace_roots} is a table of folders to a boolean: a folder that maps to
	 * {@code true} is a workspace root that {@code :workspace_roots} entries apply to, and the table is not a value
	 * that CAT cannot read.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsWorkspaceRootsOfAProfileAsATable() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path added = fixture.root.resolve("added");
			Path skipped = fixture.root.resolve("skipped");
			fixture.write(fixture.codexHome.resolve("config.toml"), "default_permissions = \"dev\"\n" +
				"[permissions.dev]\nworkspace_roots = { " + Fixture.toml(added) + " = true, " + Fixture.toml(skipped) +
				" = false }\n[permissions.dev.filesystem]\n\":root\" = \"read\"\n\":workspace_roots\" = \"write\"\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, added).possible(), "added").isFalse();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
			requireThat(fixture.hasGrantAt(writes, skipped), "skipped").isFalse();
			requireThat(fixture.hasGrantAt(writes, fixture.root.getRoot()), "anyFolder").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * An {@code exclude_slash_tmp} or {@code exclude_tmpdir_env_var} that is not a boolean is one that Codex 0.172.0
	 * rejects at load, so the session would not start and grants nothing, not even its working directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNoGrantForAnExcludeNotBoolean() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.codexHome.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nexclude_slash_tmp = \"yes\"\n");

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			requireThat(writes.grants(), "grants").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Codex 0.172.0's observed behaviour with a permissions profile, recorded for each case in a fixture file: a form
	 * that it rejects at load grants nothing, and every other case grants exactly the folders that it let the
	 * observed commands write, each as a certain grant.
	 *
	 * @param name        the name of the case
	 * @param selected    the permissions profile that the session selects
	 * @param posixOnly   {@code true} if the case reads a path as a POSIX system does
	 * @param configuration the configuration of the case, with the folders' placeholders
	 * @param writable    the folders that the commands could write
	 * @param notWritable the folders that the commands could not write
	 * @param rejected    {@code true} if Codex refused to start
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "observedProfiles")
	public void agreesWithTheObservedPermissionsProfiles(String name, String selected, boolean posixOnly,
		String configuration, List<String> writable, List<String> notWritable, boolean rejected) throws IOException
	{
		// Requirement: R-I55
		if (posixOnly && Platform.current().isWindows())
			return;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Map<String, Path> folders = new java.util.LinkedHashMap<>();
			folders.put("project", fixture.project);
			folders.put("other", Files.createDirectories(fixture.root.resolve("other")));
			folders.put("extra", Files.createDirectories(fixture.root.resolve("extra")));
			folders.put("sub", Files.createDirectories(fixture.root.resolve("extra/sub")));
			folders.put("extra2", Files.createDirectories(fixture.root.resolve("extra2")));
			folders.put("home", fixture.userHome);
			folders.put("homex", Files.createDirectories(fixture.userHome.resolve("x")));
			folders.put("homey", Files.createDirectories(fixture.userHome.resolve("y")));
			String text = configuration;
			text = text.replace("@OTHER@", Fixture.escape(folders.get("other"))).
				replace("@EXTRA@", Fixture.escape(folders.get("extra"))).
				replace("@SUB@", Fixture.escape(folders.get("sub"))).
				replace("@EXTRA2@", Fixture.escape(folders.get("extra2")));
			fixture.write(fixture.codexHome.resolve("config.toml"),
				"default_permissions = \"" + selected + "\"\n" + text);

			SandboxWrites writes = CodexWriteGrants.read(fixture.known());

			for (WriteGrant grant : writes.grants())
				requireThat(grant.possible(), "possible").withContext(name, "case").withContext(grant, "grant").isFalse();
			for (Entry<String, Path> folder : folders.entrySet())
			{
				boolean granted = writes.grants().stream().anyMatch(grant -> folder.getValue().startsWith(grant.path())) &&
					writes.denials().stream().noneMatch(denial -> folder.getValue().startsWith(denial));
				boolean expected = writable.contains(folder.getKey());
				if (rejected || expected || notWritable.contains(folder.getKey()))
				{
					requireThat(granted, folder.getKey()).withContext(name, "case").withContext(writes, "writes").
						isEqualTo(expected);
				}
			}
		}
	}

	/**
	 * Reads the cases that Codex 0.172.0 was observed to treat as {@code codex-0.172.0-permission-profiles.txt}
	 * records.
	 *
	 * @return the name, selected profile, whether the case is POSIX-only, configuration, writable folders,
	 *   not-writable folders and whether Codex rejected it, of each case
	 * @throws IOException if the fixture cannot be read
	 */
	@DataProvider
	public static Object[][] observedProfiles() throws IOException
	{
		List<Object[]> cases = new java.util.ArrayList<>();
		try (java.io.InputStream stream = CodexWriteGrantsTest.class.getResourceAsStream(
			"/codex-0.172.0-permission-profiles.txt"))
		{
			requireThat(stream, "stream").isNotNull();
			String text = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			String name = "";
			String selected = "dev";
			boolean posixOnly = false;
			boolean inConfig = false;
			boolean rejected = false;
			StringBuilder configuration = new StringBuilder();
			List<String> writable = new java.util.ArrayList<>();
			List<String> notWritable = new java.util.ArrayList<>();
			for (String line : text.split("\n"))
			{
				if (line.startsWith("#") || line.isBlank() && !inConfig)
					continue;
				if (line.startsWith("case "))
				{
					name = line.substring("case ".length());
					selected = "dev";
					posixOnly = false;
					inConfig = false;
					rejected = false;
					configuration = new StringBuilder();
					writable = new java.util.ArrayList<>();
					notWritable = new java.util.ArrayList<>();
				}
				else if (line.startsWith("select "))
					selected = line.substring("select ".length());
				else if (line.equals("posix-only"))
					posixOnly = true;
				else if (line.equals("config"))
					inConfig = true;
				else if (line.startsWith("writable"))
				{
					inConfig = false;
					writable.addAll(List.of(line.substring("writable".length()).strip().split(" +")));
				}
				else if (line.startsWith("not-writable"))
				{
					inConfig = false;
					notWritable.addAll(List.of(line.substring("not-writable".length()).strip().split(" +")));
				}
				else if (line.equals("rejected"))
				{
					inConfig = false;
					rejected = true;
				}
				else if (line.equals("end"))
				{
					cases.add(new Object[]{name, selected, posixOnly, configuration.toString(), List.copyOf(writable),
						List.copyOf(notWritable), rejected});
				}
				else if (inConfig)
					configuration.append(line).append('\n');
			}
		}
		return cases.toArray(new Object[0][]);
	}

	/**
	 * The folders and files that the test builds.
	 */
	private static final class Fixture
	{
		/**
		 * The command line options of a session that gives none.
		 */
		private static final Launch NO_OPTIONS = new Launch(List.of(), Optional.empty(), Optional.empty(), false,
			List.of(), false);
		private final Path root;
		private final Path userHome;
		private final Path codexHome;
		private final Path systemFolder;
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
			this.root = cleanup.add(Files.createTempDirectory("codex-write-grants-")).toRealPath();
			this.userHome = Files.createDirectories(root.resolve("home/user"));
			this.codexHome = Files.createDirectories(userHome.resolve(".codex"));
			this.systemFolder = Files.createDirectories(root.resolve("etc-codex"));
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
		 * Returns the environment of the session.
		 *
		 * @return the environment
		 */
		private Map<String, String> environment()
		{
			return Map.of("TMPDIR", tmpdir.toString());
		}

		/**
		 * Returns a session whose command line is known.
		 *
		 * @return the session
		 */
		private Session known()
		{
			return session(Optional.of(NO_OPTIONS), List.of());
		}

		/**
		 * Returns a session that was started with options.
		 *
		 * @param launch the options
		 * @return the session
		 */
		private Session known(Launch launch)
		{
			return session(Optional.of(launch), List.of());
		}

		/**
		 * Returns a session.
		 *
		 * @param launch   the command line options, or empty if CAT cannot read them
		 * @param recorded the policies that the session's rollouts record
		 * @return the session
		 */
		private Session session(Optional<Launch> launch, List<Recorded> recorded)
		{
			return session(CodexSystemFolder.at(systemFolder), launch, recorded);
		}

		/**
		 * Returns a session whose command line is known, on a machine whose Codex reads another machine-wide folder.
		 *
		 * @param system the machine-wide folder
		 * @return the session
		 */
		private Session session(CodexSystemFolder system)
		{
			return session(system, Optional.of(NO_OPTIONS), List.of());
		}

		/**
		 * Returns a session.
		 *
		 * @param system   the machine-wide folder
		 * @param launch   the command line options, or empty if CAT cannot read them
		 * @param recorded the policies that the session's rollouts record
		 * @return the session
		 */
		private Session session(CodexSystemFolder system, Optional<Launch> launch, List<Recorded> recorded)
		{
			return new Session(system, List.of(), codexHome, userHome, project, environment(),
				Optional.of(slashTmp), launch, recorded, CodexReleaseFacts.select(null));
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
		 * Quotes a path's text for the inside of a TOML basic string.
		 *
		 * @param path the path
		 * @return the escaped text, without quotes
		 */
		private static String escape(Path path)
		{
			return path.toString().replace("\\", "\\\\");
		}

		/**
		 * Returns the grant that covers a folder, requiring it to exist.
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

		/**
		 * Quotes a path as a TOML string.
		 *
		 * @param path the path
		 * @return the quoted path
		 */
		private static String toml(Path path)
		{
			return toml(path.toString());
		}

		/**
		 * Quotes text as a TOML string. A pattern holds characters that a path cannot, so it is joined to its folder as
		 * text rather than as a path.
		 *
		 * @param text the path or pattern text
		 * @return the quoted text
		 */
		private static String toml(String text)
		{
			return "\"" + text.replace("\\", "\\\\") + "\"";
		}
	}
}
