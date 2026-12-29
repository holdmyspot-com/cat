package com.holdmyspot.cat.claude.installer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Launch;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Session;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WriteGrant;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies that {@link ClaudeWriteGrants} overestimates where Claude Code's sandbox lets commands write: it reports
 * every grant that it cannot rule out, marks the grants that it cannot be sure of as possible, applies only the
 * denials that it is sure of, and lists what it cannot read.
 */
public final class ClaudeWriteGrantsTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeWriteGrantsTest()
	{
	}

	/**
	 * An exact {@code allowWrite} entry of the user's settings is a certain grant that names the setting and the file,
	 * and the project folder and Claude Code's built-in folders are certain grants too.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsExactEntriesAsCertainGrants() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isFalse();
			requireThat(grant.setting(), "setting").contains("sandbox.filesystem.allowWrite").
				contains(fixture.config.resolve("settings.json").toString());
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A session whose settings never enable the sandbox has no grant to report.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNothingWhenSandboxIsOff() throws IOException
	{
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":false,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(fixture.root.resolve("tools")) + "]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(writes.grants(), "grants").isEmpty();
		}
	}

	/**
	 * Settings that never mention the sandbox leave it off, so the grants that they give, and the project folder, are
	 * not reported, while what CAT cannot read still is.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNothingWhenNoSandboxIsSet() throws IOException
	{
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}},\"permissions\":{\"additionalDirectories\":[" +
				Fixture.json(tools) + "],\"allow\":[\"Edit(" + tools.toString().replace("\\", "\\\\") + "/**)\"]}}");
			Path broken = fixture.write(fixture.project.resolve(".claude/settings.json"), "{not json");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(writes.grants(), "grants").isEmpty();
			requireThat(String.join("\n", writes.problems()), "problems").contains(broken.toString());
		}
	}

	/**
	 * A session with no settings at all has no sandbox, so it has no grant, not even for its project folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsNothingWithoutSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(writes.grants(), "grants").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The settings of the highest scope that sets {@code sandbox.enabled} decide whether the sandbox is on, in the order
	 * managed, command line, local, project, user, so a lower scope's value does not matter.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void highestScopeDecidesSandboxEnabled() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"enabled\":false}}");

			SandboxWrites off = ClaudeWriteGrants.read(fixture.known());
			fixture.write(fixture.project.resolve(".claude/settings.local.json"), "{\"sandbox\":{\"enabled\":true}}");
			SandboxWrites localWins = ClaudeWriteGrants.read(fixture.known());
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":false}}");
			SandboxWrites managedWins = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(off.grants(), "projectOverUser").isEmpty();
			WriteGrant grant = fixture.grantAt(localWins, tools);
			requireThat(grant.possible(), "localOverProject").isFalse();
			requireThat(managedWins.grants(), "managedOverLocal").isEmpty();
		}
	}

	/**
	 * A higher scope that may not apply, because CAT cannot tell the session's project folder, leaves the sandbox
	 * possibly on or off, so the grants of a lower scope are possible.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksGrantsPossibleWhenScopeUncertain() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"enabled\":false}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.project), false,
				Optional.empty()));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isTrue();
		}
	}

	/**
	 * Two settings files of one scope that disagree on whether the sandbox is on leave it possibly on, because CAT does
	 * not rank them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksGrantsPossibleWhenOneScopeDisagrees() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.d/10-on.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			fixture.write(managed.resolve("managed-settings.d/20-off.json"), "{\"sandbox\":{\"enabled\":false}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isTrue();
		}
	}

	/**
	 * A pattern entry on macOS may match what its literal part names, so it is a possible grant of that folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksPatternEntryPossibleOnMacos() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.jsonPattern(tools, "b*") + "]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(Platform.MACOS_ARM64));

			WriteGrant grant = fixture.grantAt(writes, tools);
			requireThat(grant.possible(), "possible").isTrue();
			requireThat(grant.setting(), "setting").contains("sandbox.filesystem.allowWrite");
		}
	}

	/**
	 * On Linux and WSL the sandbox drops a pattern entry, so it grants no folder, not even the folder that its literal
	 * part names; a path that is literally named like the pattern is a possible grant of that path.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void dropsPatternEntryOnLinux() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.jsonPattern(tools, "b*") + "," + Fixture.jsonPattern(tools, "x?") +
				"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(Platform.LINUX_X64));

			requireThat(fixture.grants(writes, tools), "grants").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The characters {@code *}, {@code ?}, {@code [} and {@code ]} make an entry a pattern, and a curly brace does
	 * not, so a path with braces names itself.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsBracesAsOrdinaryCharacters() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path braces = fixture.root.resolve("tools").resolve("{a,b}");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(braces) + "," + Fixture.jsonPattern(fixture.root.resolve("tools"),
				"c]") + "]}}}");

			SandboxWrites linux = ClaudeWriteGrants.read(fixture.known(Platform.LINUX_X64));
			SandboxWrites macos = ClaudeWriteGrants.read(fixture.known(Platform.MACOS_ARM64));

			requireThat(fixture.grantAt(linux, braces).possible(), "linuxBraces").isFalse();
			requireThat(fixture.grantAt(macos, braces).possible(), "macosBraces").isFalse();
			requireThat(fixture.grants(linux, fixture.root.resolve("tools")), "linuxBracket").isEmpty();
			requireThat(fixture.grantAt(macos, fixture.root.resolve("tools")).possible(), "macosBracket").isTrue();
		}
	}

	/**
	 * A trailing recursive wildcard names the folder before it, as a certain grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void stripsTrailingRecursiveWildcard() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.jsonPattern(tools, "**") + "]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(Platform.LINUX_X64));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isFalse();
		}
	}

	/**
	 * A relative entry of the sandbox's file settings is relative to the folder that its scope names: the user's
	 * configuration folder for the user's settings and the project folder for the project's, and a single reading
	 * leaves it a certain grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesRelativeEntryPerScope() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"shared\"]}}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[\"mine\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, fixture.config.resolve("shared")).possible(), "user").isFalse();
			requireThat(fixture.grants(writes, fixture.project.resolve("shared")), "userInProject").isEmpty();
			requireThat(fixture.grantAt(writes, fixture.project.resolve("mine")).possible(), "project").isFalse();
		}
	}

	/**
	 * A relative entry of managed settings and of the command line's JSON is relative to the working folder, not to the
	 * folder of the managed settings, and one of a settings file of the command line is relative to that file's folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesRelativeManagedAndFlagEntries() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"from-managed\"]}}}");
			Path flagFolder = Files.createDirectories(fixture.root.resolve("flags"));
			Path flagFile = fixture.write(flagFolder.resolve("flag.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[\"from-file\"]}}}");

			SandboxWrites managedOnly = ClaudeWriteGrants.read(fixture.known(List.of(managed)));
			SandboxWrites json = ClaudeWriteGrants.read(fixture.known(new Launch(List.of(),
				Optional.of("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[\"from-json\"]}}}"),
				Optional.empty(), List.of(), false)));
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			SandboxWrites file = ClaudeWriteGrants.read(fixture.known(new Launch(List.of(),
				Optional.of(flagFile.toString()), Optional.empty(), List.of(), false)));

			requireThat(fixture.grantAt(managedOnly, fixture.project.resolve("from-managed")).possible(), "managed").
				isFalse();
			requireThat(fixture.grants(managedOnly, managed.resolve("from-managed")), "managedFolder").isEmpty();
			requireThat(fixture.grantAt(json, fixture.project.resolve("from-json")).possible(), "json").isFalse();
			requireThat(fixture.grantAt(file, flagFolder.resolve("from-file")).possible(), "file").isFalse();
			requireThat(fixture.grants(file, fixture.project.resolve("from-file")), "fileInProject").isEmpty();
		}
	}

	/**
	 * When CAT does not know which of several folders is the working folder, a relative entry of managed settings is a
	 * possible grant of each of them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksManagedRelativeEntryPerCandidate() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path inner = Files.createDirectories(fixture.project.resolve("inner"));
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"rel\"]}}}");
			Session session = new Session(fixture.userHome, fixture.config, List.of(inner, fixture.project), false,
				Optional.empty(), Optional.empty(), List.of(managed), List.of(), Optional.empty(), Optional.empty(),
				Platform.current());

			SandboxWrites writes = ClaudeWriteGrants.read(session);

			requireThat(fixture.grantAt(writes, inner.resolve("rel")).possible(), "inner").isTrue();
			requireThat(fixture.grantAt(writes, fixture.project.resolve("rel")).possible(), "project").isTrue();
			requireThat(fixture.grants(writes, managed.resolve("rel")), "managedFolder").isEmpty();
		}
	}

	/**
	 * An entry of the sandbox's file settings that starts with two slashes names the absolute path after the first
	 * slash, as a certain grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsDoubleSlashEntryAsAbsolutePath() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			if (!tools.toString().startsWith("/"))
				throw new SkipException("A path that starts with a slash is not absolute on this platform");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"/" + tools + "\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isFalse();
		}
	}

	/**
	 * A permission rule of the form {@code Edit(path)} that allows a path grants it: two slashes start an absolute path,
	 * one slash starts a path relative to the settings' folder, and any other path is relative to the working folder.
	 * A bare name is not matched at any depth.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsEditAllowRules() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true},\"permissions\":" +
				"{\"allow\":[\"Edit(" + Fixture.ruleSpelling(tools) + ")\",\"Edit(/elsewhere)\",\"Edit(docs)\"," +
				"\"Edit(./notes)\"]}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			WriteGrant exact = fixture.grantAt(writes, tools);
			requireThat(exact.possible(), "exactPossible").isFalse();
			requireThat(exact.setting(), "setting").contains("permissions.allow");
			requireThat(fixture.grantAt(writes, fixture.config.resolve("elsewhere")).possible(), "fromSettingsFolder").
				isFalse();
			// A path that starts with one slash is not an absolute path in a rule
			Path absolute = Path.of("/elsewhere");
			if (absolute.isAbsolute())
				requireThat(fixture.grants(writes, absolute), "absolute").isEmpty();
			requireThat(fixture.grantAt(writes, fixture.project.resolve("docs")).possible(), "bare").isFalse();
			requireThat(fixture.grantAt(writes, fixture.project.resolve("notes")).possible(), "dotted").isFalse();
			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().toString().contains("**")), "anyDepth").
				isFalse();
		}
	}

	/**
	 * A path that starts with {@code ~} but not with {@code ~/}, and a path with {@code $VAR}, are ordinary relative
	 * paths: they name a folder below the scope's folder, as certain grants, and not another user's home folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsTildeUserAndVariablesAsLiteralText() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"~someone/tools\",\"$HOME/tools\",\"~/own\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, fixture.config.resolve("~someone/tools")).possible(), "tilde").isFalse();
			requireThat(fixture.grantAt(writes, fixture.config.resolve("$HOME/tools")).possible(), "variable").isFalse();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("own")).possible(), "home").isFalse();
			requireThat(fixture.grants(writes, fixture.userHome.getParent()), "homes").isEmpty();
		}
	}

	/**
	 * Project settings that the release ignores while a more trusted scope forbids unsandboxed commands may still apply
	 * in another release, so their grants are possible rather than left out.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksIgnorableProjectGrantsPossible() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path flag = fixture.write(fixture.root.resolve("flag.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"allowUnsandboxedCommands\":false}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			Launch launch = new Launch(List.of(), Optional.of(flag.toString()), Optional.empty(), List.of(), false);

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isTrue();
		}
	}

	/**
	 * A setting that lifts the sandbox's file restrictions lets commands write every folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsDisabledFilesystemAsEveryFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path file = fixture.config.resolve("settings.json");
			fixture.write(file, "{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"disabled\":true}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			WriteGrant grant = fixture.grantAt(writes, fixture.root.getRoot());
			requireThat(grant.possible(), "possible").isFalse();
			requireThat(grant.setting(), "setting").contains("sandbox.filesystem.disabled").contains(file.toString());
		}
	}

	/**
	 * Project and local settings that the session may not load, because the command line is not known, give possible
	 * grants; when the command line is known and lists the setting sources, a scope that it leaves out gives none.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void appliesSettingSourcesWhenLaunchKnown() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			fixture.write(fixture.project.resolve(".claude/settings.local.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");

			SandboxWrites unknown = ClaudeWriteGrants.read(fixture.session(List.of(fixture.project), true,
				Optional.empty()));
			SandboxWrites known = ClaudeWriteGrants.read(fixture.known());
			SandboxWrites userOnly = ClaudeWriteGrants.read(fixture.known(new Launch(List.of(), Optional.empty(),
				Optional.of(Set.of("user")), List.of(), false)));

			requireThat(fixture.grantAt(unknown, tools).possible(), "unknown").isTrue();
			requireThat(fixture.grantAt(known, tools).possible(), "known").isFalse();
			requireThat(fixture.grants(userOnly, tools), "userOnly").isEmpty();
		}
	}

	/**
	 * A project that the reader cannot tell from other candidate folders gives possible grants only, and each
	 * candidate folder is a possible grant, because any of them may be the project folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksCandidateProjectsPossible() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path inner = Files.createDirectories(fixture.project.resolve("inner"));
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(inner, fixture.project), false,
				Optional.empty()));

			requireThat(fixture.grantAt(writes, tools).possible(), "settings").isTrue();
			requireThat(fixture.grantAt(writes, inner).possible(), "inner").isTrue();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").isTrue();
		}
	}

	/**
	 * The folders of {@code --add-dir} are certain grants, and a relative one resolves against the project folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsAddedDirectories() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Launch launch = new Launch(List.of("extra", fixture.root.resolve("abs").toString()), Optional.empty(),
				Optional.empty(), List.of(), false);

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(launch));

			WriteGrant relative = fixture.grantAt(writes, fixture.project.resolve("extra"));
			requireThat(relative.possible(), "relativePossible").isFalse();
			requireThat(relative.setting(), "setting").contains("--add-dir");
			requireThat(fixture.grantAt(writes, fixture.root.resolve("abs")).possible(), "absolute").isFalse();
		}
	}

	/**
	 * Managed settings are read: a managed grant is certain when one managed source exists, and possible when several
	 * exist, because Claude Code takes one of them and CAT cannot tell which.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsManagedSettings() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I26
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			Path other = Files.createDirectories(fixture.root.resolve("other-managed"));
			Path dropIn = fixture.write(managed.resolve("managed-settings.d/10-sandbox.json"),
				"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");

			SandboxWrites one = ClaudeWriteGrants.read(fixture.known(List.of(managed, other)));
			fixture.write(other.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			SandboxWrites several = ClaudeWriteGrants.read(fixture.known(List.of(managed, other)));

			WriteGrant certain = fixture.grantAt(one, tools);
			requireThat(certain.possible(), "onePossible").isFalse();
			requireThat(certain.setting(), "setting").contains(dropIn.toString());
			requireThat(fixture.grantAt(several, tools).possible(), "severalPossible").isTrue();
		}
	}

	/**
	 * Managed settings that let only managed permission rules grant access make the grants of the other settings
	 * possible, because CAT does not know which of them the release applies.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksGrantsPossibleUnderManagedRules() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"),
				"{\"sandbox\":{\"enabled\":true},\"allowManagedPermissionRulesOnly\":true}");
			fixture.write(fixture.config.resolve("settings.json"), "{\"permissions\":{\"additionalDirectories\":[" +
				Fixture.json(tools) + "]}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isTrue();
		}
	}

	/**
	 * Managed settings that restrict the network's domains do not restrict permission rules, so the permission grants of
	 * the other settings stay certain.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsPermissionGrantsUnderDomains() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true,\"network\":" +
				"{\"allowManagedDomainsOnly\":true}}}");
			fixture.write(fixture.config.resolve("settings.json"), "{\"permissions\":{\"additionalDirectories\":[" +
				Fixture.json(tools) + "]}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isFalse();
		}
	}

	/**
	 * The settings of the project and of the local scope are not trusted when an administrator forbids unsandboxed
	 * commands, so the grants that they give are possible, not certain.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksLocalGrantsPossibleUnderMandate() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path flag = fixture.write(fixture.root.resolve("flag.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"allowUnsandboxedCommands\":false}}");
			fixture.write(fixture.project.resolve(".claude/settings.local.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			Launch launch = new Launch(List.of(), Optional.of(flag.toString()), Optional.empty(), List.of(), false);

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(launch));

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isTrue();
		}
	}

	/**
	 * The highest scope that sets {@code sandbox.filesystem.disabled} decides it, so a lower scope that lifts the
	 * sandbox's file restrictions grants nothing when a higher scope restores them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void highestScopeDecidesFilesystemLift() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"disabled\":true}}}");
			fixture.write(fixture.project.resolve(".claude/settings.local.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"disabled\":false}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grants(writes, fixture.root.getRoot()), "root").isEmpty();
		}
	}

	/**
	 * A settings file that cannot be parsed is listed as a problem that names the file, and the grants of the other
	 * files still count.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listsUnreadableFilesAsProblems() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			Path broken = fixture.write(fixture.project.resolve(".claude/settings.json"), "{not json");
			Path unreadable = fixture.write(fixture.root.resolve("preferences.plist"), "<plist/>");
			Session session = new Session(fixture.userHome, fixture.config, List.of(fixture.project), true,
				Optional.empty(), Optional.empty(), List.of(), List.of(unreadable), Optional.of(Fixture.NO_OPTIONS),
				Optional.empty(), Platform.current());

			SandboxWrites writes = ClaudeWriteGrants.read(session);

			requireThat(fixture.grantAt(writes, tools), "grant").isNotNull();
			requireThat(String.join("\n", writes.problems()), "problems").contains(broken.toString()).
				contains(unreadable.toString());
		}
	}

	/**
	 * A denial that names exactly one folder counts, and a denial that holds a pattern, or that comes from settings
	 * that may not apply, does not, because CAT is not certain of it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void appliesOnlyCertainDenials() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path viaRule = fixture.root.resolve("by-rule");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"denyWrite\":[" + Fixture.json(tools.resolve("private")) + "," + Fixture.jsonPattern(tools, "p*") +
				"]}},\"permissions\":{\"deny\":[\"Edit(" + Fixture.ruleSpelling(viaRule) + ")\"]}}");

			SandboxWrites known = ClaudeWriteGrants.read(fixture.known());
			SandboxWrites candidates = ClaudeWriteGrants.read(fixture.session(List.of(fixture.project), false,
				Optional.empty()));

			requireThat(known.denials(), "denials").contains(tools.resolve("private")).contains(viaRule).
				doesNotContain(tools);
			requireThat(known.denials().stream().anyMatch(denial -> denial.toString().contains("*")), "pattern").
				isFalse();
			requireThat(candidates.denials(), "candidateDenials").contains(tools.resolve("private"));
		}
	}

	/**
	 * A denial from a project's settings that CAT cannot tie to the session does not count.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void ignoresDenialsOfProjectsThatMayNotApply() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"denyWrite\":[" + Fixture.json(tools) + "]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.project), false,
				Optional.empty()));

			requireThat(writes.denials(), "denials").doesNotContain(tools);
		}
	}

	/**
	 * Claude Code takes a user, project, local or command line settings file whose sandbox or permission settings hold
	 * a value that its schema rejects out of effect as a whole, so nothing in the file counts: not its grants, not its
	 * denials and not the sandbox it enables. A user's settings that enable the sandbox keep their grants, and nothing
	 * is left uncertain or listed as unreadable.
	 *
	 * @param settings the content of the project's settings file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "rejectedSettings")
	public void skipsSettingsFileWithRejectedValue(String settings) throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path mine = fixture.root.resolve("mine");
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(mine) + "]}}}");
			fixture.write(fixture.project.resolve(".claude/settings.json"), settings.replace("TOOLS",
				Fixture.json(tools)));

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, mine).possible(), "mine").withContext(settings, "settings").isFalse();
			requireThat(fixture.grants(writes, tools), "tools").withContext(settings, "settings").isEmpty();
			requireThat(fixture.grants(writes, fixture.root.getRoot()), "root").withContext(settings, "settings").
				isEmpty();
			requireThat(writes.denials(), "denials").withContext(settings, "settings").
				doesNotContain(tools.resolve("secret"));
			requireThat(writes.problems(), "problems").withContext(settings, "settings").isEmpty();
		}
	}

	/**
	 * Returns settings that Claude Code's schema rejects, each with a grant of {@code TOOLS} that is not in effect.
	 *
	 * @return each content of a project's settings file
	 */
	@DataProvider
	public static Object[][] rejectedSettings()
	{
		String grant = "\"allowWrite\":[TOOLS]";
		return new Object[][]
			{
				{"{\"sandbox\":{\"filesystem\":{\"allowWrite\":5}}}"},
				{"{\"sandbox\":{\"filesystem\":{\"allowWrite\":TOOLS}}}"},
				{"{\"sandbox\":{\"filesystem\":{\"allowWrite\":[TOOLS,{\"b\":1}]}}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + ",\"denyWrite\":\"x\"}}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + ",\"denyWrite\":[7]}}}"},
				{"{\"sandbox\":{\"enabled\":\"yes\",\"filesystem\":{" + grant + "}}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + ",\"disabled\":\"yes\"}}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "},\"allowUnsandboxedCommands\":0}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "}},\"permissions\":{\"additionalDirectories\":{\"a\":1}}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "}},\"permissions\":{\"additionalDirectories\":[TOOLS,3]}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "}},\"permissions\":{\"allow\":true}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "}},\"permissions\":{\"deny\":\"Edit(//x)\"}}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "}},\"permissions\":[]}"},
				{"{\"sandbox\":{\"filesystem\":{" + grant + "}},\"allowManagedPermissionRulesOnly\":\"yes\"}"},
				{"{\"sandbox\":{\"network\":{\"allowManagedDomainsOnly\":\"yes\"},\"filesystem\":{" + grant + "}}}"},
				{"{\"sandbox\":{\"filesystem\":\"all\",\"enabled\":true}}"},
				{"{\"sandbox\":\"all\",\"permissions\":{\"additionalDirectories\":[TOOLS]}}"}
			};
	}

	/**
	 * A settings file that Claude Code takes out of effect adds nothing in any scope that is not managed: not the
	 * sandbox that it enables and not its grants, whichever file holds it.
	 *
	 * @param scope the file that holds the rejected value
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "settingsFiles")
	public void skipsRejectedFileInEveryScope(String scope) throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			String settings = "{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" + Fixture.json(tools) +
				"],\"denyWrite\":5}}}";
			Launch launch = fixture.writeScope(scope, settings).launch();

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(launch));

			requireThat(writes.grants(), "grants").withContext(scope, "scope").isEmpty();
			requireThat(writes.problems(), "problems").withContext(scope, "scope").isEmpty();
		}
	}

	/**
	 * A release that CAT has not scanned may read a settings file that the scanned releases ignore, so the reading
	 * says that its list of folders is incomplete, and names the settings and the setting that CAT cannot read. A
	 * scanned release ignores the file, so its list is complete.
	 *
	 * @param scope the file that holds the rejected value
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "settingsFiles")
	public void saysIgnoredFileLeavesListIncomplete(String scope) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			String settings = "{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"denyWrite\":5}}}";
			Written written = fixture.writeScope(scope, settings);

			SandboxWrites unscanned = ClaudeWriteGrants.read(fixture.released("2.1.358", written.launch()));
			SandboxWrites scanned = ClaudeWriteGrants.read(fixture.released("2.1.337", written.launch()));

			requireThat(String.join("\n", unscanned.problems()), "problems").withContext(scope, "scope").
				contains("this list of folders may be incomplete").contains("sandbox.filesystem.denyWrite").
				contains("2.1.358").contains(written.source());
			requireThat(scanned.problems(), "problems").withContext(scope, "scope").isEmpty();
		}
	}

	/**
	 * Returns the settings files that are not managed.
	 *
	 * @return each file's scope
	 */
	@DataProvider
	public static Object[][] settingsFiles()
	{
		return new Object[][]{{"user"}, {"project"}, {"local"}, {"file"}, {"json"}};
	}

	/**
	 * A permission rule of the wrong type is dropped by Claude Code and the rest of the file stays in effect, in a
	 * scope that is not managed: the other rules count and nothing is left uncertain.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void dropsPermissionRuleOfTheWrongType() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			String secret = Fixture.ruleSpelling(tools.resolve("secret"));
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true},\"permissions\":" +
				"{\"allow\":[5,\"Edit(" + Fixture.ruleSpelling(tools) + ")\",null],\"deny\":[{\"a\":1},\"Edit(" +
				secret + ")\"]}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isFalse();
			requireThat(fixture.grants(writes, fixture.root.getRoot()), "root").isEmpty();
			requireThat(writes.denials(), "denials").contains(tools.resolve("secret"));
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * In managed settings, Claude Code ignores a setting of the wrong type and keeps the rest of the document: a grant
	 * list that is not a list gives nothing, and the sandbox that the document enables stays on.
	 *
	 * @param filesystem the {@code sandbox} setting of the managed document
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "ignoredManagedSettings")
	public void ignoresManagedSettingOfTheWrongType(String filesystem) throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), filesystem.replace("TOOLS",
				Fixture.json(tools)));

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").withContext(filesystem,
				"settings").isFalse();
			requireThat(fixture.grants(writes, tools), "tools").withContext(filesystem, "settings").isEmpty();
			requireThat(fixture.grants(writes, fixture.root.getRoot()), "root").withContext(filesystem, "settings").
				isEmpty();
			requireThat(writes.problems(), "problems").withContext(filesystem, "settings").isEmpty();
		}
	}

	/**
	 * Returns managed settings that hold a value of the wrong type, which Claude Code ignores.
	 *
	 * @return each content of a managed settings file
	 */
	@DataProvider
	public static Object[][] ignoredManagedSettings()
	{
		return new Object[][]
			{
				{"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":5}}}"},
				{"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":TOOLS}}}"},
				{"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[3,{\"b\":1}]}}}"},
				{"{\"sandbox\":{\"enabled\":true,\"filesystem\":\"all\"}}"},
				{"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"disabled\":\"yes\",\"allowWrite\":[3]}}}"},
				{"{\"sandbox\":{\"enabled\":\"yes\",\"filesystem\":{\"allowWrite\":5}}}"},
				{"{\"sandbox\":{\"enabled\":true},\"permissions\":{\"allow\":\"Edit(//x)\"}}"},
				{"{\"sandbox\":{\"enabled\":true},\"permissions\":{\"additionalDirectories\":{\"a\":1}}}"}
			};
	}

	/**
	 * In managed settings, Claude Code drops the entries of a grant list that are not strings and keeps the others.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsStringEntriesOfManagedGrantList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path more = fixture.root.resolve("more");
			Path rules = fixture.root.resolve("rules");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + ",5]}},\"permissions\":{\"additionalDirectories\":[" +
				Fixture.json(more) + ",{\"a\":1}],\"allow\":[7,\"Edit(" + Fixture.ruleSpelling(rules) + ")\"]}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(fixture.grantAt(writes, tools).possible(), "tools").isFalse();
			requireThat(fixture.grantAt(writes, more).possible(), "more").isFalse();
			requireThat(fixture.grantAt(writes, rules).possible(), "rules").isFalse();
			requireThat(fixture.grants(writes, fixture.root.getRoot()), "root").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * In managed settings, a {@code denyWrite} that Claude Code cannot read in full withholds the {@code allowWrite} of
	 * the same block, so that no grant is left that the denial might have limited, and the entries of the denial that it
	 * can read still apply.
	 *
	 * @param denyWrite the {@code denyWrite} setting
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "unreadableDenials")
	public void withholdsGrantsOfUnreadableDenial(String denyWrite) throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "],\"denyWrite\":" + denyWrite.replace("TOOLS",
				Fixture.json(tools.resolve("secret"))) + "}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(List.of(managed)));

			requireThat(fixture.grants(writes, tools), "tools").withContext(denyWrite, "denyWrite").isEmpty();
			requireThat(fixture.grants(writes, fixture.root.getRoot()), "root").withContext(denyWrite, "denyWrite").
				isEmpty();
			requireThat(fixture.grantAt(writes, fixture.project).possible(), "project").withContext(denyWrite,
				"denyWrite").isFalse();
			requireThat(writes.problems(), "problems").withContext(denyWrite, "denyWrite").isEmpty();
		}
	}

	/**
	 * Returns {@code denyWrite} settings that Claude Code cannot read in full.
	 *
	 * @return each setting's content
	 */
	@DataProvider
	public static Object[][] unreadableDenials()
	{
		return new Object[][]{{"\"x\""}, {"5"}, {"[7]"}, {"[TOOLS,7]"}};
	}

	/**
	 * In managed settings, a {@code permissions.deny} that Claude Code cannot read at all withholds the permission
	 * grants of the same block, and a list that it reads in part keeps its readable rules and withholds nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void withholdsRulesOfUnreadableDeny() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path rules = fixture.root.resolve("rules");
			Path more = fixture.root.resolve("more");
			Path kept = fixture.root.resolve("kept");
			Path sandboxWrite = fixture.root.resolve("sandbox-write");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			Path other = Files.createDirectories(fixture.root.resolve("other"));
			String allow = "\"allow\":[\"Edit(" + Fixture.ruleSpelling(rules) + ")\"],\"additionalDirectories\":[" +
				Fixture.json(more) + "]";
			String sandbox = "\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				Fixture.json(sandboxWrite) + "]}}";
			fixture.write(managed.resolve("managed-settings.json"), "{" + sandbox + ",\"permissions\":{" + allow +
				",\"deny\":\"Edit(//x)\"}}");
			fixture.write(other.resolve("managed-settings.json"), "{" + sandbox + ",\"permissions\":{" + allow +
				",\"deny\":[5,\"Edit(" + Fixture.ruleSpelling(kept) + ")\"]}}");

			SandboxWrites unreadable = ClaudeWriteGrants.read(fixture.known(List.of(managed)));
			SandboxWrites partial = ClaudeWriteGrants.read(fixture.known(List.of(other)));

			requireThat(fixture.grants(unreadable, rules), "rules").isEmpty();
			requireThat(fixture.grants(unreadable, more), "more").isEmpty();
			requireThat(fixture.grantAt(unreadable, sandboxWrite).possible(), "sandboxWrite").isFalse();
			requireThat(fixture.grantAt(partial, rules).possible(), "partialRules").isFalse();
			requireThat(fixture.grantAt(partial, more).possible(), "partialMore").isFalse();
			requireThat(partial.denials(), "partialDenials").contains(kept);
			requireThat(unreadable.problems(), "unreadableProblems").isEmpty();
			requireThat(partial.problems(), "partialProblems").isEmpty();
		}
	}

	/**
	 * In managed settings, Claude Code reads the strings {@code "true"} and {@code "false"} of a Boolean setting that it
	 * can restrict as that Boolean, and any other value as the restrictive one: the sandbox is on, and the filesystem is
	 * not lifted.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsManagedBooleanRestrictively() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			Path off = Files.createDirectories(fixture.root.resolve("off"));
			Path words = Files.createDirectories(fixture.root.resolve("words"));
			fixture.write(managed.resolve("managed-settings.json"),
				"{\"sandbox\":{\"enabled\":\"yes\",\"filesystem\":{\"disabled\":\"yes\"}}}");
			fixture.write(off.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":\"false\"}}");
			fixture.write(words.resolve("managed-settings.json"),
				"{\"sandbox\":{\"enabled\":\"true\",\"filesystem\":{\"disabled\":\"false\"}}}");

			SandboxWrites restrictive = ClaudeWriteGrants.read(fixture.known(List.of(managed)));
			SandboxWrites disabled = ClaudeWriteGrants.read(fixture.known(List.of(off)));
			SandboxWrites spelled = ClaudeWriteGrants.read(fixture.known(List.of(words)));

			requireThat(fixture.grantAt(restrictive, fixture.project).possible(), "restrictive").isFalse();
			requireThat(fixture.grants(restrictive, fixture.root.getRoot()), "restrictiveRoot").isEmpty();
			requireThat(disabled.grants(), "disabled").isEmpty();
			requireThat(fixture.grantAt(spelled, fixture.project).possible(), "spelled").isFalse();
			requireThat(fixture.grants(spelled, fixture.root.getRoot()), "spelledRoot").isEmpty();
			requireThat(restrictive.problems(), "problems").isEmpty();
		}
	}

	/**
	 * In managed settings, a {@code sandbox} or {@code sandbox.filesystem} that is not an object leaves its locks at
	 * their restrictive values, apart from {@code sandbox.enabled}: unsandboxed commands are forbidden, so the user's
	 * {@code true} outranks the local {@code false}, and a lower scope cannot lift the filesystem.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void managedNonObjectKeepsLocks() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"),
				"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"disabled\":true}}}");
			fixture.write(fixture.project.resolve(".claude/settings.local.json"), "{\"sandbox\":{\"enabled\":false}}");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":\"on\"}");
			Path nested = Files.createDirectories(fixture.root.resolve("nested"));
			fixture.write(nested.resolve("managed-settings.json"),
				"{\"sandbox\":{\"enabled\":true,\"filesystem\":\"all\"}}");

			SandboxWrites sandbox = ClaudeWriteGrants.read(fixture.known(List.of(managed)));
			SandboxWrites filesystem = ClaudeWriteGrants.read(fixture.known(List.of(nested)));

			requireThat(sandbox.grants(), "sandboxGrants").isNotEmpty();
			requireThat(fixture.grantAt(sandbox, fixture.project).possible(), "sandbox").isFalse();
			requireThat(fixture.grants(sandbox, fixture.root.getRoot()), "sandboxRoot").isEmpty();
			requireThat(filesystem.grants(), "filesystemGrants").isNotEmpty();
			requireThat(fixture.grants(filesystem, fixture.root.getRoot()), "filesystemRoot").isEmpty();
			requireThat(sandbox.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Claude Code's built-in write folders in the user's home folder are possible grants, because a setting that keeps
	 * commands from reading one of them takes it away.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void homeWriteFoldersArePossible() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			for (String inside : List.of(".npm/_logs", ".claude/debug"))
				requireThat(fixture.grantAt(writes, fixture.userHome.resolve(inside)).possible(), inside).isTrue();
		}
	}

	/**
	 * The folder that {@code CLAUDE_TMPDIR} names is a possible grant: Claude Code sets it to the temporary folder that
	 * the sandbox lets commands write, unless it was already set.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void fallbackTemporaryFolderIsPossible() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path fallback = Files.createDirectories(fixture.root.resolve("tmp/claude-1000"));
			Session session = new Session(fixture.userHome, fixture.config, List.of(fixture.project), true,
				Optional.empty(), Optional.of(fallback), List.of(), List.of(), Optional.of(Fixture.NO_OPTIONS),
				Optional.empty(), Platform.current());

			SandboxWrites writes = ClaudeWriteGrants.read(session);

			requireThat(fixture.grantAt(writes, fallback).possible(), "possible").isTrue();
		}
	}

	/**
	 * The sandbox keeps commands from writing the settings and extensions in {@code .claude} and {@code .mcp.json} in
	 * the project folder and its ancestors, and the named paths in the configuration folder, but not the rest of those
	 * folders.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deniesOnlyProtectedClaudePaths() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(writes.denials(), "denials").contains(fixture.project.resolve(".claude/settings.json")).
				contains(fixture.project.resolve(".claude/hooks")).contains(fixture.project.resolve(".mcp.json")).
				contains(fixture.root.resolve(".claude/skills")).contains(fixture.root.resolve(".mcp.json")).
				contains(fixture.config.resolve("hooks")).contains(fixture.config.resolve("local")).
				doesNotContain(fixture.config).doesNotContain(fixture.project.resolve(".claude"));
		}
	}

	/**
	 * On Windows a path of the sandbox's file settings that starts with {@code %USERPROFILE%} or {@code ~\} names a
	 * folder in the user's home folder, one that starts with {@code %APPDATA%} possibly names one, as Claude Code
	 * expands them, and the same text in {@code permissions.additionalDirectories} stays literal.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void expandsWindowsHomeVariables() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"%USERPROFILE%/tools\",\"%appdata%/npm\",\" ~\\\\bin\"]}}," +
				"\"permissions\":{\"additionalDirectories\":[\"%USERPROFILE%/listed\"]}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known(Platform.WINDOWS_X64));

			Path roaming = fixture.userHome.resolve("AppData").resolve("Roaming");
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("tools")).possible(), "tools").isFalse();
			requireThat(fixture.grantAt(writes, roaming.resolve("npm")).possible(), "npm").isTrue();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("bin")).possible(), "bin").isFalse();
			requireThat(fixture.grants(writes, fixture.userHome.resolve("listed")), "listed").isEmpty();
		}
	}

	/**
	 * A working folder that git links to its shared git folder as Claude Code expects, with its git folder in the
	 * shared folder's {@code worktrees} folder and a link back to the working folder, keeps commands from writing the
	 * shared folder's hooks and configuration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deniesLinkedWorkTreeHooks() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path common = Files.createDirectories(fixture.root.resolve("repository/.git/hooks")).getParent();
			Path gitDirectory = fixture.write(common.resolve("worktrees/project/commondir"), "../..\n").getParent();
			fixture.write(gitDirectory.resolve("gitdir"), fixture.project.resolve(".git") + "\n");
			fixture.write(fixture.project.resolve(".git"), "gitdir: " + gitDirectory + "\n");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(writes.denials(), "denials").contains(common.resolve("hooks")).
				contains(common.resolve("config"));
		}
	}

	/**
	 * A working folder whose git folder lies outside a shared folder's {@code worktrees} folder may not get Claude
	 * Code's denials of the shared folder's hooks and configuration, so they do not count.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unusualWorkTreeHooksAreUncertain() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path common = Files.createDirectories(fixture.root.resolve("repository/.git/hooks")).getParent();
			Path gitDirectory = fixture.write(fixture.root.resolve("links/project/commondir"),
				common + "\n").getParent();
			fixture.write(gitDirectory.resolve("gitdir"), fixture.project.resolve(".git") + "\n");
			fixture.write(fixture.project.resolve(".git"), "gitdir: " + gitDirectory + "\n");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(writes.denials(), "denials").doesNotContain(common.resolve("hooks")).
				doesNotContain(common.resolve("config"));
		}
	}

	/**
	 * The managed {@code sandbox.enabledPlatforms} turns Claude Code's sandbox off on a platform that it leaves out:
	 * an empty list leaves out every platform, a Linux session counts as both {@code linux} and {@code wsl}, a
	 * managed folder that sets no list may enable every platform, and a value that is not a list cannot be ruled out.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void managedListLeavesOutPlatform() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			Path unlisted = Files.createDirectories(fixture.root.resolve("unlisted"));
			fixture.write(unlisted.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path managedFile = managed.resolve("managed-settings.json");

			fixture.write(managedFile, "{\"sandbox\":{\"enabledPlatforms\":[\"linux\",\"macos\"]}}");
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.WINDOWS_X64)),
				"windowsLeftOut").isFalse();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.MACOS_ARM64)),
				"macosListed").isTrue();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed, unlisted),
				Platform.WINDOWS_X64)), "otherFolderSetsNoList").isTrue();

			fixture.write(managedFile, "{\"sandbox\":{\"enabledPlatforms\":[\"windows\"]}}");
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.WINDOWS_X64)),
				"windowsListed").isTrue();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.LINUX_X64)),
				"linuxLeftOut").isFalse();

			fixture.write(managedFile, "{\"sandbox\":{\"enabledPlatforms\":[]}}");
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.WINDOWS_X64)),
				"emptyList").isFalse();

			fixture.write(managedFile, "{\"sandbox\":{\"enabledPlatforms\":[\"wsl\"]}}");
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.LINUX_X64)),
				"wslListed").isTrue();

			fixture.write(managedFile, "{\"sandbox\":{\"enabledPlatforms\":\"linux\"}}");
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed), Platform.WINDOWS_X64)),
				"notAList").isTrue();
		}
	}

	/**
	 * A Linux session whose managed {@code sandbox.enabledPlatforms} leaves out both {@code linux} and {@code wsl} runs
	 * without Claude Code's sandbox although its settings turn the sandbox on, so it reports no grant and no denial,
	 * while a list that names {@code linux} keeps them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void managedListTurnsLinuxSandboxOff() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "],\"denyWrite\":[" + Fixture.json(tools.resolve("bin")) +
				"]}}}");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			Path managedFile = fixture.write(managed.resolve("managed-settings.json"),
				"{\"sandbox\":{\"enabledPlatforms\":[\"macos\",\"windows\"]}}");

			SandboxWrites off = ClaudeWriteGrants.read(fixture.known(List.of(managed), Platform.LINUX_X64));
			requireThat(off.grants(), "grants").isEmpty();
			requireThat(off.denials(), "denials").isEmpty();

			fixture.write(managedFile, "{\"sandbox\":{\"enabledPlatforms\":[\"linux\"]}}");
			SandboxWrites on = ClaudeWriteGrants.read(fixture.known(List.of(managed), Platform.LINUX_X64));
			requireThat(fixture.grantAt(on, tools).possible(), "listed").isFalse();
			requireThat(on.denials(), "listedDenials").isNotEmpty();
		}
	}

	/**
	 * The user's {@code sandbox.enabled: true} keeps the sandbox on although the local settings turn it off, while
	 * the managed settings forbid unsandboxed commands and do not set {@code sandbox.enabled}, so the user's grants
	 * are certain; without that restriction, or when the managed settings turn the sandbox off, the local settings
	 * decide.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void userEnableOutranksLocalWhenForbidden() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + Fixture.json(tools) + "]}}}");
			fixture.write(fixture.project.resolve(".claude/settings.local.json"), "{\"sandbox\":{\"enabled\":false}}");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			requireThat(ClaudeWriteGrants.read(fixture.known(List.of(managed))).grants(), "notForbidden").isEmpty();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed))), "notForbiddenMay").
				isFalse();

			Path managedFile = fixture.write(managed.resolve("managed-settings.json"),
				"{\"sandbox\":{\"allowUnsandboxedCommands\":false}}");
			SandboxWrites forbidden = ClaudeWriteGrants.read(fixture.known(List.of(managed)));
			requireThat(fixture.grantAt(forbidden, tools).possible(), "forbidden").isFalse();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.known(List.of(managed))), "forbiddenMay").isTrue();

			fixture.write(managedFile, "{\"sandbox\":{\"enabled\":false,\"allowUnsandboxedCommands\":false}}");
			requireThat(ClaudeWriteGrants.read(fixture.known(List.of(managed))).grants(), "managedOff").isEmpty();
		}
	}

	/**
	 * The protected paths follow the release: before 2.1.337 Claude Code protects the whole {@code .claude} folder of
	 * each folder that commands may write and its whole configuration folder, and nothing above the working folder.
	 *
	 * @param release the release of Claude Code
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "releasesBeforeProtectionChange")
	public void olderReleaseProtectsWholeFolders(String release) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.released(release, List.of(),
				Fixture.platformForOldRelease()));

			requireThat(writes.denials(), "denials").contains(fixture.project.resolve(".claude")).
				contains(fixture.config).doesNotContain(fixture.project.resolve(".mcp.json")).
				doesNotContain(fixture.root.resolve(".mcp.json"));
		}
	}

	/**
	 * Supplies releases that protect whole folders.
	 *
	 * @return the releases, one below the oldest scanned one included
	 */
	@DataProvider
	public Object[][] releasesBeforeProtectionChange()
	{
		return new Object[][]{{"2.1.300"}, {"2.1.318"}, {"2.1.336"}};
	}

	/**
	 * From 2.1.337 on, Claude Code protects single paths of the {@code .claude} folder, and {@code .mcp.json} in the
	 * working folder and its ancestors.
	 *
	 * @param release the release of Claude Code
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "releasesAfterProtectionChange")
	public void newerReleaseProtectsSinglePaths(String release) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.released(release));

			requireThat(writes.denials(), "denials").doesNotContain(fixture.project.resolve(".claude")).
				doesNotContain(fixture.config).contains(fixture.project.resolve(".mcp.json")).
				contains(fixture.root.resolve(".mcp.json")).contains(fixture.config.resolve("hooks"));
		}
	}

	/**
	 * Supplies releases that protect single paths.
	 *
	 * @return the releases, one above the newest scanned one included
	 */
	@DataProvider
	public Object[][] releasesAfterProtectionChange()
	{
		return new Object[][]{{"2.1.337"}, {"2.1.358"}};
	}

	/**
	 * While unsandboxed commands are forbidden, the user's {@code true} outranks a local {@code false} from 2.1.337
	 * on, and an older release skips only a project's {@code false}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void sandboxSwitchFollowsRelease() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"),
				"{\"sandbox\":{\"allowUnsandboxedCommands\":false}}");
			Platform platform = Fixture.platformForOldRelease();
			Path local = fixture.write(fixture.project.resolve(".claude/settings.local.json"),
				"{\"sandbox\":{\"enabled\":false}}");
			requireThat(ClaudeWriteGrants.read(fixture.released("2.1.318", List.of(managed), platform)).grants(),
				"oldLocal").isEmpty();
			requireThat(ClaudeWriteGrants.read(fixture.released("2.1.337", List.of(managed), Platform.current())).grants(),
				"newLocal").isNotEmpty();

			Files.delete(local);
			fixture.write(fixture.project.resolve(".claude/settings.json"), "{\"sandbox\":{\"enabled\":false}}");

			requireThat(ClaudeWriteGrants.read(fixture.released("2.1.318", List.of(managed), platform)).grants(),
				"oldProject").isNotEmpty();
		}
	}

	/**
	 * Before 2.1.337, Claude Code runs no sandbox on native Windows and reads no {@code sandbox.enabledPlatforms}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void platformsFollowRelease() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.released("2.1.318", List.of(),
				Platform.WINDOWS_X64)), "oldWindows").isFalse();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.released("2.1.337", List.of(),
				Platform.WINDOWS_X64)), "newWindows").isTrue();
			SandboxWrites oldWindows = ClaudeWriteGrants.read(fixture.released("2.1.318", List.of(),
				Platform.WINDOWS_X64));
			requireThat(oldWindows.grants(), "oldWindowsGrants").isEmpty();
			requireThat(oldWindows.denials(), "oldWindowsDenials").isEmpty();
			Path managed = Files.createDirectories(fixture.root.resolve("managed"));
			fixture.write(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabledPlatforms\":[]}}");

			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.released("2.1.318", List.of(managed),
				Platform.LINUX_X64)), "oldList").isTrue();
			requireThat(ClaudeWriteGrants.mayEnableSandbox(fixture.released("2.1.337", List.of(managed),
				Platform.LINUX_X64)), "newList").isFalse();
		}
	}

	/**
	 * Before 2.1.337, Claude Code drops a managed {@code sandbox} or {@code sandbox.filesystem} that is not an object,
	 * so the user's {@code sandbox.filesystem.disabled} lets commands write everywhere; from 2.1.337 on, the managed
	 * value keeps the filesystem sandbox on.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void managedNonObjectLocksFollowRelease() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"),
				"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"disabled\":true}}}");
			Path sandbox = Files.createDirectories(fixture.root.resolve("sandbox"));
			fixture.write(sandbox.resolve("managed-settings.json"), "{\"sandbox\":\"on\"}");
			Path filesystem = Files.createDirectories(fixture.root.resolve("filesystem"));
			fixture.write(filesystem.resolve("managed-settings.json"), "{\"sandbox\":{\"filesystem\":\"all\"}}");
			Path everything = fixture.root.getRoot();

			for (Path managed : List.of(sandbox, filesystem))
			{
				SandboxWrites old = ClaudeWriteGrants.read(fixture.released("2.1.318", List.of(managed),
					Platform.LINUX_X64));
				SandboxWrites current = ClaudeWriteGrants.read(fixture.released("2.1.337", List.of(managed),
					Platform.LINUX_X64));
				requireThat(fixture.grants(old, everything), "oldGrants").withContext(managed, "managed").isNotEmpty();
				requireThat(current.grants(), "newGrants").withContext(managed, "managed").isNotEmpty();
				requireThat(fixture.grants(current, everything), "newRoot").withContext(managed, "managed").isEmpty();
			}
		}
	}

	/**
	 * Settings that a test gave to a session.
	 *
	 * @param launch the options that the session was started with
	 * @param source the text that names the settings: their file, or the option that holds them
	 */
	private record Written(Launch launch, String source)
	{
	}

	/**
	 * Test data: a project, a configuration folder and a home folder in one temporary folder.
	 */
	private static final class Fixture
	{
		/**
		 * The command line options of a session that gives none.
		 */
		private static final Launch NO_OPTIONS = new Launch(List.of(), Optional.empty(), Optional.empty(), List.of(),
			false);
		private final Path root;
		private final Path userHome;
		private final Path config;
		private final Path project;

		/**
		 * Creates the folders.
		 *
		 * @param cleanup removes the temporary folder
		 * @throws IOException if the folders cannot be created
		 */
		private Fixture(TemporaryDirectories cleanup) throws IOException
		{
			this.root = cleanup.add(Files.createTempDirectory("claude-write-grants-")).toRealPath();
			this.userHome = Files.createDirectories(root.resolve("home/user"));
			this.config = Files.createDirectories(userHome.resolve(".claude"));
			this.project = Files.createDirectories(root.resolve("project"));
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
		 * Returns a session whose project folder and command line are known.
		 *
		 * @return the session
		 */
		private Session known()
		{
			return session(List.of(project), true, Optional.of(NO_OPTIONS));
		}

		/**
		 * Returns a session whose project folder is known and that was started with options.
		 *
		 * @param launch the options
		 * @return the session
		 */
		private Session known(Launch launch)
		{
			return session(List.of(project), true, Optional.of(launch));
		}

		/**
		 * Returns a session whose project folder and command line are known, with managed settings folders.
		 *
		 * @param managedDirectories the folders that may hold managed settings
		 * @return the session
		 */
		private Session known(List<Path> managedDirectories)
		{
			return new Session(userHome, config, List.of(project), true, Optional.empty(), Optional.empty(),
				managedDirectories, List.of(), Optional.of(NO_OPTIONS), Optional.empty(),
				Platform.current());
		}

		/**
		 * Returns a session whose project folder and command line are known, with managed settings folders, and that
		 * runs on a platform.
		 *
		 * @param managedDirectories the folders that may hold managed settings
		 * @param platform           the platform that Claude Code runs on
		 * @return the session
		 */
		private Session known(List<Path> managedDirectories, Platform platform)
		{
			return new Session(userHome, config, List.of(project), true, Optional.empty(), Optional.empty(),
				managedDirectories, List.of(), Optional.of(NO_OPTIONS), Optional.empty(), platform);
		}

		/**
		 * Returns a session whose project folder and command line are known and that runs on a platform.
		 *
		 * @param platform the platform that Claude Code runs on
		 * @return the session
		 */
		private Session known(Platform platform)
		{
			return session(List.of(project), true, Optional.of(NO_OPTIONS), platform);
		}

		/**
		 * Returns a session.
		 *
		 * @param projects     the project folders
		 * @param projectKnown whether the first of them is the session's project folder
		 * @param launch       the command line options
		 * @return the session
		 */
		private Session session(List<Path> projects, boolean projectKnown, Optional<Launch> launch)
		{
			return session(projects, projectKnown, launch, Platform.current());
		}

		/**
		 * Returns a session.
		 *
		 * @param projects     the project folders
		 * @param projectKnown whether the first of them is the session's project folder
		 * @param launch       the command line options
		 * @param platform     the platform that Claude Code runs on
		 * @return the session
		 */
		private Session session(List<Path> projects, boolean projectKnown, Optional<Launch> launch, Platform platform)
		{
			return new Session(userHome, config, projects, projectKnown, Optional.empty(), Optional.empty(),
				List.of(), List.of(), launch, Optional.empty(), platform);
		}

		/**
		 * Returns a session of one release of Claude Code, whose project folder and command line are known.
		 *
		 * @param release            the release of Claude Code
		 * @param managedDirectories the folders that may hold managed settings
		 * @param platform           the platform that Claude Code runs on
		 * @return the session
		 */
		private Session released(String release, List<Path> managedDirectories, Platform platform)
		{
			return new Session(userHome, config, List.of(project), true, Optional.empty(), Optional.empty(),
				managedDirectories, List.of(), Optional.of(NO_OPTIONS), Optional.of(HarnessRelease.of(release)),
				platform);
		}

		/**
		 * Returns a session of one release of Claude Code on this platform, without managed settings.
		 *
		 * @param release the release of Claude Code
		 * @return the session
		 */
		private Session released(String release)
		{
			return released(release, List.of(), Platform.current());
		}

		/**
		 * Returns a session of one release of Claude Code on this platform, whose project folder is known and that was
		 * started with options.
		 *
		 * @param release the release of Claude Code
		 * @param launch  the options
		 * @return the session
		 */
		private Session released(String release, Launch launch)
		{
			return new Session(userHome, config, List.of(project), true, Optional.empty(), Optional.empty(), List.of(),
				List.of(), Optional.of(launch), Optional.of(HarnessRelease.of(release)), Platform.current());
		}

		/**
		 * Returns the platform for a session of a release of Claude Code before 2.1.337, which runs no sandbox on native
		 * Windows.
		 *
		 * @return this platform, or {@link Platform#LINUX_X64} if this platform is Windows
		 */
		private static Platform platformForOldRelease()
		{
			Platform current = Platform.current();
			if (current.isWindows())
				return Platform.LINUX_X64;
			return current;
		}

		/**
		 * Gives settings that are not managed to a session.
		 *
		 * @param scope    where the settings are: one of {@link ClaudeWriteGrantsTest#settingsFiles()}
		 * @param settings the settings
		 * @return the options that give the session the settings, and the name of the settings
		 * @throws IOException if a file cannot be written
		 */
		private Written writeScope(String scope, String settings) throws IOException
		{
			return switch (scope)
			{
				case "user" -> new Written(NO_OPTIONS, write(config.resolve("settings.json"), settings).toString());
				case "project" -> new Written(NO_OPTIONS,
					write(project.resolve(".claude/settings.json"), settings).toString());
				case "local" -> new Written(NO_OPTIONS,
					write(project.resolve(".claude/settings.local.json"), settings).toString());
				case "file" ->
				{
					Path file = write(root.resolve("flags/flag.json"), settings);
					yield new Written(new Launch(List.of(), Optional.of(file.toString()), Optional.empty(), List.of(),
						false), file.toString());
				}
				case "json" -> new Written(new Launch(List.of(), Optional.of(settings), Optional.empty(), List.of(),
					false), "Claude Code's option --settings");
				default -> throw new AssertionError(scope);
			};
		}

		/**
		 * Returns the grants of a folder.
		 *
		 * @param writes the reading
		 * @param folder the folder
		 * @return the grants of the folder
		 */
		private List<WriteGrant> grants(SandboxWrites writes, Path folder)
		{
			return writes.grants().stream().filter(grant -> grant.path().equals(folder)).toList();
		}

		/**
		 * Returns the grant of a folder, which must be unique after the possible and certain grants of one setting are
		 * merged: a certain grant wins.
		 *
		 * @param writes the reading
		 * @param folder the folder
		 * @return the grant
		 */
		private WriteGrant grantAt(SandboxWrites writes, Path folder)
		{
			List<WriteGrant> grants = grants(writes, folder);
			requireThat(grants, "grants").withContext(folder, "folder").withContext(writes, "writes").isNotEmpty();
			for (WriteGrant grant : grants)
			{
				if (!grant.possible())
					return grant;
			}
			return grants.getFirst();
		}

		/**
		 * Returns the spelling that a permission rule uses for an absolute path: two slashes before the path on Linux and
		 * macOS, and two slashes, the drive's letter and the rest of the path on Windows.
		 *
		 * @param path the path
		 * @return the spelling, which holds no character that a JSON string must escape
		 */
		private static String ruleSpelling(Path path)
		{
			String spelled = path.toString();
			if (!path.getFileSystem().getSeparator().equals("\\"))
				return "/" + spelled;
			return "//" + Character.toLowerCase(spelled.charAt(0)) + spelled.substring(2).replace('\\', '/');
		}

		/**
		 * Returns a pattern in a folder as a JSON string. The pattern is not a valid path on every platform, so it is
		 * joined to the folder as text.
		 *
		 * @param folder  the folder
		 * @param pattern the pattern
		 * @return the JSON string, with its quotes
		 */
		private static String jsonPattern(Path folder, String pattern)
		{
			String separator = folder.getFileSystem().getSeparator();
			return "\"" + (folder + separator + pattern).replace("\\", "\\\\") + "\"";
		}

		/**
		 * Returns a path as a JSON string.
		 *
		 * @param path the path
		 * @return the JSON string, with its quotes
		 */
		private static String json(Path path)
		{
			return "\"" + path.toString().replace("\\", "\\\\") + "\"";
		}
	}
}
