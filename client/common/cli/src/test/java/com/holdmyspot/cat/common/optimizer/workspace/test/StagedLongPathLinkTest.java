package com.holdmyspot.cat.common.optimizer.workspace.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.StagedSources;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Verifies that a staged source's links lead to their targets however long the targets' paths are.
 */
public final class StagedLongPathLinkTest
{
	/**
	 * Creates the test.
	 */
	public StagedLongPathLinkTest()
	{
	}

	/**
	 * Verifies that a link to an external file whose copy lies at a path of more than 400 characters leads to the copy.
	 * Windows resolves a relative link whose target path exceeds about 320 characters to nothing, although it resolves
	 * an absolute link to a path of any length that the file system allows.
	 *
	 * @throws IOException if the fixture cannot be created, staged or read
	 */
	@Test
	public void linkToExternalFileAtLongPathLeadsToCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-staged-long-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path directory = root.resolve("external");
			for (int i = 0; i < 4; ++i)
				directory = directory.resolve("e".repeat(100));
			Path external = Files.writeString(Files.createDirectories(directory).resolve("rules.md"), "external rules",
				UTF_8);
			Files.writeString(project.resolve("prompt.md"), "prompt", UTF_8);
			Files.createSymbolicLink(project.resolve("rules.md"), external);
			ForkTree tree = ForkTree.record(project, root.resolve("campaign"),
				Set.of(Path.of("prompt.md"), Path.of("rules.md"), external));

			Path staged = new StagedSources(tree, root.resolve("campaign/staged")).
				stage(Overlay.of(tree.inventory()), Set.of());

			Path copy = staged.resolve("rules.md").toRealPath();
			requireThat(copy.toString().length(), "copyPathLength").isGreaterThan(400);
			requireThat(Files.readString(staged.resolve("rules.md"), UTF_8), "externalFileLink").
				isEqualTo("external rules");
			Path copies = staged.resolveSibling(staged.getFileName() + "-copies").toRealPath();
			requireThat(copy.startsWith(copies), "externalFileCopy").isTrue();
		}
	}
}
