package com.holdmyspot.cat.claude.installer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Launch;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Session;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WriteGrant;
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
				Optional.empty(), List.of(managed), List.of(), Optional.empty(), Platform.current());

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
	 * A grant whose value is a single string instead of a list is still a possible grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsSingleStringAsPossibleGrant() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = fixture.root.resolve("tools");
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":" + Fixture.json(tools) + "}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			requireThat(fixture.grantAt(writes, tools).possible(), "possible").isTrue();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A setting that grants folders and holds a value of the wrong type, or a list with an element of the wrong type, may
	 * grant any folder: every folder is a possible grant that names the setting and the file, and the setting is not
	 * listed as something that CAT could not read.
	 *
	 * @param settings the content of the settings file
	 * @param setting  the setting that holds the value of the wrong type
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "grantsOfTheWrongType")
	public void reportsGrantOfTheWrongTypeAsPossible(String settings, String setting) throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path file = fixture.config.resolve("settings.json");
			fixture.write(file, settings);

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.known());

			WriteGrant grant = fixture.grantAt(writes, fixture.root.getRoot());
			requireThat(grant.possible(), "possible").withContext(settings, "settings").isTrue();
			requireThat(grant.setting(), "setting").withContext(settings, "settings").contains(setting).
				contains(file.toString());
			requireThat(String.join("\n", writes.problems()), "problems").withContext(settings, "settings").
				doesNotContain(setting);
		}
	}

	/**
	 * Returns the settings that give a grant a value of the wrong type.
	 *
	 * @return each content of a settings file, and the setting that holds the value
	 */
	@DataProvider
	public static Object[][] grantsOfTheWrongType()
	{
		String enabled = "\"sandbox\":{\"enabled\":true";
		return new Object[][]
			{
				{"{" + enabled + ",\"filesystem\":{\"allowWrite\":5}}}", "sandbox.filesystem.allowWrite"},
				{"{" + enabled + ",\"filesystem\":{\"allowWrite\":[\"/a\",{\"b\":1}]}}}",
					"sandbox.filesystem.allowWrite"},
				{"{" + enabled + ",\"filesystem\":\"all\"}}", "sandbox.filesystem.allowWrite"},
				{"{" + enabled + "},\"permissions\":{\"additionalDirectories\":{\"a\":1}}}",
					"permissions.additionalDirectories"},
				{"{" + enabled + "},\"permissions\":{\"allow\":true}}", "permissions.allow"},
				{"{" + enabled + ",\"filesystem\":{\"disabled\":\"yes\"}}}", "sandbox.filesystem.disabled"}
			};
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
				Optional.empty(), List.of(), List.of(unreadable), Optional.of(Fixture.NO_OPTIONS),
				Platform.current());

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
			return new Session(userHome, config, List.of(project), true, Optional.empty(), managedDirectories,
				List.of(), Optional.of(NO_OPTIONS), Platform.current());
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
			return new Session(userHome, config, projects, projectKnown, Optional.empty(), List.of(), List.of(),
				launch, platform);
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
