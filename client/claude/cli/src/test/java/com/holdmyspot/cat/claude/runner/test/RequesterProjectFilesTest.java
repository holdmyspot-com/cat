package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.RequesterProjectFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Compares, through {@link RequesterProjectFiles#requireIdentical}, the files of a requested session's project that can
 * make Claude Code run programs with those of the project of the sandboxed session that requested it.
 */
public final class RequesterProjectFilesTest
{
	/**
	 * One file of each place that Claude Code reads in a project and that can make it run programs.
	 */
	private static final List<String> COMPARED_FILES = List.of(".claude/settings.json", ".claude/settings.local.json",
		".mcp.json", ".claude/skills/review/SKILL.md", ".claude/agents/reviewer.md", ".claude/commands/deploy.md",
		".claude/hooks/check.sh");
	/**
	 * The {@code .mcp.json} without servers that the runner writes above a sandboxed session's project.
	 */
	private static final String NO_SERVERS = """
		{
			"mcpServers":
			{
			}
		}
		""";

	/**
	 * Creates the test.
	 */
	public RequesterProjectFilesTest()
	{
	}

	/**
	 * The ways in which one side's copy of a compared file can differ from the other's.
	 */
	private enum Difference
	{
		CHANGED,
		ADDED,
		REMOVED
	}

	/**
	 * Returns every compared file with every way in which it can differ.
	 *
	 * @return the file's path relative to a project, and the difference
	 */
	@DataProvider
	public Object[][] differences()
	{
		List<Object[]> cases = new ArrayList<>();
		for (String file : COMPARED_FILES)
		{
			for (Difference difference : Difference.values())
				cases.add(new Object[]{file, difference});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a project whose compared files are identical to the requester's is accepted.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsIdenticalFiles() throws IOException
	{
		try (Projects projects = new Projects())
		{
			for (String file : COMPARED_FILES)
				projects.writeBoth(file, "content of " + file);

			projects.compare();
		}
	}

	/**
	 * Verifies that a changed, an added and a removed file of each compared place is refused, with a message that names
	 * the file, the requester's project and what to do.
	 *
	 * @param file       the file's path relative to a project
	 * @param difference how the requested session's copy differs
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "differences")
	public void refusesDifference(String file, Difference difference) throws IOException
	{
		try (Projects projects = new Projects())
		{
			for (String compared : COMPARED_FILES)
				projects.writeBoth(compared, "content of " + compared);
			switch (difference)
			{
				case CHANGED -> Files.writeString(projects.child.resolve(file), "changed");
				case ADDED -> Files.delete(projects.requester.resolve(file));
				case REMOVED -> Files.delete(projects.child.resolve(file));
			}

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(file).toString()).contains(projects.requester.toString()).
				contains("not sandboxed");
		}
	}

	/**
	 * Verifies that differences in files that cannot make Claude Code run programs are accepted.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsOtherDifferences() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.requester, "README.md", "requester");
			Projects.write(projects.child, "README.md", "child");
			Projects.write(projects.child, "CLAUDE.md", "child");
			Projects.write(projects.child, ".claude/launch.json", "child");

			projects.compare();
		}
	}

	/**
	 * Verifies that a compared folder that holds no file counts as an absent one.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsEmptyFolder() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Files.createDirectories(projects.child.resolve(".claude/skills/review"));
			Files.createDirectories(projects.requester.resolve(".claude/hooks"));

			projects.compare();
		}
	}

	/**
	 * Verifies that a link of the requested session's project that leads outside that project is refused when the
	 * requester's entry does not lead to the same file, although both hold the same content.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkLeadingOutside() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path outside = Projects.write(projects.root, "outside/reviewer.md", "review");
			Projects.write(projects.requester, ".claude/agents/reviewer.md", "review");
			Files.createDirectories(projects.child.resolve(".claude/agents"));
			Files.createSymbolicLink(projects.child.resolve(".claude/agents/reviewer.md"), outside);

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/agents/reviewer.md").toString()).contains("outside");
		}
	}

	/**
	 * Verifies that links of both projects to the same file outside them are accepted.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsSameOutsideTarget() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path outside = Projects.write(projects.root, "outside/skills/review/SKILL.md", "review").getParent().
				getParent();
			Files.createDirectories(projects.requester.resolve(".claude"));
			Files.createDirectories(projects.child.resolve(".claude"));
			Files.createSymbolicLink(projects.requester.resolve(".claude/skills"), outside);
			Files.createSymbolicLink(projects.child.resolve(".claude/skills"), outside);

			projects.compare();
		}
	}

	/**
	 * Verifies that the content that a link inside a project leads to is compared.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkedContentThatDiffers() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.requester, "docs/review/SKILL.md", "review");
			Projects.write(projects.child, "docs/review/SKILL.md", "changed");
			Projects.linkSkills(projects.requester);
			Projects.linkSkills(projects.child);

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/skills/review/SKILL.md").toString());
		}
	}

	/**
	 * Verifies that a link inside a project counts as the content that it leads to.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsIdenticalLinkedContent() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.requester, ".claude/skills/review/SKILL.md", "review");
			Projects.write(projects.child, "docs/review/SKILL.md", "review");
			Projects.linkSkills(projects.child);

			projects.compare();
		}
	}

	/**
	 * Verifies that the comparison ends for projects whose links form a cycle.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsLinkCycle() throws IOException
	{
		try (Projects projects = new Projects())
		{
			for (Path project : List.of(projects.requester, projects.child))
			{
				Projects.write(project, ".claude/skills/review/SKILL.md", "review");
				Files.createSymbolicLink(project.resolve(".claude/skills/review/again"), Path.of(".."));
			}

			projects.compare();
		}
	}

	/**
	 * Verifies that a link of the requested session's project that leads nowhere is refused when the requester has no
	 * such link, because a later write would give it a target.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesDanglingLink() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Files.createDirectories(projects.child.resolve(".claude"));
			Files.createSymbolicLink(projects.child.resolve(".claude/settings.local.json"), Path.of("later.json"));

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/settings.local.json").toString());
		}
	}

	/**
	 * Verifies that both projects' links to the same missing file, named by its absolute path, are accepted.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsSameDanglingLink() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path missing = projects.root.resolve("later.json");
			for (Path project : List.of(projects.requester, projects.child))
			{
				Files.createDirectories(project.resolve(".claude"));
				Files.createSymbolicLink(project.resolve(".claude/settings.local.json"), missing);
			}

			projects.compare();
		}
	}

	/**
	 * Verifies that links with the same relative destination and no file there are refused, because each leads to a
	 * place of its own, where a different file can appear.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesRelativeDanglingLinks() throws IOException
	{
		try (Projects projects = new Projects())
		{
			for (Path project : List.of(projects.requester, projects.child))
			{
				Files.createDirectories(project.resolve(".claude"));
				Files.createSymbolicLink(project.resolve(".claude/settings.local.json"), Path.of("../../later.json"));
			}

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/settings.local.json").toString());
		}
	}

	/**
	 * Verifies that an {@code .mcp.json} in a folder above the requested session's project, which is not above the
	 * requester's, is refused when it differs from the requester's, because Claude Code reads it too.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesConfigurationAboveProject() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path above = Files.writeString(projects.child.getParent().resolve(".mcp.json"), """
				{"mcpServers": {"tool": {"command": "tool"}}}
				""");

			String message = projects.refusal();

			requireThat(message, "message").contains(above.toString());
		}
	}

	/**
	 * Verifies that the {@code .mcp.json} without servers that the runner writes above a sandboxed session's project is
	 * accepted.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsNoServersAboveProject() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Files.writeString(projects.child.getParent().resolve(".mcp.json"), NO_SERVERS);

			projects.compare();
		}
	}

	/**
	 * Verifies that an {@code .mcp.json} above the requested session's project that is a link is refused, although it
	 * leads to a file without servers, because the file that it leads to can change.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkedConfigurationAbove() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path target = Projects.write(projects.root, "outside/servers.json", NO_SERVERS);
			Path above = projects.child.getParent().resolve(".mcp.json");
			Files.createSymbolicLink(above, target);

			String message = projects.refusal();

			requireThat(message, "message").contains(above.toString());
		}
	}

	/**
	 * Verifies that an {@code .mcp.json} in a folder above both projects is not compared, because Claude Code reads it
	 * for the requester too.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsSharedConfigurationAbove() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.root, ".mcp.json", """
				{"mcpServers": {"tool": {"command": "tool"}}}
				""");

			projects.compare();
		}
	}

	/**
	 * Verifies that a skill of a folder that the session adds is refused when the requester's project does not hold the
	 * same file at the same path, because Claude Code loads it from such a folder.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesAddedFolderSkill() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path added = Files.createDirectories(projects.root.resolve("added"));
			Projects.write(added, ".claude/skills/review/SKILL.md", "review");

			String message = projects.refusal(added);

			requireThat(message, "message").contains(added.resolve(".claude/skills/review/SKILL.md").toString());
		}
	}

	/**
	 * Verifies that an added folder is accepted when the files that Claude Code loads from it are the requester's, and
	 * that the files that it does not load from an added folder are not compared.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsRequestersAddedFiles() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.writeBoth(".claude/skills/review/SKILL.md", "review");
			projects.writeBoth(".claude/agents/reviewer.md", "reviewer");
			Path added = Files.createDirectories(projects.root.resolve("added"));
			Projects.write(added, ".claude/skills/review/SKILL.md", "review");
			Projects.write(added, ".mcp.json", "added");
			Projects.write(added, ".claude/hooks/check.sh", "added");

			projects.compare(added);
		}
	}

	/**
	 * Verifies that a requested session's project whose {@code .git} entry is a file is refused, because that file
	 * makes Claude Code read the local settings of another repository.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesGitFile() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Files.delete(projects.child.resolve(".git"));
			Files.writeString(projects.child.resolve(".git"), "gitdir: " + projects.requester + "\n");

			String message = projects.refusal();

			requireThat(message, "message").contains(".git");
		}
	}

	/**
	 * Verifies that a requested session's project whose Git directory names a common directory is refused, because
	 * Claude Code then reads the local settings of that other repository.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesSharedGitDirectory() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Files.writeString(projects.child.resolve(".git/commondir"), projects.requester + "\n");

			String message = projects.refusal();

			requireThat(message, "message").contains(".git");
		}
	}

	/**
	 * Verifies that an empty read-only file that Git does not track, which a sandbox puts at a protected name of the
	 * requester's project that is missing, counts as an absent file.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsSandboxPlaceholder() throws IOException
	{
		if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
			throw new SkipException("A sandbox's placeholder files have POSIX permissions");
		try (Projects projects = new Projects())
		{
			Path placeholder = Projects.write(projects.requester, ".claude/settings.local.json", "");
			Files.setPosixFilePermissions(placeholder, PosixFilePermissions.fromString("r--r--r--"));

			projects.compare();
		}
	}

	/**
	 * The requester's project and the requested session's copy of a project, side by side in a folder of their own.
	 */
	private static final class Projects implements AutoCloseable
	{
		private final TestJvmScope jvm = new TestJvmScope();
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final Path root;
		private final Path requester;
		private final Path child;

		/**
		 * Creates the two projects. The requested session's project is a Git repository, as the runner's copy is.
		 *
		 * @throws IOException if a folder cannot be created
		 */
		Projects() throws IOException
		{
			root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-requester-files-")).
				toRealPath();
			requester = Files.createDirectories(root.resolve("requester"));
			child = Files.createDirectories(root.resolve("slot/project"));
			Files.createDirectories(child.resolve(".git"));
		}

		/**
		 * Writes a file of a folder.
		 *
		 * @param folder   the folder
		 * @param relative the file's path relative to the folder
		 * @param content  the file's content
		 * @return the file
		 * @throws IOException if the file cannot be written
		 */
		static Path write(Path folder, String relative, String content) throws IOException
		{
			Path file = folder.resolve(relative);
			Files.createDirectories(file.getParent());
			return Files.writeString(file, content);
		}

		/**
		 * Makes a project's {@code .claude/skills} a link to its {@code docs} folder.
		 *
		 * @param project the project
		 * @throws IOException if the link cannot be created
		 */
		static void linkSkills(Path project) throws IOException
		{
			Files.createDirectories(project.resolve(".claude"));
			Files.createSymbolicLink(project.resolve(".claude/skills"), Path.of("../docs"));
		}

		/**
		 * Writes the same file in both projects.
		 *
		 * @param relative the file's path relative to a project
		 * @param content  the file's content
		 * @throws IOException if a file cannot be written
		 */
		void writeBoth(String relative, String content) throws IOException
		{
			write(requester, relative, content);
			write(child, relative, content);
		}

		/**
		 * Compares the projects.
		 *
		 * @param added the folders that the requested session adds
		 * @throws IOException if the requested session is refused or a file cannot be read
		 */
		void compare(Path... added) throws IOException
		{
			new RequesterProjectFiles(requester).requireIdentical(child, List.of(added));
		}

		/**
		 * Compares the projects and returns the message of the refusal that must follow.
		 *
		 * @param added the folders that the requested session adds
		 * @return the refusal's message
		 * @throws IOException if a file cannot be read
		 */
		String refusal(Path... added) throws IOException
		{
			try
			{
				compare(added);
			}
			catch (SessionRefusedException e)
			{
				return e.getMessage();
			}
			throw new AssertionError("The session was not refused");
		}

		@Override
		public void close() throws IOException
		{
			cleanup.close();
			jvm.close();
		}
	}
}
