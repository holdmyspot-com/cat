package com.holdmyspot.cat.claude.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeRequestServerCli;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.runner.SandboxProbes;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.launcher.ChildNeedsSource;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Verifies that the probe of the command that asks for a child decides whether a Claude Code parent's sandbox confines
 * it.
 */
public final class ClaudeCommandProbeTest
{
	private static final String SESSION_ID = "3f2a9c1e-7b4d-4e8a-a6c5-2d1e0f9b8a7c";
	private static final ChildNeedsSource NEEDS = (_, folder, deniedReads, _, _) -> new ChildNeeds(folder, List.of(),
		deniedReads, Set.of());

	/**
	 * Creates the test.
	 */
	public ClaudeCommandProbeTest()
	{
	}

	/**
	 * Verifies that a command whose probe file is absent runs in Claude Code's sandbox, so that its child gets that
	 * sandbox with the policy that the current settings give it, even though the settings turn the sandbox off, as a
	 * self-relaunch can hold it on. A request that carries no probe value counts as one whose file is absent.
	 *
	 * @throws IOException if the fixture cannot be created or its policy cannot be read
	 */
	@Test
	public void absentProbeGivesSandboxDespiteSettings() throws IOException
	{
		// Requirement: R-I114
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": false}}""");
			ChildBound bound = bound(fixture, Platform.LINUX_X64);
			Path session = Files.createDirectories(fixture.root.resolve("session"));

			ChildPolicy child = bound.bound("claude", session, List.of(), ExtraPermissions.NONE, Optional.empty(),
				Optional.of(new CommandProbe(probes(fixture), false)), NEEDS, _ ->
				{
				});
			requireThat(child.sandboxed(), "sandboxed").isTrue();
			requireThat(child.writeRoots(), "writeRoots").contains(session);
			requireThat(child.writeRoots(), "writeRoots").doesNotContain(fixture.home);

			CommandProbe missing = SandboxProbes.take(probes(fixture), "request", Optional.empty());
			requireThat(missing.written(), "missingWritten").isFalse();
			ParentPolicy withoutValue = bound.parentPolicy(Optional.empty(), Optional.of(missing));
			requireThat(withoutValue.sandboxed(), "withoutValueSandboxed").isTrue();
		}
	}

	/**
	 * Verifies that a command whose probe file holds the request's value runs without a sandbox, so that its child gets
	 * none even though the settings turn the sandbox on, and that a mismatched file, which the server counts as absent,
	 * gives a sandboxed child.
	 *
	 * @throws IOException if the fixture cannot be created or its policy cannot be read
	 */
	@Test
	public void writtenProbeGivesNoSandbox() throws IOException
	{
		// Requirement: R-I114
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true}}""");
			ChildBound bound = bound(fixture, Platform.LINUX_X64);

			ParentPolicy written = bound.parentPolicy(Optional.empty(),
				Optional.of(new CommandProbe(probes(fixture), true)));
			requireThat(written, "written").isEqualTo(ParentPolicy.UNSANDBOXED);

			ParentPolicy mismatched = bound.parentPolicy(Optional.empty(),
				Optional.of(new CommandProbe(probes(fixture), false)));
			requireThat(mismatched.sandboxed(), "mismatched").isTrue();
		}
	}

	/**
	 * Verifies that the probe proves nothing where the policy that would confine the parent's commands lets them write
	 * the probe's folder, so that the settings decide. Claude Code denies its configuration folder to every sandboxed
	 * command, so that policy lets them write it only where Claude Code runs no sandbox on the parent's platform, which
	 * a managed {@code sandbox.enabledPlatforms} that leaves the platform out decides: an absent file then gives a child
	 * without a sandbox, as the settings do, rather than a sandboxed one.
	 *
	 * @throws IOException if the fixture cannot be created or its policy cannot be read
	 */
	@Test
	public void probeFolderGrantLeavesSandboxToSettings() throws IOException
	{
		// Requirement: R-I115
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true}}""");
			ClaudeSessionFixture.write(fixture.managed.resolve("managed-settings.json"), """
				{"sandbox": {"enabledPlatforms": ["windows"]}}""");
			ChildBound bound = bound(fixture, Platform.LINUX_X64);
			Path session = Files.createDirectories(fixture.root.resolve("session"));

			ChildPolicy child = bound.bound("claude", session, List.of(), ExtraPermissions.NONE, Optional.empty(),
				Optional.of(new CommandProbe(probes(fixture), false)), NEEDS, _ ->
				{
				});
			requireThat(child.sandboxed(), "sandboxed").isFalse();
		}
	}

	/**
	 * Verifies that on native Windows a command whose probe file is absent is refused a child, because CAT cannot
	 * reproduce Claude Code's native Windows sandbox, whatever the settings say, and so is its prompt optimizer and a
	 * request that carries no probe value, while one whose file is present gets a child without a sandbox.
	 *
	 * @throws IOException if the fixture cannot be created or its policy cannot be read
	 */
	@Test
	public void nativeWindowsRefusesConfinedCommand() throws IOException
	{
		// Requirement: R-I114
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": false}}""");
			ChildBound bound = bound(fixture, Platform.WINDOWS_X64);
			Path session = Files.createDirectories(fixture.root.resolve("session"));
			Optional<CommandProbe> absent = Optional.of(new CommandProbe(probes(fixture), false));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> bound.bound("claude", session, List.of(), ExtraPermissions.NONE, Optional.empty(), absent, NEEDS,
					_ ->
					{
					}));
			requireThat(refusal.getMessage(), "message").contains("native Windows sandbox").contains("WSL2");

			SessionRefusedException optimizer = expectThrows(SessionRefusedException.class,
				() -> bound.sandboxRefusal(Optional.empty(), absent));
			requireThat(optimizer.getMessage(), "optimizer").contains("native Windows sandbox");

			Optional<CommandProbe> missing = Optional.of(SandboxProbes.take(probes(fixture), "request",
				Optional.empty()));
			SessionRefusedException withoutValue = expectThrows(SessionRefusedException.class,
				() -> bound.bound("claude", session, List.of(), ExtraPermissions.NONE, Optional.empty(), missing, NEEDS,
					_ ->
					{
					}));
			requireThat(withoutValue.getMessage(), "withoutValue").contains("native Windows sandbox");

			ChildPolicy child = bound.bound("claude", session, List.of(), ExtraPermissions.NONE, Optional.empty(),
				Optional.of(new CommandProbe(probes(fixture), true)), NEEDS, _ ->
				{
				});
			requireThat(child.sandboxed(), "sandboxed").isFalse();
		}
	}

	/**
	 * Returns the bound of the fixture's session, whose policy a reader on a platform reads.
	 *
	 * @param fixture  the session
	 * @param platform the platform that the session runs on
	 * @return the bound
	 */
	private static ChildBound bound(ClaudeSessionFixture fixture, Platform platform)
	{
		return new ChildBound(ClaudeRequestServerCli.policySource(fixture.reader(platform),
			fixture::session, fixture.root.resolve("transcript.jsonl"), Optional.empty()));
	}

	/**
	 * Returns the probe folder of the fixture's session.
	 *
	 * @param fixture the session
	 * @return the folder
	 */
	private static Path probes(ClaudeSessionFixture fixture)
	{
		return SessionDirectory.sandboxProbes(fixture.configuration, SESSION_ID);
	}
}
