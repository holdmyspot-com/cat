package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.ResultProjectLinks;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests which of the links that a nested session returns for a draft are restored.
 */
public final class ResultProjectLinksTest
{
	/**
	 * Supplies a declared link's name and a target of another returned link that names it in another spelling, which
	 * some file system takes as the same name. A file system that does so would follow the target out of the draft.
	 *
	 * @return the declared link's name and the other link's target
	 */
	@DataProvider
	public Object[][] otherSpellings()
	{
		return new Object[][]
			{
				// Another letter case, of the link's name and of the directory that holds it
				{"A", "../d/a/../payload"},
				{"A", "../D/A/../payload"},
				// A composed letter and its decomposed form, which macOS takes as one name
				{"\u00E9", "../d/e\u0301/../payload"},
				// A trailing dot, which Windows drops from a name
				{"a", "../d/a./../payload"},
				// A code point that HFS+ leaves out of a name
				{"a", "../d/a\u200C/../payload"}
			};
	}

	/**
	 * Verifies that a returned link is refused when its target names another returned link in another spelling, so that
	 * it would leave the draft on a file system that takes both spellings as one name.
	 *
	 * @param name   the declared link's name
	 * @param target the other link's target
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "otherSpellings", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*some file system takes as one.*")
	public void refusesLinkNamedInOtherSpelling(String name, String target) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path project = createReturnedDraft(root);
			declare(root, "d/" + name, "..");
			declare(root, ".cat/tests", target);

			ResultProjectLinks.restore(project, "draft");
		}
	}

	/**
	 * Verifies that returned links are restored when no target names a returned link in another spelling.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void restoresLinkNamedAsDeclared() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path project = createReturnedDraft(root);
			Path draft = project.resolve("draft");
			declare(root, "d/A", "..");
			declare(root, ".cat/tests", "../d/A/payload");

			ResultProjectLinks.restore(project, "draft");

			requireThat(Files.readSymbolicLink(draft.resolve("d/A")), "link").isEqualTo(Path.of(".."));
			requireThat(Files.readSymbolicLink(draft.resolve(".cat/tests")), "referringLink").
				isEqualTo(Path.of("../d/A/payload"));
		}
	}

	/**
	 * Verifies that returned links whose names differ only in letter case are restored when no target names either of
	 * them. A file system that takes both names as one cannot hold the two links.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void restoresLinksDifferingOnlyInCase() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path project = createReturnedDraft(root);
			Path draft = project.resolve("draft");
			declare(root, "d/B", "../payload");
			declare(root, "d/b", "../other");
			try (Stream<Path> declared = Files.list(root.resolve("project-link-declarations/draft/d")))
			{
				if (declared.count() == 1)
					throw new SkipException("This file system takes the names B and b as one name");
			}

			ResultProjectLinks.restore(project, "draft");

			requireThat(Files.readSymbolicLink(draft.resolve("d/B")), "upperCaseLink").isEqualTo(Path.of("../payload"));
			requireThat(Files.readSymbolicLink(draft.resolve("d/b")), "lowerCaseLink").isEqualTo(Path.of("../other"));
		}
	}

	/**
	 * Creates a returned project whose draft holds the directories that the tests declare links in.
	 *
	 * @param root the directory that receives the project and, beside it, the link declarations
	 * @return the project directory
	 * @throws IOException if the directories cannot be created
	 */
	private static Path createReturnedDraft(Path root) throws IOException
	{
		Path project = root.resolve("project");
		Path draft = project.resolve("draft");
		Files.createDirectories(draft.resolve("d"));
		Files.createDirectories(draft.resolve(".cat"));
		return project;
	}

	/**
	 * Declares one returned link of the draft.
	 *
	 * @param root   the directory that holds the returned project
	 * @param link   the link's path below the draft
	 * @param target the link's target
	 * @throws IOException if the declaration cannot be written
	 */
	private static void declare(Path root, String link, String target) throws IOException
	{
		Path declaration = root.resolve("project-link-declarations/draft").resolve(link);
		Files.createDirectories(declaration.getParent());
		Files.writeString(declaration, target);
	}
}
