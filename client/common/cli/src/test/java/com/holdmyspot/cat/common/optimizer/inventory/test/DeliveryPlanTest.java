package com.holdmyspot.cat.common.optimizer.inventory.test;

import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.EXECUTABLE;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.content;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.file;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.inventory;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.link;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Create;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Delete;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Edit;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.ReplaceLinkWithDirectory;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.WriteLink;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryConflict.Kind;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryConflict;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryPlan;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.TestFiles;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Verifies delivery preflight: the three-way comparison of the fork baseline, the current state, and the candidate.
 */
public final class DeliveryPlanTest
{
	/**
	 * Creates the test.
	 */
	public DeliveryPlanTest()
	{
	}

	/**
	 * Verifies that a base-only edit to another file survives: the plan has no conflict, changes only the candidate's
	 * file and reports the base-only path.
	 */
	@Test
	public void disjointBaseEditSurvives()
	{
		// Requirement: R-W8
		FileInventory fork = inventory(Map.of("prompts/a.md", file("a"), "prompts/b.md", file("b")));
		Overlay candidate = Overlay.of(fork).write(Path.of("prompts/a.md"), content("A"), READ_WRITE);
		FileInventory current = inventory(Map.of("prompts/a.md", file("a"), "prompts/b.md", file("B")));

		DeliveryPlan plan = DeliveryPlan.of(candidate, current);

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		requireThat(plan.changes(), "changes").isEqualTo(List.of(
			new Edit(0, Path.of("prompts/a.md"), file("a"), content("A"), READ_WRITE)));
		requireThat(plan.baseOnlyChanges(), "baseOnlyChanges").isEqualTo(List.of(Path.of("prompts/b.md")));
	}

	/**
	 * Verifies that a file changed by both the candidate and the base, or deleted by the base, stops delivery with no
	 * change to apply.
	 */
	@Test
	public void sameFileChangeConflicts()
	{
		// Requirement: R-W8
		FileInventory fork = inventory(Map.of("prompts/a.md", file("a"), "prompts/b.md", file("b")));
		Overlay candidate = Overlay.of(fork).
			write(Path.of("prompts/a.md"), content("A"), READ_WRITE).
			write(Path.of("prompts/b.md"), content("B"), READ_WRITE);
		FileInventory current = inventory(Map.of("prompts/a.md", file("base edit")));

		DeliveryPlan plan = DeliveryPlan.of(candidate, current);

		requireThat(plan.conflicts(), "conflicts").isEqualTo(List.of(
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of("prompts/a.md"), Path.of("prompts/a.md")),
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of("prompts/b.md"), Path.of("prompts/b.md"))));
		requireThat(plan.changes(), "changes").isEmpty();
	}

	/**
	 * Verifies that a created file collides with a base file at the same path, below a base file, or above base files.
	 */
	@Test
	public void structuralCollisionConflicts()
	{
		// Requirement: R-W8
		FileInventory fork = inventory(Map.of("prompts/a.md", file("a")));
		Overlay candidate = Overlay.of(fork).
			write(Path.of("prompts/new.md"), content("new"), READ_WRITE).
			write(Path.of("prompts/notes/n.md"), content("n"), READ_WRITE).
			write(Path.of("prompts/dir"), content("d"), READ_WRITE);
		FileInventory current = inventory(Map.of(
			"prompts/a.md", file("a"),
			"prompts/new.md", file("base new"),
			"prompts/notes", file("notes"),
			"prompts/dir/inner.md", file("inner")));

		DeliveryPlan plan = DeliveryPlan.of(candidate, current);

		requireThat(plan.conflicts(), "conflicts").isEqualTo(List.of(
			new DeliveryConflict(Kind.STRUCTURAL_COLLISION, Path.of("prompts/dir"), Path.of("prompts/dir/inner.md")),
			new DeliveryConflict(Kind.STRUCTURAL_COLLISION, Path.of("prompts/new.md"), Path.of("prompts/new.md")),
			new DeliveryConflict(Kind.STRUCTURAL_COLLISION, Path.of("prompts/notes/n.md"), Path.of("prompts/notes"))));
		requireThat(plan.changes(), "changes").isEmpty();
	}

	/**
	 * Verifies that delivery stops when the base changed the destination of a link through which the candidate's
	 * target was reached, or when the target path now resolves to a different file.
	 */
	@Test
	public void linkChangesConflict()
	{
		// Requirement: R-W8
		FileInventory fork = inventory(Map.of(
			"prompts/a.md", file("a"),
			"prompts/shared", link("../library"),
			"library/s.md", file("s")));
		Overlay candidate = Overlay.of(fork).
			write(Path.of("prompts/a.md"), content("A"), READ_WRITE).
			write(Path.of("library/s.md"), content("S"), READ_WRITE);
		FileInventory current = inventory(Map.of(
			"prompts", link("/elsewhere"),
			"library/s.md", file("s")));

		DeliveryPlan plan = DeliveryPlan.of(candidate, current);

		requireThat(plan.conflicts(), "conflicts").isEqualTo(List.of(
			new DeliveryConflict(Kind.LINK_DESTINATION_CHANGED, Path.of("library/s.md"), Path.of("prompts/shared")),
			new DeliveryConflict(Kind.TARGET_IDENTITY_MISMATCH, Path.of("prompts/a.md"), Path.of("prompts"))));
		requireThat(plan.changes(), "changes").isEmpty();
	}

	/**
	 * Verifies that a conflict-free plan orders deletes before writes, numbers each change, and gives each change the
	 * live state it expects before and after it is applied, and leaves a read-only external participant unchanged.
	 */
	@Test
	public void ordersChangesWithPreimages()
	{
		// Requirement: R-W8
		FileInventory fork = inventory(Map.of(
			"prompts/m.md", file("m"),
			"prompts/z.md", file("z"),
			"/external/s.md", file("s")));
		Overlay candidate = Overlay.of(fork).
			write(Path.of("prompts/m.md"), content("M"), READ_WRITE).
			delete(Path.of("prompts/z.md")).
			write(Path.of("prompts/a.md"), content("A"), EXECUTABLE);

		DeliveryPlan plan = DeliveryPlan.of(candidate, fork);

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		requireThat(plan.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
		List<DeliveryChange> changes = plan.changes();
		requireThat(changes, "changes").isEqualTo(List.of(
			new Delete(0, Path.of("prompts/z.md"), file("z")),
			new Create(1, Path.of("prompts/a.md"), content("A"), EXECUTABLE),
			new Edit(2, Path.of("prompts/m.md"), file("m"), content("M"), READ_WRITE)));
		requireThat(changes.get(0).preimage(), "deletePreimage").isEqualTo(Optional.of(file("z")));
		requireThat(changes.get(0).postimage(), "deletePostimage").isEmpty();
		requireThat(changes.get(1).preimage(), "createPreimage").isEmpty();
		requireThat(changes.get(1).postimage(), "createPostimage").isEqualTo(Optional.of(file("A", EXECUTABLE)));
		requireThat(changes.get(2).postimage(), "editPostimage").isEqualTo(Optional.of(file("M")));
	}

	/**
	 * Verifies that test files are written after the candidate's changes and before the additional files, in path
	 * order: a file that the fork records is edited with the recorded file as its preimage and keeps its mode, a file
	 * whose content the fork already records is left alone, and a new file is created.
	 */
	@Test
	public void testFilesFollowCandidateChanges()
	{
		// Requirement: R-W11
		FileInventory fork = inventory(Map.of(
			"rules/main.md", file("m"),
			".cat/tests/main/kept/scenario.md", file("s", EXECUTABLE),
			".cat/tests/main/kept/values.json", file("v")));
		Overlay candidate = Overlay.of(fork).write(Path.of("rules/main.md"), content("M"), READ_WRITE);
		TestFiles tests = new TestFiles(Map.of(
			Path.of(".cat/tests/main/kept/scenario.md"), content("S"),
			Path.of(".cat/tests/main/kept/values.json"), content("v"),
			Path.of(".cat/tests/main/created/scenario.md"), content("C"),
			Path.of(".cat/tests/main/created/values.json"), content("V")),
			Set.of(Path.of(".cat/tests/main/created")));

		DeliveryPlan plan = DeliveryPlan.of(candidate, fork, tests, Map.of(Path.of("record.json"), content("r")));

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		requireThat(plan.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
		requireThat(plan.changes(), "changes").isEqualTo(List.of(
			new Edit(0, Path.of("rules/main.md"), file("m"), content("M"), READ_WRITE),
			new Create(1, Path.of(".cat/tests/main/created/scenario.md"), content("C"), READ_WRITE),
			new Create(2, Path.of(".cat/tests/main/created/values.json"), content("V"), READ_WRITE),
			new Edit(3, Path.of(".cat/tests/main/kept/scenario.md"), file("s", EXECUTABLE), content("S"), EXECUTABLE),
			new Create(4, Path.of("record.json"), content("r"), READ_WRITE)));
	}

	/**
	 * Verifies that an executable test file is created as executable, also where it replaces a link, and that a file that
	 * the fork records gains the execute bits, also when its content is unchanged. A file system without POSIX
	 * permissions records no execute bits, so no file whose name Windows does not run is executable there.
	 */
	@Test
	public void createsExecutableTestFiles()
	{
		FileInventory fork = inventory(Map.of(
			"t/w/linked", link("../../s/linked"),
			"t/w/program", file("p", EXECUTABLE),
			"t/w/recorded", file("r"),
			"t/w/unchanged", file("u")));
		Map<Path, FileContent> files = Map.of(
			Path.of("t/w/created"), content("C"),
			Path.of("t/w/linked"), content("L"),
			Path.of("t/w/notes.md"), content("N"),
			Path.of("t/w/program"), content("p"),
			Path.of("t/w/recorded"), content("R"),
			Path.of("t/w/unchanged"), content("u"));
		TestFiles tests = new TestFiles(files, Map.of(), Set.of(), Set.of(), Set.of(), Map.of(Path.of("t/w/created"),
			true, Path.of("t/w/linked"), true, Path.of("t/w/program"), true, Path.of("t/w/recorded"), true,
			Path.of("t/w/unchanged"), true));

		DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), fork, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		boolean hasModes = PortableFiles.hasModes(fork.root());
		Set<PosixFilePermission> program = EXECUTABLE;
		if (!hasModes)
			program = READ_WRITE;
		List<DeliveryChange> expected = new ArrayList<>(List.of(
			new Create(0, Path.of("t/w/created"), content("C"), program),
			new Edit(1, Path.of("t/w/linked"), link("../../s/linked"), content("L"), program),
			new Create(2, Path.of("t/w/notes.md"), content("N"), READ_WRITE),
			new Edit(3, Path.of("t/w/recorded"), file("r"), content("R"), program)));
		if (hasModes)
			expected.add(new Edit(4, Path.of("t/w/unchanged"), file("u"), content("u"), EXECUTABLE));
		requireThat(plan.changes(), "changes").isEqualTo(expected);
	}

	/**
	 * Verifies that a recorded file that trials run without the execute bits loses them, whether its content changed
	 * or not, and keeps its other permissions, while a file that trials do not receive keeps its recorded mode. A file
	 * system without POSIX permissions records no execute bits, so the recorded modes stay there.
	 */
	@Test
	public void removesExecuteBits()
	{
		Set<PosixFilePermission> recorded = PosixFilePermissions.fromString("rwxr-x---");
		FileInventory fork = inventory(Map.of(
			"t/scenario.md", file("s", recorded),
			"t/w/changed", file("c", recorded),
			"t/w/unchanged", file("u", recorded)));
		TestFiles tests = new TestFiles(Map.of(Path.of("t/scenario.md"), content("S"), Path.of("t/w/changed"),
			content("C"), Path.of("t/w/unchanged"), content("u")), Map.of(), Set.of(), Set.of(), Set.of(),
			Map.of(Path.of("t/w/changed"), false, Path.of("t/w/unchanged"), false));

		DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), fork, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		boolean hasModes = PortableFiles.hasModes(fork.root());
		Set<PosixFilePermission> cleared = PosixFilePermissions.fromString("rw-r-----");
		if (!hasModes)
			cleared = recorded;
		List<DeliveryChange> expected = new ArrayList<>(List.of(
			new Edit(0, Path.of("t/scenario.md"), file("s", recorded), content("S"), recorded),
			new Edit(1, Path.of("t/w/changed"), file("c", recorded), content("C"), cleared)));
		if (hasModes)
			expected.add(new Edit(2, Path.of("t/w/unchanged"), file("u", recorded), content("u"), cleared));
		requireThat(plan.changes(), "changes").isEqualTo(expected);
	}

	/**
	 * Verifies that on a file system without POSIX permissions, here a ZIP file system, each new test file is planned
	 * with the mode that reading it back reports, which its name decides, so that delivery can verify what it wrote.
	 *
	 * @throws IOException if the file system cannot be used
	 */
	@Test
	public void newFilesHaveReportedModes() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FileSystem zip = FileSystems.newFileSystem(cleanup.add(Files.createTempDirectory("delivery-plan-")).
				resolve("project.zip"), Map.of("create", "true")))
		{
			Path root = Files.createDirectory(zip.getPath("/project"));
			Path script = zip.getPath("build.sh");
			Path program = zip.getPath("run.cmd");
			Path plainProgram = zip.getPath("plain.bat");
			FileInventory fork = new FileInventory(root, Map.of());
			TestFiles tests = new TestFiles(Map.of(script, content("S"), program, content("C"), plainProgram, content("B")),
				Map.of(), Set.of(), Set.of(), Set.of(), Map.of(script, true, program, true, plainProgram, false));

			DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), fork, tests, Map.of());

			requireThat(plan.changes().size(), "changes").isEqualTo(3);
			for (DeliveryChange change : plan.changes())
			{
				Create create = (Create) change;
				Path file = Files.write(root.resolve(create.target()), create.content().bytes());
				PortableFiles.setMode(file, create.permissions());
				requireThat(create.permissions(), "planned").withContext(create.target(), "target").
					isEqualTo(PortableFiles.mode(file));
			}
		}
	}

	/**
	 * Verifies that an executable test file whose content the fork records, at a path that the candidate writes, leaves
	 * the candidate's change alone instead of conflicting with it.
	 */
	@Test
	public void candidateKeepsModeOfUnchangedTestFile()
	{
		FileInventory fork = inventory(Map.of("t/w/written", file("w")));
		Overlay candidate = Overlay.of(fork).write(Path.of("t/w/written"), content("W"), READ_WRITE);
		TestFiles tests = new TestFiles(Map.of(Path.of("t/w/written"), content("w")), Map.of(), Set.of(), Set.of(),
			Set.of(), Map.of(Path.of("t/w/written"), true));

		DeliveryPlan plan = DeliveryPlan.of(candidate, fork, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		requireThat(plan.changes(), "changes").isEqualTo(List.of(
			new Edit(0, Path.of("t/w/written"), file("w"), content("W"), READ_WRITE)));
	}

	/**
	 * Verifies that a test file conflicts when the base changed it since the fork or the candidate also writes it, and
	 * that a test directory that delivery creates conflicts with any file already inside it.
	 */
	@Test
	public void testFilesConflict()
	{
		// Requirement: R-W11
		FileInventory fork = inventory(Map.of(".cat/tests/main/kept/scenario.md", file("s")));
		Overlay candidate = Overlay.of(fork).
			write(Path.of(".cat/tests/main/kept/values.json"), content("candidate"), READ_WRITE);
		FileInventory current = inventory(Map.of(
			".cat/tests/main/kept/scenario.md", file("user edit"),
			".cat/tests/main/created/notes.md", file("n")));
		TestFiles tests = new TestFiles(Map.of(
			Path.of(".cat/tests/main/kept/scenario.md"), content("S"),
			Path.of(".cat/tests/main/kept/values.json"), content("v"),
			Path.of(".cat/tests/main/created/scenario.md"), content("C")),
			Set.of(Path.of(".cat/tests/main/created")));

		DeliveryPlan plan = DeliveryPlan.of(candidate, current, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEqualTo(List.of(
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of(".cat/tests/main/kept/scenario.md"),
				Path.of(".cat/tests/main/kept/scenario.md")),
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of(".cat/tests/main/kept/values.json"),
				Path.of(".cat/tests/main/kept/values.json")),
			new DeliveryConflict(Kind.STRUCTURAL_COLLISION, Path.of(".cat/tests/main/created"),
				Path.of(".cat/tests/main/created/notes.md"))));
		requireThat(plan.changes(), "changes").isEmpty();
	}

	/**
	 * Verifies that a test link that the fork records with the same target is left alone, that a test file replaces
	 * a link that the fork records, and that a test link replaces a recorded file or is created where nothing exists.
	 */
	@Test
	public void testLinksReplacePaths()
	{
		FileInventory fork = inventory(Map.of(
			"t/w/a.md", file("a"),
			"t/w/same.md", link("a.md"),
			"t/w/old.md", link("../../s/old.md"),
			"t/w/guide.md", file("g")));
		TestFiles tests = new TestFiles(Map.of(Path.of("t/w/old.md"), content("O")),
			Map.of(Path.of("t/w/same.md"), Path.of("a.md"),
				Path.of("t/w/guide.md"), Path.of("../../s/guide.md"),
				Path.of("t/w/new.md"), Path.of("a.md")),
			Set.of());

		DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), fork, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		requireThat(plan.changes(), "changes").isEqualTo(List.of(
			new Edit(0, Path.of("t/w/old.md"), link("../../s/old.md"), content("O"), READ_WRITE),
			new WriteLink(1, Path.of("t/w/guide.md"), Optional.of(file("g")), Path.of("../../s/guide.md")),
			new WriteLink(2, Path.of("t/w/new.md"), Optional.empty(), Path.of("a.md"))));
	}

	/**
	 * Verifies that a link that the tests expand is replaced with a directory before the test files below it are
	 * created there, although the directory that the link reaches is not the link's.
	 */
	@Test
	public void expandedLinksBecomeDirectories()
	{
		FileInventory fork = inventory(Map.of(
			"s/logs/a.log", file("a"),
			"t/w/logs", link("../../s/logs")));
		TestFiles tests = new TestFiles(Map.of(
			Path.of("t/w/logs/a.log"), content("A"),
			Path.of("t/w/logs/b.log"), content("b")),
			Map.of(), Set.of(), Set.of(Path.of("t/w/logs")));

		DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), fork, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEmpty();
		requireThat(plan.changes(), "changes").isEqualTo(List.of(
			new ReplaceLinkWithDirectory(0, Path.of("t/w/logs"), link("../../s/logs")),
			new Create(1, Path.of("t/w/logs/a.log"), content("A"), READ_WRITE),
			new Create(2, Path.of("t/w/logs/b.log"), content("b"), READ_WRITE)));
	}

	/**
	 * Verifies that a link that the tests expand conflicts when the fork records no link at its path or the base
	 * retargeted it, and that the files below it add no conflicts of their own.
	 */
	@Test
	public void expandedLinksConflict()
	{
		FileInventory fork = inventory(Map.of(
			"t/w/moved", link("../../s/logs"),
			"t/w/plain.md", file("p")));
		FileInventory current = inventory(Map.of(
			"t/w/moved", link("../../s/other"),
			"t/w/plain.md", file("p")));
		TestFiles tests = new TestFiles(Map.of(
			Path.of("t/w/moved/a.log"), content("A"),
			Path.of("t/w/plain.md/a.log"), content("A")),
			Map.of(), Set.of(), Set.of(Path.of("t/w/moved"), Path.of("t/w/plain.md")));

		DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), current, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEqualTo(List.of(
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of("t/w/moved"), Path.of("t/w/moved")),
			new DeliveryConflict(Kind.STRUCTURAL_COLLISION, Path.of("t/w/plain.md"), Path.of("t/w/plain.md"))));
		requireThat(plan.changes(), "changes").isEmpty();
	}

	/**
	 * Verifies that a test link, or a test file where the fork records a link, conflicts when the base changed what
	 * the fork recorded at its path, when its directory resolves through a link, or when the base created a file at its
	 * path.
	 */
	@Test
	public void testLinksConflict()
	{
		FileInventory fork = inventory(Map.of(
			"t/w/moved.md", link("x.md"),
			"t/w/dropped.md", link("x.md"),
			"t/d", link("w")));
		FileInventory current = inventory(Map.of(
			"t/w/moved.md", link("y.md"),
			"t/w/taken.md", file("t"),
			"t/d", link("w")));
		TestFiles tests = new TestFiles(Map.of(Path.of("t/w/dropped.md"), content("D")),
			Map.of(Path.of("t/w/moved.md"), Path.of("z.md"),
				Path.of("t/d/n.md"), Path.of("../w/x.md"),
				Path.of("t/w/taken.md"), Path.of("x.md")),
			Set.of());

		DeliveryPlan plan = DeliveryPlan.of(Overlay.of(fork), current, tests, Map.of());

		requireThat(plan.conflicts(), "conflicts").isEqualTo(List.of(
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of("t/w/dropped.md"), Path.of("t/w/dropped.md")),
			new DeliveryConflict(Kind.TARGET_IDENTITY_MISMATCH, Path.of("t/d/n.md"), Path.of("t/d")),
			new DeliveryConflict(Kind.BOTH_CHANGED, Path.of("t/w/moved.md"), Path.of("t/w/moved.md")),
			new DeliveryConflict(Kind.STRUCTURAL_COLLISION, Path.of("t/w/taken.md"), Path.of("t/w/taken.md"))));
		requireThat(plan.changes(), "changes").isEmpty();
	}

	/**
	 * Verifies that a candidate that changes an external file is refused before any plan is made, because external
	 * files are read-only and delivery writes only files inside the project.
	 */
	@Test
	public void refusesExternalChange()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/a.md", file("a"),
			"/external/s.md", file("s")));
		Overlay candidate = Overlay.of(fork).
			write(Path.of("prompts/a.md"), content("A"), READ_WRITE).
			write(Path.of("/external/s.md").toAbsolutePath(), content("S"), READ_WRITE);

		IllegalArgumentException refusal = null;
		try
		{
			DeliveryPlan.of(candidate, fork);
		}
		catch (IllegalArgumentException e)
		{
			refusal = e;
		}
		requireThat(refusal, "refusal").isNotNull();
		requireThat(refusal.getMessage(), "message").contains(Path.of("/external/s.md").toAbsolutePath().toString()).
			contains("read-only");
	}
}
