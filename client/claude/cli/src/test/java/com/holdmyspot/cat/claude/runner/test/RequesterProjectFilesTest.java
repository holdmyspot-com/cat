package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.RequesterProjectFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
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
	 * A link of a folder of a requested session, its project or a folder that it adds, that leads outside that folder,
	 * where the requester's commands can change what the requested session finds through the link.
	 */
	private enum ChangeableLink
	{
		TO_WRITABLE_FOLDER,
		FROM_SUBFOLDER_TO_WRITABLE_FOLDER,
		TO_NO_FILE_IN_WRITABLE_FOLDER,
		TO_PARENT_OF_WRITABLE_FOLDER,
		TO_FOLDER_WITH_LINK_TO_WRITABLE_FOLDER,
		THROUGH_WRITABLE_FOLDER,
		TO_FILE_IN_WRITABLE_FOLDER,
		TO_WRITABLE_FILE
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
			Projects.linkSkills(projects.requester, outside);
			Projects.linkSkills(projects.child, outside);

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
			Path outside = Projects.write(projects.root, "outside/skills/review/SKILL.md", "review").getParent().
				getParent();
			Projects.linkSkills(projects.requester, outside);
			Projects.write(projects.child, ".claude/skills/review/SKILL.md", "changed");

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/skills/review/SKILL.md").toString());
		}
	}

	/**
	 * Verifies that a link to a place that neither session's commands can write counts as the content that it leads to.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsIdenticalLinkedContent() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path outside = Projects.write(projects.root, "outside/skills/review/SKILL.md", "review").getParent().
				getParent();
			Projects.linkSkills(projects.requester, outside);
			Projects.write(projects.child, ".claude/skills/review/SKILL.md", "review");

			projects.compare();
		}
	}

	/**
	 * Returns each of the two projects, as the one that holds a link.
	 *
	 * @return {@code true} for the requested session's project, {@code false} for the requester's
	 */
	@DataProvider
	public Object[][] linkingProjects()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a link of either project that leads into a folder that its session's commands write is refused,
	 * although the contents match.
	 *
	 * @param childLinks {@code true} if the requested session's project holds the link
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "linkingProjects")
	public void refusesLinkIntoWritableFolder(boolean childLinks) throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path linking = projects.requester;
			Path other = projects.child;
			if (childLinks)
			{
				linking = projects.child;
				other = projects.requester;
			}
			else
				projects.requesterWritable.add(projects.requester);
			Projects.write(linking, "docs/review/SKILL.md", "review");
			Projects.linkSkills(linking, Path.of("../docs"));
			Projects.write(other, ".claude/skills/review/SKILL.md", "review");

			String message = projects.refusal();

			requireThat(message, "message").contains(linking.resolve(".claude/skills").toString()).
				contains(linking.resolve("docs").toString()).contains("even if the contents match");
		}
	}

	/**
	 * Verifies that links of both projects to the same folder that the requester's commands write are refused.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesSharedLinkIntoWritableFolder() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester);
			Path shared = Projects.write(projects.requester, "shared/review/SKILL.md", "review").getParent().getParent();
			Projects.linkSkills(projects.requester, shared);
			Projects.linkSkills(projects.child, shared);

			String message = projects.refusal();

			requireThat(message, "message").contains(shared.toString()).contains("even if the contents match");
		}
	}

	/**
	 * Verifies that a link inside a folder that both projects link to, and that no session writes, is refused when it
	 * leads into a folder that the requester's commands write.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesWritableLinkInSharedFolder() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path writable = Projects.write(projects.requester, "review/SKILL.md", "review").getParent();
			// Only the folder that the inner link reaches is writable, so that no link above it is refused first
			projects.requesterWritable.add(writable);
			Path outside = Files.createDirectories(projects.root.resolve("outside/skills"));
			Files.createSymbolicLink(outside.resolve("review"), writable);
			Projects.linkSkills(projects.requester, outside);
			Projects.linkSkills(projects.child, outside);

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/skills/review").toString()).
				contains(writable.toString()).contains("even if the contents match");
		}
	}

	/**
	 * Verifies that a link to a file that no session writes is refused when a link on the way there lies in a folder
	 * that the requester's commands write, because they can point it elsewhere.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkThroughWritableFolder() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester);
			Path outside = Projects.write(projects.root, "outside/settings.json", "settings").getParent();
			Path alias = Files.createSymbolicLink(projects.requester.resolve("alias"), outside);
			for (Path project : List.of(projects.requester, projects.child))
			{
				Files.createDirectories(project.resolve(".claude"));
				Files.createSymbolicLink(project.resolve(".claude/settings.json"), alias.resolve("settings.json"));
			}

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/settings.json").toString()).
				contains(projects.requester.toString()).contains("even if the contents match");
		}
	}

	/**
	 * Verifies that a {@code .claude} folder that is a link into a folder that the requested session's commands write is
	 * refused, although the contents match.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkedConfigurationFolder() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.requester, ".claude/settings.json", "settings");
			Path config = Projects.write(projects.child, "config/settings.json", "settings").getParent();
			Files.createSymbolicLink(projects.child.resolve(".claude"), Path.of("config"));

			String message = projects.refusal();

			requireThat(message, "message").contains(projects.child.resolve(".claude").toString()).
				contains(config.toString()).contains("even if the contents match");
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
				Files.createSymbolicLink(project.resolve(".claude/settings.local.json"), Path.of("../../../later.json"));
			}

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of(".claude/settings.local.json").toString()).
				contains("to no file");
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
	 * Verifies that an added folder is accepted when the files that Claude Code loads from it are the requester's,
	 * although the requester's commands can write the added folder, and that the files that Claude Code does not load
	 * from an added folder are not compared.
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
			// The requester's commands write the added folder's files, but not the requester's own copies
			projects.requesterWritable.add(added);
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
	 * Verifies that a requester in a linked work tree is compared by the local settings of the main checkout, which
	 * Claude Code reads for it.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsMainCheckoutSettings() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path main = projects.root.resolve("main");
			projects.linkWorkTree(main);
			Projects.write(main, ".claude/settings.local.json", "settings");
			Projects.write(projects.child, ".claude/settings.local.json", "settings");

			projects.compare();
		}
	}

	/**
	 * Returns the content of the local settings that a linked work tree holds itself, which the requested session copies,
	 * while the main checkout holds other settings.
	 *
	 * @return the content, or {@code null} if neither holds the file
	 */
	@DataProvider
	public Object[][] workTreeSettings()
	{
		return new Object[][]{{null}, {"replaced"}};
	}

	/**
	 * Verifies that a requested session whose local settings are not those of the main checkout is refused, when it has
	 * none and when it has those that the requester's linked work tree holds itself.
	 *
	 * @param content the content of the work tree's own file and of the requested session's, or {@code null} for none
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "workTreeSettings")
	public void refusesOtherThanMainCheckoutSettings(String content) throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path main = projects.root.resolve("main");
			projects.linkWorkTree(main);
			Path settings = Projects.write(main, ".claude/settings.local.json", "settings");
			if (content != null)
				projects.writeBoth(".claude/settings.local.json", content);

			String message = projects.refusal();

			requireThat(message, "message").contains(settings.toString()).contains("not sandboxed");
		}
	}

	/**
	 * Verifies that a requester in a folder of a repository is compared by the local settings at the repository's root.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesMissingRepositoryRootSettings() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path settings = Projects.write(projects.root, ".claude/settings.local.json", "settings");

			String message = projects.refusal();

			requireThat(message, "message").contains(settings.toString()).contains("not sandboxed");
		}
	}

	/**
	 * Verifies that a repository whose root is the home folder does not replace the requester's own local settings.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void ignoresSettingsOfHomeRepository() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.root, ".claude/settings.local.json", "settings");
			projects.userHome = projects.root;

			projects.compare();
		}
	}

	/**
	 * Verifies that on Windows, where Claude Code keeps the local settings in the project, a file at the repository's
	 * root does not replace the requester's own local settings.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void ignoresRepositorySettingsOnWindows() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.root, ".claude/settings.local.json", "settings");
			projects.platform = Platform.WINDOWS_X64;

			projects.compare();
		}
	}

	/**
	 * Verifies that a repository that another user owns does not replace the requester's own local settings.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void ignoresSettingsOfForeignRepository() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.root, ".claude/settings.local.json", "settings");
			projects.user = () -> "another user";

			projects.compare();
		}
	}

	/**
	 * Verifies that the local settings of a main checkout that the requester's commands can write are refused, although
	 * the requested session's are identical, because a linked work tree could be made to name such a folder.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesWritableMainCheckoutSettings() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester);
			Path main = projects.requester.resolve("main");
			projects.linkWorkTree(main);
			Path settings = Projects.write(main, ".claude/settings.local.json", "settings");
			Projects.write(projects.child, ".claude/settings.local.json", "settings");

			String message = projects.refusal();

			requireThat(message, "message").contains(settings.toString()).contains("commands can change");
		}
	}

	/**
	 * Returns one file of each compared place.
	 *
	 * @return the file's path relative to a project
	 */
	@DataProvider
	public Object[][] comparedFiles()
	{
		return COMPARED_FILES.stream().map(file -> new Object[]{file}).toArray(Object[][]::new);
	}

	/**
	 * Verifies that a compared file that the requester's commands can write is refused, with a message that names the
	 * file and what to do, although the requested session's is identical, because those commands could have written it.
	 *
	 * @param file the file's path relative to a project
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "comparedFiles")
	public void refusesWritableIdenticalFile(String file) throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester);
			projects.writeBoth(file, "content of " + file);

			String message = projects.refusal();

			requireThat(message, "message").contains("can change or replace " + projects.requester.resolve(file) + ":").
				contains("not sandboxed");
		}
	}

	/**
	 * Verifies that a compared file that is a link to another compared file is refused when the requester's commands can
	 * write the folder of the file that it leads to, although they cannot write the folder that holds the link.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkToWritableComparedFile() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester.resolve(".claude/agents"));
			projects.writeBoth(".claude/agents/reviewer.md", "reviewer");
			for (Path project : List.of(projects.requester, projects.child))
			{
				Files.createDirectories(project.resolve(".claude/skills"));
				Files.createSymbolicLink(project.resolve(".claude/skills/reviewer.md"), Path.of("../agents/reviewer.md"));
			}

			String message = projects.refusal();

			requireThat(message, "message").
				contains("can change or replace " + projects.requester.resolve(".claude/skills/reviewer.md") + ":");
		}
	}

	/**
	 * Verifies that a compared file of the requester's project that is a link to a share is refused when the requester's
	 * commands are sandboxed, because CAT takes them to be able to change what is on a share.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesLinkToShare() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path share = WindowsShares.pathOnShare(Files.createDirectory(projects.root.resolve("share")));
			Projects.write(projects.child, ".claude/settings.json", "{}");
			Files.createDirectories(projects.requester.resolve(".claude"));
			Path link = Files.createSymbolicLink(projects.requester.resolve(".claude/settings.json"),
				share.resolve("settings.json"));

			String message = projects.refusal();

			requireThat(message, "message").contains(link + " leads through a symbolic link to ").
				contains("the requesting session's commands can change").contains("starts with two separators");
		}
	}

	/**
	 * Verifies that an identical skill of a folder below the two projects is refused when the requester's commands can
	 * write the requester's file.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesWritableNestedFile() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester.resolve("sub"));
			projects.writeBoth("sub/.claude/skills/review/SKILL.md", "review");

			String message = projects.refusal();

			requireThat(message, "message").contains(
				"can change or replace " + projects.requester.resolve("sub/.claude/skills/review/SKILL.md") + ":");
		}
	}

	/**
	 * Returns the write denials of a sandbox that writes its project and protects a settings file of it: the file or
	 * its folder, and the folder above the file that the commands can still write, relative to the project.
	 *
	 * @return the denied path and the writable folder
	 */
	@DataProvider
	public Object[][] protectedSettings()
	{
		return new Object[][]{{".claude/settings.json", ".claude"}, {".claude", ""}};
	}

	/**
	 * Verifies that an identical file that the requester's commands cannot write is refused when they can write a folder
	 * above it, because they could move the folder below that one and put other files in its place.
	 *
	 * @param denied   the path that the sandbox keeps the commands from writing
	 * @param writable the folder above the file that they can write
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "protectedSettings")
	public void refusesFileBelowWritableFolder(String denied, String writable) throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.requester);
			projects.requesterDenied.add(projects.requester.resolve(denied));
			projects.writeBoth(".claude/settings.json", "settings");

			String message = projects.refusal();

			requireThat(message, "message").
				contains("can change or replace " + projects.requester.resolve(".claude/settings.json") + ":").
				contains("lets its commands write " + projects.requester.resolve(writable) + ",").
				contains("every folder above it").contains("not sandboxed");
		}
	}

	/**
	 * Verifies that identical files are accepted when the requester's commands write only folders that are not on the
	 * path of a compared file.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsWritesBesideComparedFiles() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterWritable.add(projects.root.resolve("work"));
			projects.requesterWritable.add(projects.requester.resolve("target"));
			for (String file : COMPARED_FILES)
				projects.writeBoth(file, "content of " + file);

			projects.compare();
		}
	}

	/**
	 * Verifies that a requester whose commands are not sandboxed is accepted with identical files.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsUnsandboxedRequester() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.requesterPolicy = ParentPolicy.UNSANDBOXED;
			for (String file : COMPARED_FILES)
				projects.writeBoth(file, "content of " + file);

			projects.compare();
		}
	}

	/**
	 * Verifies that when CAT cannot tell all that the requester's commands may write, a file that the harness protects is
	 * refused too, because they may write a folder above it, and that the refusal offers other sandbox settings rather
	 * than protecting the file.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesProtectedFileUnderUnreadWrites() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path settings = projects.requester.resolve(".claude/settings.json");
			projects.writeUnknownFolders(settings);
			projects.writeBoth(".claude/settings.json", "settings");

			String message = projects.refusal();

			requireThat(message, "message").contains("can change or replace " + settings + ":").
				contains("CAT cannot read all").
				contains("with sandbox settings and options that CAT knows, remove the file from both sessions' files").
				doesNotContain("from writing the file");
		}
	}

	/**
	 * Returns a link among the compared files, and one elsewhere in a project.
	 *
	 * @return each link's path relative to a project
	 */
	@DataProvider
	public Object[][] linkPlaces()
	{
		return new Object[][]{{".claude/skills"}, {"tools"}};
	}

	/**
	 * Verifies that when CAT cannot tell all that the requester's commands may write, the refusal of a link offers other
	 * sandbox settings or removing the link, not a different target, which those commands may write too.
	 *
	 * @param relative the link's path relative to the requested session's project
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "linkPlaces")
	public void refusesLinkUnderUnreadWrites(String relative) throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.writeUnknownFolders();
			Path link = projects.child.resolve(relative);
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, Files.createDirectories(projects.root.resolve("outside")));

			String message = projects.refusal();

			requireThat(message, "message").contains(link.toString()).contains("CAT cannot read all").
				contains("with sandbox settings and options that CAT knows, remove the link").
				doesNotContain("make it lead");
		}
	}

	/**
	 * Verifies that a link to a compared folder is refused when the requester's commands can write the folder that holds
	 * the link, although they cannot write what it leads to, whose files are compared under their own path.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesWritableLinkToComparedFolder() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path commands = projects.requester.resolve(".claude/commands");
			projects.requesterWritable.add(commands);
			projects.writeBoth(".claude/skills/review/SKILL.md", "review");
			for (Path project : List.of(projects.requester, projects.child))
			{
				Files.createDirectories(project.resolve(".claude/commands"));
				Files.createSymbolicLink(project.resolve(".claude/commands/review"), Path.of("../skills/review"));
			}

			String message = projects.refusal();

			requireThat(message, "message").contains("can change or replace " + commands.resolve("review") + ":").
				contains("lets its commands write " + commands + ",");
		}
	}

	/**
	 * Verifies that a requester whose project is named through a link is refused when its commands can write the folder
	 * that holds the link.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesWritableLinkToRequesterProject() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path links = Files.createDirectories(projects.root.resolve("links"));
			projects.namedRequester = Files.createSymbolicLink(links.resolve("requester"), projects.requester);
			projects.requesterWritable.add(links);
			projects.writeBoth(".claude/settings.json", "settings");

			String message = projects.refusal();

			requireThat(message, "message").contains("lets its commands write " + links + ",");
		}
	}

	/**
	 * Returns an {@code .mcp.json} above both projects that is a file, and one that is a link.
	 *
	 * @return {@code true} for the link
	 */
	@DataProvider
	public Object[][] sharedConfigurations()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that an {@code .mcp.json} in a folder above both projects is refused when the requester's commands can
	 * change it, by writing a folder above the file or above what its link leads to, because Claude Code reads it for
	 * the requested session.
	 *
	 * @param linked {@code true} if the file is a link
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "sharedConfigurations")
	public void refusesWritableSharedConfiguration(boolean linked) throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path shared = projects.root.resolve(".mcp.json");
			Path writable = projects.root;
			if (linked)
			{
				writable = Files.createDirectories(projects.root.resolve("outside"));
				Files.createSymbolicLink(shared, Files.writeString(writable.resolve("servers.json"), NO_SERVERS));
			}
			else
			{
				Files.writeString(shared, NO_SERVERS);
				projects.requesterDenied.add(shared);
			}
			projects.requesterWritable.add(writable);

			String message = projects.refusal();

			requireThat(message, "message").contains("can change or replace " + shared + ",").
				contains("lets its commands write " + writable + ",");
		}
	}

	/**
	 * Returns a skill and a command of a folder below a project, each added and changed by the requested session.
	 *
	 * @return the file's path relative to a project, and whether the requester's project holds it with other content
	 */
	@DataProvider
	public Object[][] nestedDifferences()
	{
		return new Object[][]{
			{"sub/.claude/skills/review/SKILL.md", false},
			{"sub/.claude/skills/review/SKILL.md", true},
			{"sub/deeper/.claude/commands/deploy.md", false},
			{"sub/deeper/.claude/commands/deploy.md", true}};
	}

	/**
	 * Verifies that a skill or command in a folder below the requested session's project is refused unless the
	 * requester's project holds the same file at the same path, because Claude Code loads it when the session works in
	 * that folder.
	 *
	 * @param file             the file's path relative to a project
	 * @param requesterHoldsIt {@code true} if the requester's project holds the file with other content
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "nestedDifferences")
	public void refusesNestedDifference(String file, boolean requesterHoldsIt) throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.child, file, "content");
			if (requesterHoldsIt)
				Projects.write(projects.requester, file, "other");

			String message = projects.refusal();

			requireThat(message, "message").contains(projects.child.resolve(file).toString()).contains("not sandboxed");
		}
	}

	/**
	 * Verifies that identical skills and commands of folders below the two projects are accepted, that the requester's
	 * project may hold more of them, and that a link to a folder of the requested session's project does not make the
	 * folder's files count as files below the link.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsRequestersNestedFiles() throws IOException
	{
		try (Projects projects = new Projects())
		{
			projects.writeBoth("sub/.claude/skills/review/SKILL.md", "review");
			Projects.write(projects.requester, "sub/.claude/commands/deploy.md", "deploy");
			Projects.write(projects.requester, "other/.claude/commands/deploy.md", "deploy");
			Files.createSymbolicLink(projects.child.resolve("sub/again"), Path.of(".."));
			// Sorts before the folder that it leads to
			Files.createSymbolicLink(projects.child.resolve("alias"), Path.of("sub"));

			projects.compare();
		}
	}

	/**
	 * Verifies that a skill in a folder that a link of the requested session's project leads to is refused when the
	 * requester's project has no such link.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesNestedFileBelowLink() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Projects.write(projects.root, "outside/.claude/skills/review/SKILL.md", "review");
			Files.createSymbolicLink(projects.child.resolve("docs"), projects.root.resolve("outside"));

			String message = projects.refusal();

			requireThat(message, "message").contains(Path.of("docs/.claude").toString()).
				contains(projects.root.resolve("outside/.claude").toString());
		}
	}

	/**
	 * Returns every kind of link that the requester's commands can change.
	 *
	 * @return the links
	 */
	@DataProvider
	public Object[][] changeableLinks()
	{
		return Arrays.stream(ChangeableLink.values()).map(kind -> new Object[]{kind}).toArray(Object[][]::new);
	}

	/**
	 * Verifies that a link of the requested session's project that leads outside it is refused when the requester's
	 * commands can change what it leads to, although nothing there holds a {@code .claude} folder.
	 *
	 * @param kind the link
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "changeableLinks")
	public void refusesChangeableLink(ChangeableLink kind) throws IOException
	{
		try (Projects projects = new Projects())
		{
			CreatedLink created = createLink(projects, projects.child, kind);

			String message = projects.refusal();

			requireThat(message, "message").contains(created.link().toString()).
				contains(created.changeable().toString()).contains("the requesting session's commands can change");
		}
	}

	/**
	 * Verifies that a link of an added folder that leads outside it is refused when the requester's commands can change
	 * what it leads to, although nothing there holds a {@code .claude} folder.
	 *
	 * @param kind the link
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "changeableLinks")
	public void refusesChangeableLinkInAddedFolder(ChangeableLink kind) throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path added = Files.createDirectories(projects.root.resolve("added"));
			CreatedLink created = createLink(projects, added, kind);

			String message = projects.refusal(added);

			requireThat(message, "message").contains(created.link().toString()).
				contains(created.changeable().toString()).contains("the requesting session's commands can change");
		}
	}

	/**
	 * A link that a test created.
	 *
	 * @param link       the link
	 * @param changeable the path that a refusal of the link must name, because the requester's commands can change it
	 */
	private record CreatedLink(Path link, Path changeable)
	{
	}

	/**
	 * Creates a link that leads outside a folder of a requested session.
	 *
	 * @param projects the fixture
	 * @param folder   the folder that holds the link
	 * @param kind     the link
	 * @return the link
	 * @throws IOException if the link or what it leads to cannot be created
	 */
	private static CreatedLink createLink(Projects projects, Path folder, ChangeableLink kind) throws IOException
	{
		projects.requesterWritable.add(projects.requester);
		Path link = folder.resolve("tools");
		if (kind == ChangeableLink.FROM_SUBFOLDER_TO_WRITABLE_FOLDER)
			link = Files.createDirectories(folder.resolve("source")).resolve("tools");
		Path writable = Files.createDirectories(projects.requester.resolve("tools"));
		Path outside = Files.createDirectories(projects.root.resolve("outside"));

		Path changeable = switch (kind)
		{
			case TO_WRITABLE_FOLDER, FROM_SUBFOLDER_TO_WRITABLE_FOLDER ->
			{
				Files.createSymbolicLink(link, writable);
				yield writable;
			}
			case TO_NO_FILE_IN_WRITABLE_FOLDER ->
			{
				Path missing = projects.requester.resolve("later");
				Files.createSymbolicLink(link, missing);
				yield missing;
			}
			case TO_PARENT_OF_WRITABLE_FOLDER ->
			{
				Path cache = Files.createDirectories(outside.resolve("cache"));
				projects.requesterWritable.add(cache);
				Files.createSymbolicLink(link, outside);
				yield cache;
			}
			case TO_FOLDER_WITH_LINK_TO_WRITABLE_FOLDER ->
			{
				Path library = Files.createDirectories(outside.resolve("library"));
				Path inner = Files.createSymbolicLink(library.resolve("tools"), writable);
				Files.createSymbolicLink(link, outside);
				yield inner;
			}
			case THROUGH_WRITABLE_FOLDER ->
			{
				Path alias = Files.createSymbolicLink(projects.requester.resolve("alias"), outside);
				Files.createSymbolicLink(link, alias);
				yield projects.requester;
			}
			case TO_FILE_IN_WRITABLE_FOLDER ->
			{
				Path file = Projects.write(projects.requester, "notes.txt", "notes");
				Files.createSymbolicLink(link, file);
				yield file;
			}
			case TO_WRITABLE_FILE ->
			{
				Path file = Projects.write(outside, "notes.txt", "notes");
				projects.requesterWritable.add(file);
				Files.createSymbolicLink(link, file);
				yield file;
			}
		};
		return new CreatedLink(link, changeable);
	}

	/**
	 * Verifies that a link of the requested session's project or of an added folder is accepted when it leads to a folder
	 * or file that the requester's commands cannot change, or stays inside the folder that holds it, which they can
	 * change here.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void acceptsUnchangeableLinks() throws IOException
	{
		try (Projects projects = new Projects())
		{
			Path outside = Files.createDirectories(projects.root.resolve("outside/library"));
			Path outsideFile = Projects.write(projects.root, "outside/notes.txt", "notes");
			Path added = Files.createDirectories(projects.root.resolve("added"));
			for (Path folder : List.of(projects.child, added))
			{
				Files.createSymbolicLink(folder.resolve("library"), outside);
				Files.createSymbolicLink(folder.resolve("notes"), outsideFile);
				Projects.write(folder, "docs/guide.md", "guide");
				Files.createSymbolicLink(folder.resolve("manual"), Path.of("docs"));
				Files.createSymbolicLink(folder.resolve("guide"), Path.of("docs/guide.md"));
				Files.createSymbolicLink(folder.resolve("later"), Path.of("docs/later"));
				projects.requesterWritable.add(folder);
			}

			projects.compare(added);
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
		 * The folders that the requester's commands write. A test adds them; by default the commands write no folder.
		 */
		private final List<Path> requesterWritable = new ArrayList<>();
		/**
		 * The paths inside those folders that the requester's commands do not write.
		 */
		private final List<Path> requesterDenied = new ArrayList<>();
		/**
		 * What the requester's commands may write, in place of what {@code requesterWritable} and {@code requesterDenied}
		 * describe, or {@code null} to use those.
		 */
		private ParentPolicy requesterPolicy;
		/**
		 * The path under which the requester's project is named to the comparison.
		 */
		private Path namedRequester;
		private UserPrincipal user;
		private Path userHome;
		private Platform platform = Platform.LINUX_X64;

		/**
		 * Creates the two projects in a folder that is a Git repository, so that no repository around it is found for the
		 * requester's project. The requested session's project is a repository of its own, as the runner's copy is. The
		 * requester's commands are sandboxed and write no folder.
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
			Files.createDirectories(root.resolve(".git"));
			user = Files.getOwner(root);
			userHome = Files.createDirectories(root.resolve("home"));
			namedRequester = requester;
		}

		/**
		 * Makes the requester's project a linked work tree of a repository, as {@code git worktree add} does.
		 *
		 * @param main the repository's main checkout
		 * @throws IOException if a file cannot be written
		 */
		void linkWorkTree(Path main) throws IOException
		{
			Path gitDirectory = Files.createDirectories(main.resolve(".git/worktrees/requester"));
			Files.writeString(gitDirectory.resolve("commondir"), "../..\n");
			Files.writeString(gitDirectory.resolve("gitdir"), requester.resolve(".git") + "\n");
			Files.writeString(requester.resolve(".git"), "gitdir: " + gitDirectory + "\n");
		}

		/**
		 * Makes the requester's commands write no folder that CAT can name, but possibly more than CAT can tell.
		 *
		 * @param protectedFiles the files that the requester's harness keeps its commands from writing
		 */
		void writeUnknownFolders(Path... protectedFiles)
		{
			requesterPolicy = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.NONE, false,
				List.of(protectedFiles)).withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));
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
		 * Makes a project's {@code .claude/skills} a link.
		 *
		 * @param project the project
		 * @param target  what the link names
		 * @throws IOException if the link cannot be created
		 */
		static void linkSkills(Path project, Path target) throws IOException
		{
			Files.createDirectories(project.resolve(".claude"));
			Files.createSymbolicLink(project.resolve(".claude/skills"), target);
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
			ParentPolicy requesterWrites = requesterPolicy;
			if (requesterWrites == null)
				requesterWrites = writes(requesterWritable, requesterDenied);
			new RequesterProjectFiles(namedRequester, user, userHome, platform).requireIdentical(child, List.of(added),
				List.of(requesterWrites), List.of(writes(List.of(child.getParent()), List.of())));
		}

		/**
		 * Returns what a sandboxed session that writes some folders may write.
		 *
		 * @param folders the folders
		 * @param denied  the paths inside {@code folders} that the session's commands do not write
		 * @return the session's writes
		 */
		private static ParentPolicy writes(List<Path> folders, List<Path> denied)
		{
			return new ParentPolicy(true, folders, denied, List.of(), List.of(), HostAccess.NONE, false, List.of());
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
