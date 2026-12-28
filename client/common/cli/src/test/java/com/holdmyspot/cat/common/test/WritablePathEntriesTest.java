package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritabilityProbe.Result;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WritablePathEntries.Finding;
import com.holdmyspot.cat.common.WritablePathEntries.Writable;
import com.holdmyspot.cat.common.WriteGrant;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Verifies that {@link WritablePathEntries} finds the folders of a search path that a sandbox lets its commands write.
 */
public final class WritablePathEntriesTest
{
	/**
	 * Creates the test.
	 */
	public WritablePathEntriesTest()
	{
	}

	/**
	 * A folder that a grant names is writable, and the finding names the grant's setting.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void findsFolderThatGrantNames() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("tools/bin"));
			WriteGrant grant = new WriteGrant(bin, "sandbox.filesystem.allowWrite in settings.json");

			List<Writable> found = WritablePathEntries.find(bin.toString(), root,
				new SandboxWrites(List.of(grant), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(bin, grant)));
		}
	}

	/**
	 * A folder below a granted folder is writable, a folder that no grant covers is not, and a granted folder above a
	 * folder is not enough when the folder lies beside the grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void findsFolderBelowGrantOnly() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path below = Files.createDirectories(root.resolve("granted/tools/bin"));
			Path beside = Files.createDirectories(root.resolve("elsewhere/bin"));
			WriteGrant grant = new WriteGrant(root.resolve("granted"), "permissions.additionalDirectories");

			List<Writable> found = WritablePathEntries.find(below + File.pathSeparator + beside, root,
				new SandboxWrites(List.of(grant), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(below, grant)));
		}
	}

	/**
	 * A denial that covers a folder keeps it from being reported, even when a grant covers it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void leavesOutDeniedFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path denied = Files.createDirectories(root.resolve("granted/denied/bin"));
			Path allowed = Files.createDirectories(root.resolve("granted/allowed"));
			WriteGrant grant = new WriteGrant(root.resolve("granted"), "sandbox.filesystem.allowWrite");

			List<Writable> found = WritablePathEntries.find(denied + File.pathSeparator + allowed, root,
				new SandboxWrites(List.of(grant), List.of(root.resolve("granted/denied"))));

			requireThat(found, "found").isEqualTo(List.of(new Writable(allowed, grant)));
		}
	}

	/**
	 * Paths compare by the files that they reach: a search path entry that is a symbolic link into a granted folder is
	 * writable, and a granted symbolic link covers the folder that it reaches.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesSymbolicLinks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path real = Files.createDirectories(root.resolve("real/bin"));
			Path link = Files.createSymbolicLink(root.resolve("link"), real);
			Path other = Files.createDirectories(root.resolve("other"));
			WriteGrant grant = new WriteGrant(real, "sandbox.filesystem.allowWrite");

			List<Writable> found = WritablePathEntries.find(link + File.pathSeparator + other, root,
				new SandboxWrites(List.of(grant), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(link, grant)));
		}
	}

	/**
	 * An empty or relative entry names the project folder or a folder below it, because the session's commands run
	 * there, so a grant that covers the project folder makes it writable; a folder that appears twice is reported once.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesRelativeEntriesAgainstProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path node = Files.createDirectories(project.resolve("node_modules/.bin"));
			WriteGrant grant = new WriteGrant(project, "the session's project folder");
			String searchPath = "node_modules/.bin" + File.pathSeparator + File.pathSeparator + node;

			List<Writable> found = WritablePathEntries.find(searchPath, project,
				new SandboxWrites(List.of(grant), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(node, grant), new Writable(project, grant)));
		}
	}

	/**
	 * A Windows entry that names a drive other than the project folder's without naming its root, such as
	 * {@code C:tools}, is reported by the absolute folder that it names.
	 *
	 * @throws IOException   if the test filesystem cannot be used
	 * @throws SkipException if the platform is not Windows
	 */
	@Test
	public void resolvesDriveRelativeEntryOfOtherDrive() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows has drive-relative paths");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			// The check reads nothing in the project folder, so its drive does not have to exist
			Path project = Path.of("Z:\\project");
			if (bin.startsWith("Z:\\"))
				project = Path.of("Y:\\project");
			WriteGrant grant = new WriteGrant(bin, "sandbox.filesystem.allowWrite");

			List<Writable> found = WritablePathEntries.find(RelativePathEntries.naming(bin), project,
				new SandboxWrites(List.of(grant), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(bin, grant)));
		}
	}

	/**
	 * A sandbox that grants nothing makes no folder writable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void findsNothingWithoutGrants() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();

			List<Writable> found = WritablePathEntries.find(root.toString(), root, SandboxWrites.NONE);

			requireThat(found, "found").isEmpty();
		}
	}

	/**
	 * A folder that a possible grant and a certain grant both cover is reported with the certain grant, and a folder
	 * that only a possible grant covers is reported with that grant, which stays marked as possible.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void prefersCertainGrantAndKeepsPossibleMark() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path both = Files.createDirectories(root.resolve("both/bin"));
			Path onlyPossible = Files.createDirectories(root.resolve("possible/bin"));
			WriteGrant possibleBoth = new WriteGrant(root.resolve("both"), "a pattern", true);
			WriteGrant certainBoth = new WriteGrant(root.resolve("both"), "sandbox.filesystem.allowWrite");
			WriteGrant possible = new WriteGrant(root.resolve("possible"), "a pattern", true);

			List<Writable> found = WritablePathEntries.find(both + File.pathSeparator + onlyPossible, root,
				new SandboxWrites(List.of(possibleBoth, certainBoth, possible), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(both, certainBoth),
				new Writable(onlyPossible, possible)));
		}
	}

	/**
	 * A notice marks a possible grant as one that may be writable, names the setting, lists what CAT could not read,
	 * and states which commands the check covers.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void noticeMarksPossibleAndStatesCoverage() throws IOException
	{
		// Requirement: R-I29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path certain = Files.createDirectories(root.resolve("certain"));
			Path possible = Files.createDirectories(root.resolve("possible"));
			List<Writable> writable = List.of(
				new Writable(certain, new WriteGrant(certain, "sandbox.filesystem.allowWrite in a.json")),
				new Writable(possible, new WriteGrant(possible, "sandbox.filesystem.allowWrite in b.json", true)));

			String notice = WritablePathEntries.notice("Claude Code", writable,
				List.of("b.json holds no list in sandbox.filesystem.denyWrite"));

			requireThat(notice, "notice").contains("- " + certain + ", granted by sandbox.filesystem.allowWrite in a.json").
				contains(possible + ", which may be writable").contains("sandbox.filesystem.allowWrite in b.json").
				contains("b.json holds no list in sandbox.filesystem.denyWrite").contains(WritablePathEntries.COVERAGE);
			requireThat(WritablePathEntries.COVERAGE, "coverage").contains("disabled or excluded").
				contains("file tools");
		}
	}

	/**
	 * The sentence that both the session-start warning and the installer's warning carry says that the check covers
	 * only the commands that run inside the sandbox, and names what it leaves out: a command run with the sandbox
	 * disabled, a command excluded from the sandbox, and the harness's own file tools.
	 */
	@Test
	public void coverageStatesSandboxedCommandsOnly()
	{
		// Requirement: R-I29
		requireThat(WritablePathEntries.COVERAGE, "coverage").contains("only the commands that run inside the sandbox").
			contains("sandbox disabled").contains("excluded from it").contains("harness's own file tools").
			contains("not covered");
	}

	/**
	 * A notice with no writable folder but a problem says that CAT could not check, names the problem and states the
	 * coverage; a notice with neither is refused.
	 */
	@Test
	public void noticeForProblemsAlone()
	{
		// Requirement: R-I29
		String notice = WritablePathEntries.notice("Codex", List.of(), List.of("config.toml cannot be parsed"));

		requireThat(notice, "notice").contains("could not check").contains("config.toml cannot be parsed").
			contains(WritablePathEntries.COVERAGE).doesNotContain("Remove the folder");
		try
		{
			WritablePathEntries.notice("Codex", List.of(), List.of());
			throw new AssertionError("expected a refusal");
		}
		catch (IllegalArgumentException _)
		{
			// Expected
		}
	}

	/**
	 * A probe that gives the same answer for every folder and records each folder that it was asked about.
	 *
	 * @param asked   receives the folders, one list for each call
	 * @param answer  the answer for every folder
	 * @return the probe
	 */
	private static WritabilityProbe probe(List<List<Path>> asked, Result answer)
	{
		return folders ->
		{
			asked.add(List.copyOf(folders));
			Map<Path, Result> answers = new LinkedHashMap<>();
			for (Path folder : folders)
				answers.put(folder, answer);
			return answers;
		};
	}

	/**
	 * A folder that only a possible grant covers and in which the write test created a file is writable for certain,
	 * with the grant's setting.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createdAnswerMakesFolderWritable() throws IOException
	{
		// Requirement: R-I57, R-I58, R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("tools/bin"));
			WriteGrant possible = new WriteGrant(root.resolve("tools"), "a pattern in settings.json", true);
			List<List<Path>> asked = new ArrayList<>();

			List<Writable> found = WritablePathEntries.find(bin.toString(), root,
				new SandboxWrites(List.of(possible), List.of()), probe(asked, Result.Created.INSTANCE));

			requireThat(asked, "asked").isEqualTo(List.of(List.of(bin)));
			requireThat(found.size(), "found.size()").isEqualTo(1);
			Writable entry = found.get(0);
			requireThat(entry.folder(), "folder").isEqualTo(bin);
			requireThat(entry.grant().setting(), "setting").isEqualTo("a pattern in settings.json");
			requireThat(entry.grant().possible(), "possible").isFalse();
			requireThat(entry.couldNotTest().isPresent(), "couldNotTest.isPresent()").isFalse();
		}
	}

	/**
	 * A folder that only a possible grant covers and that the sandbox refused the write test is not writable, so it is
	 * dropped; a folder that the test created a file in stays.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusedAnswerDropsFolder() throws IOException
	{
		// Requirement: R-I57, R-I58, R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path refused = Files.createDirectories(root.resolve("tools/refused"));
			Path created = Files.createDirectories(root.resolve("tools/created"));
			WriteGrant possible = new WriteGrant(root.resolve("tools"), "a pattern in settings.json", true);
			WritabilityProbe probe = folders ->
			{
				Map<Path, Result> answers = new LinkedHashMap<>();
				answers.put(refused, new Result.Refused("Read-only file system"));
				answers.put(created, Result.Created.INSTANCE);
				return answers;
			};

			List<Writable> found = WritablePathEntries.find(refused + File.pathSeparator + created, root,
				new SandboxWrites(List.of(possible), List.of()), probe);

			requireThat(found.stream().map(Writable::folder).toList(), "folders").isEqualTo(List.of(created));
		}
	}

	/**
	 * A test that could not run leaves the folder as "may be writable" and names the cause, whether the probe says so
	 * for the folder, leaves the folder out of its answer, or fails as a whole.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void couldNotRunKeepsMayBeWritableWithCause() throws IOException
	{
		// Requirement: R-I57, R-I58, R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path said = Files.createDirectories(root.resolve("tools/said"));
			Path left = Files.createDirectories(root.resolve("tools/left"));
			WriteGrant possible = new WriteGrant(root.resolve("tools"), "a pattern in settings.json", true);
			SandboxWrites writes = new SandboxWrites(List.of(possible), List.of());
			String searchPath = said + File.pathSeparator + left;

			List<Writable> partial = WritablePathEntries.find(searchPath, root, writes, folders ->
				Map.of(said, new Result.CouldNotRun("codex is not installed")));
			List<Writable> failed = WritablePathEntries.find(searchPath, root, writes, folders ->
			{
				throw new IOException("the sandbox program did not start");
			});

			requireThat(partial.stream().map(Writable::folder).toList(), "partial.folders").isEqualTo(List.of(said, left));
			for (Writable entry : partial)
			{
				requireThat(entry.grant(), "partial.grant").isEqualTo(possible);
				requireThat(entry.couldNotTest().isPresent(), "partial.couldNotTest.isPresent()").isTrue();
			}
			requireThat(partial.get(0).couldNotTest().get(), "partial.cause").contains("codex is not installed");
			requireThat(partial.get(1).couldNotTest().get(), "partial.leftCause").contains("no answer");
			requireThat(failed.stream().map(Writable::folder).toList(), "failed.folders").isEqualTo(List.of(said, left));
			for (Writable entry : failed)
			{
				requireThat(entry.grant(), "failed.grant").isEqualTo(possible);
				requireThat(entry.couldNotTest().get(), "failed.cause").isEqualTo("the sandbox program did not start");
			}
		}
	}

	/**
	 * A folder that a certain grant covers, and a folder that a certain denial or no grant covers, are never tested,
	 * and the probe's answer for them changes nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void certainFolderIgnoresAnswer() throws IOException
	{
		// Requirement: R-I59
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path certain = Files.createDirectories(root.resolve("certain/bin"));
			Path both = Files.createDirectories(root.resolve("both/bin"));
			Path denied = Files.createDirectories(root.resolve("possible/denied"));
			Path uncovered = Files.createDirectories(root.resolve("uncovered"));
			WriteGrant certainGrant = new WriteGrant(root.resolve("certain"), "sandbox.filesystem.allowWrite");
			WriteGrant possibleBoth = new WriteGrant(root.resolve("both"), "a pattern", true);
			WriteGrant certainBoth = new WriteGrant(root.resolve("both"), "permissions.additionalDirectories");
			WriteGrant possible = new WriteGrant(root.resolve("possible"), "a pattern", true);
			List<List<Path>> asked = new ArrayList<>();
			String searchPath = certain + File.pathSeparator + both + File.pathSeparator + denied + File.pathSeparator +
				uncovered;

			List<Writable> found = WritablePathEntries.find(searchPath, root,
				new SandboxWrites(List.of(certainGrant, possibleBoth, certainBoth, possible), List.of(denied)),
				probe(asked, new Result.Refused("Read-only file system")));

			requireThat(asked, "asked").isEmpty();
			requireThat(found, "found").isEqualTo(List.of(new Writable(certain, certainGrant),
				new Writable(both, certainBoth)));
		}
	}

	/**
	 * The probe is asked once, for the uncertain folders only, and never when none is uncertain, including when the
	 * session has no sandbox in effect and so no grant.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void probeIsAskedOnlyForUncertainFolders() throws IOException
	{
		// Requirement: R-I59
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path certain = Files.createDirectories(root.resolve("certain/bin"));
			Path first = Files.createDirectories(root.resolve("possible/first"));
			Path second = Files.createDirectories(root.resolve("possible/second"));
			WriteGrant certainGrant = new WriteGrant(root.resolve("certain"), "sandbox.filesystem.allowWrite");
			WriteGrant possible = new WriteGrant(root.resolve("possible"), "a pattern", true);
			List<List<Path>> asked = new ArrayList<>();
			String searchPath = first + File.pathSeparator + certain + File.pathSeparator + second +
				File.pathSeparator + first;

			WritablePathEntries.find(searchPath, root, new SandboxWrites(List.of(certainGrant, possible), List.of()),
				probe(asked, Result.Created.INSTANCE));
			List<List<Path>> askedWithoutSandbox = new ArrayList<>();
			List<Writable> withoutSandbox = WritablePathEntries.find(searchPath, root, SandboxWrites.NONE,
				probe(askedWithoutSandbox, Result.Created.INSTANCE));

			requireThat(asked, "asked").isEqualTo(List.of(List.of(first, second)));
			requireThat(askedWithoutSandbox, "askedWithoutSandbox").isEmpty();
			requireThat(withoutSandbox, "withoutSandbox").isEmpty();
		}
	}

	/**
	 * Without a probe, as in the installer, an uncertain folder stays "may be writable" and names no test cause.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void withoutProbeKeepsMayBeWritable() throws IOException
	{
		// Requirement: R-I28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("tools/bin"));
			WriteGrant possible = new WriteGrant(root.resolve("tools"), "a pattern in settings.json", true);

			List<Writable> found = WritablePathEntries.find(bin.toString(), root,
				new SandboxWrites(List.of(possible), List.of()));

			requireThat(found, "found").isEqualTo(List.of(new Writable(bin, possible, Optional.empty())));
		}
	}

	/**
	 * A notice for a folder that a test could not settle names the cause beside the setting, and a notice for a folder
	 * that a test created a file in gives it as granted.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void noticeNamesCauseOfUnrunTest() throws IOException
	{
		// Requirement: R-I57
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("bin"));
			WriteGrant possible = new WriteGrant(bin, "a pattern in settings.json", true);

			String notice = WritablePathEntries.notice("Codex",
				List.of(new Writable(bin, possible, Optional.of("codex is not installed"))), List.of());

			requireThat(notice, "notice").contains(bin + ", which may be writable").
				contains("a pattern in settings.json").contains("could not test: codex is not installed");
		}
	}

	/**
	 * The check gives every folder on the search path once, in its order: writable for certain from the reading, writable
	 * because the write test created a file, not writable because the test was refused, may be writable because the test
	 * could not run, not writable because no grant covers it, and not writable because a denial covers it. Each tested
	 * folder says how it was settled.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void checkGivesEveryFolderAndHowItWasSettled() throws IOException
	{
		// Requirement: R-I60, R-I57, R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path certain = Files.createDirectories(root.resolve("certain/bin"));
			Path created = Files.createDirectories(root.resolve("possible/created"));
			Path refused = Files.createDirectories(root.resolve("possible/refused"));
			Path untested = Files.createDirectories(root.resolve("possible/untested"));
			Path uncovered = Files.createDirectories(root.resolve("uncovered"));
			Path denied = Files.createDirectories(root.resolve("certain/denied"));
			WriteGrant certainGrant = new WriteGrant(root.resolve("certain"), "sandbox.filesystem.allowWrite");
			WriteGrant possible = new WriteGrant(root.resolve("possible"), "a pattern in settings.json", true);
			WritabilityProbe probe = folders ->
			{
				Map<Path, Result> answers = new LinkedHashMap<>();
				answers.put(created, Result.Created.INSTANCE);
				answers.put(refused, new Result.Refused("Read-only file system"));
				answers.put(untested, new Result.CouldNotRun("codex is not installed"));
				return answers;
			};
			String searchPath = String.join(File.pathSeparator, certain.toString(), created.toString(),
				refused.toString(), untested.toString(), uncovered.toString(), denied.toString(), certain.toString());

			List<Finding> findings = WritablePathEntries.check(searchPath, root,
				new SandboxWrites(List.of(certainGrant, possible), List.of(denied)), probe);

			requireThat(findings.stream().map(Finding::folder).toList(), "folders").isEqualTo(List.of(certain,
				created, refused, untested, uncovered, denied));
			requireThat(findings.get(0), "certain").isEqualTo(new Finding.Certain(certain, certainGrant, false));
			requireThat(findings.get(1), "created").isEqualTo(new Finding.Certain(created,
				new WriteGrant(possible.path(), possible.setting()), true));
			requireThat(findings.get(2), "refused").isInstanceOf(Finding.Unwritable.class);
			requireThat(((Finding.Unwritable) findings.get(2)).reason(), "refused.reason").
				contains("the write test was refused").contains("Read-only file system");
			requireThat(findings.get(3), "untested").isEqualTo(new Finding.Uncertain(untested, possible,
				Optional.of("codex is not installed")));
			requireThat(findings.get(4), "uncovered").isInstanceOf(Finding.Unwritable.class);
			requireThat(findings.get(5), "denied").isInstanceOf(Finding.Unwritable.class);
			requireThat(((Finding.Unwritable) findings.get(5)).reason(), "denied.reason").contains("denial");
		}
	}

	/**
	 * The report names each folder as writable, not writable, may be writable naming the setting, or could not test
	 * naming the cause; says how a tested folder was settled; and states that it covers sandboxed commands only.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportNamesEachFolder() throws IOException
	{
		// Requirement: R-I60, R-I29
		Path root = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath();
		Path certain = root.resolve("certain");
		Path created = root.resolve("created");
		Path refused = root.resolve("refused");
		Path untested = root.resolve("untested");
		Path uncovered = root.resolve("uncovered");
		WriteGrant grant = new WriteGrant(certain, "sandbox.filesystem.allowWrite in settings.json");
		WriteGrant possible = new WriteGrant(root, "a pattern in settings.json", true);

		String report = WritablePathEntries.report("Claude Code", List.of(
			new Finding.Certain(certain, grant, false),
			new Finding.Certain(created, new WriteGrant(root, "a pattern in settings.json"), true),
			new Finding.Unwritable(refused, "the write test was refused: Read-only file system"),
			new Finding.Uncertain(untested, possible, Optional.of("claude did not start")),
			new Finding.Uncertain(uncovered, possible, Optional.empty())), List.of());

		requireThat(report, "report").contains("Claude Code session").
			contains("- " + certain + ": writable, granted by sandbox.filesystem.allowWrite in settings.json").
			contains("- " + created + ": writable, granted by a pattern in settings.json; the write test created a " +
				"file there").
			contains("- " + refused + ": not writable: the write test was refused: Read-only file system").
			contains("- " + untested + ": may be writable, because a pattern in settings.json may grant it and CAT " +
				"cannot tell whether the sandbox applies it; could not test: claude did not start").
			contains("- " + uncovered + ": may be writable, because a pattern in settings.json may grant it").
			contains(WritablePathEntries.COVERAGE).doesNotContain("could not check");
	}

	/**
	 * A session whose reading finds no grant, as a session with no sandbox in effect, gets a report that names no
	 * folder and runs no test; a report for settings that CAT could not read at all says that it could not check the
	 * folders and names what failed.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportWithoutSandboxOrSettings() throws IOException
	{
		// Requirement: R-I60, R-I59, R-I29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("writable-path-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("bin"));
			List<List<Path>> asked = new ArrayList<>();

			List<Finding> findings = WritablePathEntries.check(bin.toString(), root, SandboxWrites.NONE,
				probe(asked, Result.Created.INSTANCE));
			String noSandbox = WritablePathEntries.report("Codex", findings, List.of());
			String unread = WritablePathEntries.report("Codex", List.of(),
				List.of("CAT could not read /home/u/.codex/config.toml: Permission denied"));

			requireThat(asked, "asked").isEmpty();
			requireThat(findings, "findings").isEmpty();
			requireThat(noSandbox, "noSandbox").doesNotContain(bin.toString()).contains("no sandbox in effect").
				contains(WritablePathEntries.COVERAGE);
			requireThat(unread, "unread").contains("could not check the folders on PATH").
				contains("CAT could not read /home/u/.codex/config.toml: Permission denied").
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A report whose reading could not read every setting gives the folders that it found and says that other folders
	 * may be writable.
	 */
	@Test
	public void reportWithFoldersAndProblems()
	{
		// Requirement: R-I60
		Path bin = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().resolve("bin");
		WriteGrant grant = new WriteGrant(bin, "sandbox_workspace_write.writable_roots");

		String report = WritablePathEntries.report("Codex", List.of(new Finding.Certain(bin, grant, false)),
			List.of("CAT could not read the session's command line"));

		requireThat(report, "report").contains("- " + bin + ": writable, granted by " + grant.setting()).
			contains("CAT could not read everything that can grant a write, so other folders may be writable:").
			contains("- CAT could not read the session's command line");
	}
}
