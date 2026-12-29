package com.holdmyspot.cat.claude.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.RequesterProjectFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;

import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.write;

/**
 * Checks the project files of a requested session through {@link RequesterProjectFiles#requireIdentical} under the
 * policy that CAT reads for a sandboxed Claude Code session that requests it.
 */
public final class ClaudeRequesterPolicyTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeRequesterPolicyTest()
	{
	}

	/**
	 * Verifies that a session whose sandbox has only Claude Code's own write denials may not request a session with
	 * project files identical to its own: those denials leave its project folder writable, so its commands could move
	 * the {@code .claude} folder and put other files in its place.
	 *
	 * @throws IOException   if a fixture cannot be created
	 * @throws PolicyRefusal if the policy cannot be read
	 */
	@Test
	public void refusesClaudeRequesterWithFiles() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.version = HarnessRelease.of("2.1.358");
			fixture.userSettings("""
				{"sandbox": {"enabled": true}}""");
			// The requester's own repository, so that no repository around the fixture is found for it
			Files.createDirectories(fixture.project.resolve(".git"));
			Path child = Files.createDirectories(fixture.root.resolve("slot/project"));
			Files.createDirectories(child.resolve(".git"));
			for (Path project : List.of(fixture.project, child))
			{
				write(project.resolve(".claude/settings.json"), "{}");
				write(project.resolve(".claude/settings.local.json"), "{}");
				write(project.resolve(".mcp.json"), "{}");
				write(project.resolve(".claude/skills/review/SKILL.md"), "review");
				write(project.resolve(".claude/agents/reviewer.md"), "reviewer");
				write(project.resolve(".claude/commands/deploy.md"), "deploy");
				write(project.resolve(".claude/hooks/check.sh"), "check");
			}
			ParentPolicy childWrites = new ParentPolicy(true, List.of(child.getParent()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			try
			{
				new RequesterProjectFiles(fixture.project, Files.getOwner(fixture.root), fixture.home, Platform.LINUX_X64).
					requireIdentical(child, List.of(), List.of(fixture.policy()), List.of(childWrites));
				throw new AssertionError("The session was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").
					contains("lets its commands write " + fixture.project.toRealPath() + ",");
			}
		}
	}
}
