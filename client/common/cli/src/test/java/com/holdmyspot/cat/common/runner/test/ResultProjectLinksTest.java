package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.ResultProjectLinks;
import com.holdmyspot.cat.common.secrets.ResultProjectLinksSecrets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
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
	 * Supplies a returned link's name in the directory {@code d}, its target, and the target of a second returned link
	 * in which {@code ..} follows a name that leads to no existing directory, so that where {@code ..} leads is unknown.
	 *
	 * @return the first link's name and target, and the second link's target
	 */
	@DataProvider
	public Object[][] parentsAfterMissingDirectory()
	{
		return new Object[][]
			{
				// Another letter case, of the link's name and of the directory that holds it
				{"A", "..", "../d/a/../payload"},
				{"A", "..", "../D/A/../payload"},
				// A composed letter and its decomposed form, which macOS takes as one name
				{"\u00E9", "..", "../d/e\u0301/../payload"},
				// A trailing dot or space, which Windows drops from a name
				{"a", "..", "../d/a./../payload"},
				{"a", "..", "../d/a /../payload"},
				// A code point that HFS+ leaves out of a name
				{"a", "..", "../d/a\u200C/../payload"},
				// A soft hyphen, which a case-folding ext4 or F2FS directory ignores
				{"A", "..", "../d/A\u00AD/../payload"},
				// A short name, which NTFS generates for a long one
				{"longlinkname", "..", "../d/LONGLI~1/../payload"},
				// A returned link that leads to an entry that does not exist
				{"A", "../absent", "../d/A/../payload"}
			};
	}

	/**
	 * Verifies that returned links are refused, and none of them created, when {@code ..} in a target follows a name
	 * that leads to no existing directory.
	 *
	 * @param name      the first link's name
	 * @param target    the first link's target
	 * @param referring the second link's target
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "parentsAfterMissingDirectory")
	public void refusesParentAfterMissingDirectory(String name, String target, String referring) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path project = createReturnedDraft(root);
			Path draft = project.resolve("draft");
			declare(root, "d/" + name, target);
			declare(root, ".cat/tests", referring);
			String refusal = "reaches \"..\" after";
			// Windows' Path.of rejects a name that ends in a space, so restore cannot parse such a target there
			boolean unparsableTarget = Platform.current().isWindows() && referring.contains(" /");
			if (unparsableTarget)
				refusal = "has an invalid target";
			// Windows compares paths without case, so it follows the first link and reaches outside the draft
			if (Platform.current().isWindows() && referring.equalsIgnoreCase("../d/" + name + "/../payload") &&
				!referring.equals("../d/" + name + "/../payload"))
				refusal = "leaves its draft directory";

			try
			{
				ResultProjectLinks.restore(project, "draft");
				throw new AssertionError("Links that may lead out of the draft were restored");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(refusal);
			}
			requireThat(Files.notExists(draft.resolve("d").resolve(name), NOFOLLOW_LINKS), "linkIsAbsent").isTrue();
			requireThat(Files.notExists(draft.resolve(".cat/tests"), NOFOLLOW_LINKS), "referringLinkIsAbsent").isTrue();
		}
	}

	/**
	 * Supplies the target of the returned link {@code d/A} and the target of a second returned link that stays in the
	 * draft.
	 *
	 * @return the first link's target and the second link's target
	 */
	@DataProvider
	public Object[][] linksThatStayInDraft()
	{
		return new Object[][]
			{
				// The link named as declared
				{"..", "../d/A/payload"},
				// The link named in another letter case, with no ".." after it
				{"..", "../d/a/payload"},
				// ".." after a returned link that leads to an existing directory
				{"../.cat", "../d/A/../payload"}
			};
	}

	/**
	 * Verifies that returned links are restored when {@code ..} in their targets follows only names that lead to
	 * existing directories.
	 *
	 * @param target    the first link's target
	 * @param referring the second link's target
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "linksThatStayInDraft")
	public void restoresLinksThatStayInDraft(String target, String referring) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path project = createReturnedDraft(root);
			Path draft = project.resolve("draft");
			declare(root, "d/A", target);
			declare(root, ".cat/tests", referring);

			ResultProjectLinks.restore(project, "draft");

			requireThat(Files.readSymbolicLink(draft.resolve("d/A")), "link").isEqualTo(Path.of(target));
			requireThat(Files.readSymbolicLink(draft.resolve(".cat/tests")), "referringLink").
				isEqualTo(Path.of(referring));
		}
	}

	/**
	 * Verifies that returned links whose names differ only in letter case are restored, with a link that names one of
	 * them as declared. A file system that takes both names as one cannot hold the two links.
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
			declare(root, ".cat/tests", "../d/b");
			try (Stream<Path> declared = Files.list(root.resolve("project-link-declarations/draft/d")))
			{
				if (declared.count() == 1)
					throw new SkipException("This file system takes the names B and b as one name");
			}

			ResultProjectLinks.restore(project, "draft");

			requireThat(Files.readSymbolicLink(draft.resolve("d/B")), "upperCaseLink").isEqualTo(Path.of("../payload"));
			requireThat(Files.readSymbolicLink(draft.resolve("d/b")), "lowerCaseLink").isEqualTo(Path.of("../other"));
			requireThat(Files.readSymbolicLink(draft.resolve(".cat/tests")), "referringLink").
				isEqualTo(Path.of("../d/b"));
		}
	}

	/**
	 * Verifies that a declared link whose name already opens a link with another target is refused, as a second name does
	 * on a file system that takes two returned names as one, and that the refused call keeps none of the links that it
	 * created. The link that exists before the call stands for the one that the call creates under the other name.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesLinkWithAnotherTarget() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path draft = createReturnedDraft(root).resolve("draft");
			Path created = draft.resolve("d/first");
			Path existing = draft.resolve("d/longlinkname");
			Files.createSymbolicLink(existing, Path.of("../other"));
			Map<Path, Path> declarations = new LinkedHashMap<>();
			declarations.put(created, Path.of("../payload"));
			declarations.put(existing, Path.of("../payload"));

			try
			{
				ResultProjectLinksSecrets.getResultProjectLinksAccess().createDeclaredLinks(declarations);
				throw new AssertionError("A link with another target than the declared one was accepted");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("which points to " + Path.of("../other"));
			}
			requireThat(Files.notExists(created, NOFOLLOW_LINKS), "createdLinkIsAbsent").isTrue();
			requireThat(Files.readSymbolicLink(existing), "existingLink").isEqualTo(Path.of("../other"));
		}
	}

	/**
	 * Verifies that a declared link that already exists with its declared target is kept, and the other links are
	 * created.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void keepsLinkWithDeclaredTarget() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "links-")).toRealPath();
			Path draft = createReturnedDraft(root).resolve("draft");
			Path existing = draft.resolve("d/longlinkname");
			Path created = draft.resolve("d/second");
			Files.createSymbolicLink(existing, Path.of("../payload"));
			Map<Path, Path> declarations = new LinkedHashMap<>();
			declarations.put(existing, Path.of("../payload"));
			declarations.put(created, Path.of("../other"));

			ResultProjectLinksSecrets.getResultProjectLinksAccess().createDeclaredLinks(declarations);

			requireThat(Files.readSymbolicLink(existing), "existingLink").isEqualTo(Path.of("../payload"));
			requireThat(Files.readSymbolicLink(created), "createdLink").isEqualTo(Path.of("../other"));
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
