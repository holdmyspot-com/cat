package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Finds the folders of a search path that a harness's sandbox lets its commands write.
 * <p>
 * A command that can write a folder of the search path can plant a program there that a process outside the sandbox
 * then runs.
 */
public final class WritablePathEntries
{
	/**
	 * The sentence that states which commands the check covers.
	 */
	public static final String COVERAGE = "This check covers only the commands that run inside the sandbox: a command " +
		"that runs with the sandbox disabled or excluded from it, and the harness's own file tools, are not covered.";

	/**
	 * Why a folder that a denial covers is not writable.
	 */
	private static final String DENIED = "a write denial of the sandbox covers it";
	/**
	 * Why a folder that no grant covers is not writable.
	 */
	private static final String UNGRANTED = "no sandbox setting that CAT read grants a write there";

	/**
	 * Prevents instantiation.
	 */
	private WritablePathEntries()
	{
	}

	/**
	 * A folder of the search path that the sandbox lets its commands write.
	 *
	 * @param folder       the absolute folder, as the search path names it
	 * @param grant        the grant that covers the folder
	 * @param couldNotTest why the write test of an uncertain folder could not run, or empty if no test was asked to
	 *                     settle it or it ran
	 */
	public record Writable(Path folder, WriteGrant grant, Optional<String> couldNotTest)
	{
		/**
		 * Creates the entry.
		 *
		 * @param folder       the absolute folder, as the search path names it
		 * @param grant        the grant that covers the folder
		 * @param couldNotTest why the write test could not run, or empty
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code folder} is relative or {@code couldNotTest} is blank
		 */
		public Writable
		{
			requireThat(folder, "folder").isAbsolute();
			requireThat(grant, "grant").isNotNull();
			requireThat(couldNotTest, "couldNotTest").isNotNull();
			if (couldNotTest.isPresent())
				requireThat(couldNotTest.get(), "couldNotTest").isNotBlank();
		}

		/**
		 * Creates an entry that no write test was asked to settle.
		 *
		 * @param folder the absolute folder, as the search path names it
		 * @param grant  the grant that covers the folder
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code folder} is relative
		 */
		public Writable(Path folder, WriteGrant grant)
		{
			this(folder, grant, Optional.empty());
		}
	}

	/**
	 * What the sandbox lets its commands do with a folder of the search path.
	 */
	public sealed interface Finding
	{
		/**
		 * Returns the folder.
		 *
		 * @return the absolute folder, as the search path names it
		 */
		Path folder();

		/**
		 * A folder that the sandbox lets its commands write.
		 *
		 * @param folder the absolute folder, as the search path names it
		 * @param grant  the grant that covers the folder
		 * @param tested {@code true} if the write test created a file there, {@code false} if the reading settled it
		 */
		record Certain(Path folder, WriteGrant grant, boolean tested) implements Finding
		{
			/**
			 * Creates the finding.
			 *
			 * @param folder the absolute folder, as the search path names it
			 * @param grant  the grant that covers the folder
			 * @param tested {@code true} if the write test created a file there
			 * @throws NullPointerException     if any argument is null
			 * @throws IllegalArgumentException if {@code folder} is relative or {@code grant} is only possible
			 */
			public Certain
			{
				requireThat(folder, "folder").isAbsolute();
				requireThat(grant, "grant").isNotNull();
				requireThat(grant.possible(), "grant.possible()").isFalse();
			}
		}

		/**
		 * A folder that the sandbox may let its commands write: a grant that CAT cannot be sure of covers it, and no
		 * write test settled it.
		 *
		 * @param folder       the absolute folder, as the search path names it
		 * @param grant        the grant that may cover the folder
		 * @param couldNotTest why the write test could not settle the folder, or empty if no test was asked to
		 */
		record Uncertain(Path folder, WriteGrant grant, Optional<String> couldNotTest) implements Finding
		{
			/**
			 * Creates the finding.
			 *
			 * @param folder       the absolute folder, as the search path names it
			 * @param grant        the grant that may cover the folder
			 * @param couldNotTest why the write test could not settle the folder, or empty
			 * @throws NullPointerException     if any argument is null
			 * @throws IllegalArgumentException if {@code folder} is relative or {@code couldNotTest} is blank
			 */
			public Uncertain
			{
				requireThat(folder, "folder").isAbsolute();
				requireThat(grant, "grant").isNotNull();
				requireThat(couldNotTest, "couldNotTest").isNotNull();
				if (couldNotTest.isPresent())
					requireThat(couldNotTest.get(), "couldNotTest").isNotBlank();
			}
		}

		/**
		 * A folder that the sandbox does not let its commands write.
		 *
		 * @param folder the absolute folder, as the search path names it
		 * @param reason why the folder is not writable
		 */
		record Unwritable(Path folder, String reason) implements Finding
		{
			/**
			 * Creates the finding.
			 *
			 * @param folder the absolute folder, as the search path names it
			 * @param reason why the folder is not writable
			 * @throws NullPointerException     if any argument is null
			 * @throws IllegalArgumentException if {@code folder} is relative or {@code reason} is blank
			 */
			public Unwritable
			{
				requireThat(folder, "folder").isAbsolute();
				requireThat(reason, "reason").isNotBlank();
			}
		}
	}

	/**
	 * Returns the folders of a search path that the sandbox lets its commands write: a folder is writable when a grant
	 * covers it or a folder above it, and no denial covers it. An empty or relative entry names the project folder or a
	 * folder below it, because the session's commands run there. A Windows entry that names a drive other than the
	 * project folder's without naming its root, such as {@code C:tools}, resolves against the current folder that this
	 * process has on that drive. Paths compare by the files that they reach. A folder that only a grant that CAT cannot
	 * be sure of covers stays uncertain, and is reported as "may be writable".
	 *
	 * @param searchPath       the search path, in the format of the platform's {@code PATH}
	 * @param projectDirectory the absolute project folder
	 * @param writes           where the sandbox lets commands write
	 * @return the writable folders, in the order of the search path, each once
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code projectDirectory} is relative
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public static List<Writable> find(String searchPath, Path projectDirectory, SandboxWrites writes)
		throws IOException
	{
		return find(searchPath, projectDirectory, writes, Optional.empty());
	}

	/**
	 * Returns the folders of a search path that the sandbox lets its commands write, as {@link #find(String, Path,
	 * SandboxWrites)} does, and settles the uncertain folders with a write test. The probe is asked once, for the
	 * uncertain folders only, and never when there is none. A folder in which the test created a file is writable for
	 * certain, with the grant's setting; a folder that the sandbox refused is dropped; a folder that the test could not
	 * settle, because it could not run or gave no answer, stays "may be writable" and names the cause. A folder that
	 * the reading settled, as writable or as not writable, takes no answer.
	 *
	 * @param searchPath       the search path, in the format of the platform's {@code PATH}
	 * @param projectDirectory the absolute project folder
	 * @param writes           where the sandbox lets commands write
	 * @param probe            tests whether commands can write the uncertain folders
	 * @return the writable folders, in the order of the search path, each once
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code projectDirectory} is relative
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public static List<Writable> find(String searchPath, Path projectDirectory, SandboxWrites writes,
		WritabilityProbe probe) throws IOException
	{
		requireThat(probe, "probe").isNotNull();
		return find(searchPath, projectDirectory, writes, Optional.of(probe));
	}

	/**
	 * Returns what the sandbox lets its commands do with each folder of a search path, as {@link #find(String, Path,
	 * SandboxWrites, WritabilityProbe)} reads it: each folder once, in the order of the search path, as writable, as
	 * not writable, or as "may be writable". The uncertain folders are settled with a write test, which the probe is
	 * asked to run once and never when no folder is uncertain. A folder that the reading settled is never tested. A
	 * reading that found no grant, as for a session with no sandbox in effect, gives no folder.
	 *
	 * @param searchPath       the search path, in the format of the platform's {@code PATH}
	 * @param projectDirectory the absolute project folder
	 * @param writes           where the sandbox lets commands write
	 * @param probe            tests whether commands can write the uncertain folders
	 * @return each folder of the search path and what the sandbox lets its commands do there, or an empty list if the
	 *   reading found no grant
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code projectDirectory} is relative
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public static List<Finding> check(String searchPath, Path projectDirectory, SandboxWrites writes,
		WritabilityProbe probe) throws IOException
	{
		requireThat(probe, "probe").isNotNull();
		return settle(classify(searchPath, projectDirectory, writes), probe);
	}

	/**
	 * Returns the folders of a search path that the sandbox lets its commands write.
	 *
	 * @param searchPath       the search path, in the format of the platform's {@code PATH}
	 * @param projectDirectory the absolute project folder
	 * @param writes           where the sandbox lets commands write
	 * @param probe            tests whether commands can write the uncertain folders, or empty to leave them uncertain
	 * @return the writable folders, in the order of the search path, each once
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code projectDirectory} is relative
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	private static List<Writable> find(String searchPath, Path projectDirectory, SandboxWrites writes,
		Optional<WritabilityProbe> probe) throws IOException
	{
		List<Finding> findings = classify(searchPath, projectDirectory, writes);
		if (probe.isPresent())
			findings = settle(findings, probe.get());
		List<Writable> writable = new ArrayList<>();
		for (Finding finding : findings)
		{
			switch (finding)
			{
				case Finding.Certain certain -> writable.add(new Writable(certain.folder(), certain.grant()));
				case Finding.Uncertain uncertain -> writable.add(new Writable(uncertain.folder(), uncertain.grant(),
					uncertain.couldNotTest()));
				case Finding.Unwritable _ ->
				{
					// The sandbox does not let a command write the folder
				}
			}
		}
		return List.copyOf(writable);
	}

	/**
	 * Returns what the reading of the sandbox says about each folder of a search path, before any write test.
	 *
	 * @param searchPath       the search path, in the format of the platform's {@code PATH}
	 * @param projectDirectory the absolute project folder
	 * @param writes           where the sandbox lets commands write
	 * @return each folder once, in the order of the search path, or an empty list if the reading found no grant
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code projectDirectory} is relative
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	private static List<Finding> classify(String searchPath, Path projectDirectory, SandboxWrites writes)
		throws IOException
	{
		requireThat(searchPath, "searchPath").isNotNull();
		requireThat(projectDirectory, "projectDirectory").isAbsolute();
		requireThat(writes, "writes").isNotNull();
		if (searchPath.isEmpty() || writes.grants().isEmpty())
			return List.of();
		List<Path> grantRoots = new ArrayList<>();
		for (WriteGrant grant : writes.grants())
			grantRoots.add(RealPaths.resolve(grant.path()));
		List<Path> denials = RealPaths.resolveAll(writes.denials());
		List<Finding> findings = new ArrayList<>();
		Set<Path> seen = new HashSet<>();
		for (String entry : searchPath.split(File.pathSeparator, -1))
		{
			Optional<Path> folder = folder(entry, projectDirectory);
			if (folder.isEmpty())
				continue;
			Path real = RealPaths.resolve(folder.get());
			if (!seen.add(real))
				continue;
			if (RealPaths.isInsideAny(real, denials))
			{
				findings.add(new Finding.Unwritable(folder.get(), DENIED));
				continue;
			}
			// A grant that is certain names the folder in preference to one that is only possible
			int covering = -1;
			for (int i = 0; i < grantRoots.size(); ++i)
			{
				if (!real.startsWith(grantRoots.get(i)))
					continue;
				if (!writes.grants().get(i).possible())
				{
					covering = i;
					break;
				}
				if (covering < 0)
					covering = i;
			}
			if (covering < 0)
				findings.add(new Finding.Unwritable(folder.get(), UNGRANTED));
			else
			{
				WriteGrant grant = writes.grants().get(covering);
				if (grant.possible())
					findings.add(new Finding.Uncertain(folder.get(), grant, Optional.empty()));
				else
					findings.add(new Finding.Certain(folder.get(), grant, false));
			}
		}
		return List.copyOf(findings);
	}

	/**
	 * Settles the uncertain folders with a write test.
	 *
	 * @param findings what the reading says about each folder, in the order of the search path
	 * @param probe    tests whether commands can write a folder
	 * @return the findings, in the same order, with each uncertain folder settled by the test's answer
	 */
	private static List<Finding> settle(List<Finding> findings, WritabilityProbe probe)
	{
		List<Path> uncertain = new ArrayList<>();
		for (Finding finding : findings)
		{
			if (finding instanceof Finding.Uncertain)
				uncertain.add(finding.folder());
		}
		if (uncertain.isEmpty())
			return findings;
		Map<Path, WritabilityProbe.Result> answers;
		String failure = null;
		try
		{
			answers = probe.test(List.copyOf(uncertain));
			requireThat(answers, "answers").isNotNull();
		}
		catch (IOException e)
		{
			answers = Map.of();
			failure = e.getMessage();
			if (failure == null || failure.isBlank())
				failure = e.getClass().getName();
		}
		List<Finding> settled = new ArrayList<>();
		for (Finding finding : findings)
		{
			if (!(finding instanceof Finding.Uncertain candidate))
			{
				settled.add(finding);
				continue;
			}
			WritabilityProbe.Result answer = answers.get(candidate.folder());
			switch (answer)
			{
				case WritabilityProbe.Result.Created _ ->
				{
					WriteGrant grant = candidate.grant();
					settled.add(new Finding.Certain(candidate.folder(), new WriteGrant(grant.path(), grant.setting()),
						true));
				}
				case WritabilityProbe.Result.Refused refused -> settled.add(new Finding.Unwritable(candidate.folder(),
					"the write test was refused: " + refused.reason()));
				case WritabilityProbe.Result.CouldNotRun couldNotRun -> settled.add(new Finding.Uncertain(
					candidate.folder(), candidate.grant(), Optional.of(couldNotRun.cause())));
				case null ->
				{
					String cause = "the write test gave no answer for this folder";
					if (failure != null)
						cause = failure;
					settled.add(new Finding.Uncertain(candidate.folder(), candidate.grant(), Optional.of(cause)));
				}
			}
		}
		return List.copyOf(settled);
	}

	/**
	 * Returns the search path of a process's environment.
	 *
	 * @param environment the environment variables
	 * @return the value of {@code PATH}, which Windows spells in any case, or an empty string if there is none
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static String searchPath(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		String value = environment.get("PATH");
		if (value == null && Platform.current().isWindows())
		{
			for (Map.Entry<String, String> entry : environment.entrySet())
			{
				if (entry.getKey().equalsIgnoreCase("PATH"))
					return entry.getValue();
			}
		}
		if (value == null)
			return "";
		return value;
	}

	/**
	 * Returns the notice that tells the user which folders of the search path the sandbox lets commands write, or may
	 * let them write, and what CAT could not read. It states which commands the check covers.
	 *
	 * @param harnessName the name of the harness whose sandbox it is, as the user knows it
	 * @param writable    the writable folders
	 * @param problems    what CAT could not read, each as a sentence
	 * @return the notice
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code writable} and {@code problems} are both empty
	 */
	public static String notice(String harnessName, List<Writable> writable, List<String> problems)
	{
		requireThat(harnessName, "harnessName").isNotBlank();
		requireThat(writable, "writable").isNotNull();
		requireThat(problems, "problems").isNotNull();
		if (writable.isEmpty() && problems.isEmpty())
			throw new IllegalArgumentException("writable and problems must not both be empty");
		StringJoiner notice = new StringJoiner("\n");
		if (writable.isEmpty())
		{
			notice.add("CAT: it could not check the folders on PATH against the sandbox of this " + harnessName +
				" session:");
		}
		else
		{
			String subject = "a folder";
			if (writable.size() != 1)
				subject = "folders";
			notice.add("CAT: the sandbox of this " + harnessName + " session " + verb(writable) + " its commands write " +
				subject + " on PATH, so a command could plant a program there that CAT or another tool outside the " +
				"sandbox later runs:");
			for (Writable entry : writable)
			{
				if (entry.grant().possible())
				{
					String cause = entry.couldNotTest().map(text -> " (could not test: " + text + ")").orElse("");
					notice.add("- " + entry.folder() + ", which may be writable, because " + entry.grant().setting() +
						" may grant it and CAT cannot tell whether the sandbox applies it" + cause);
				}
				else
					notice.add("- " + entry.folder() + ", granted by " + entry.grant().setting());
			}
		}
		if (!problems.isEmpty())
		{
			if (!writable.isEmpty())
				notice.add("CAT could not read everything that can grant a write, so other folders may be writable:");
			for (String problem : problems)
				notice.add("- " + problem);
		}
		if (!writable.isEmpty())
			notice.add("Remove the folder from PATH, or take the grant out of the setting, to close this.");
		notice.add(COVERAGE);
		return notice.toString();
	}

	/**
	 * Returns the report of a session whose {@code sandbox-status} command ran without a sandbox, as its sandbox probe
	 * shows: a command that runs as it did may write every folder that the user can, so CAT checks no folder.
	 *
	 * @param harnessName the name of the session's harness, as the user knows it
	 * @return the report
	 * @throws NullPointerException     if {@code harnessName} is null
	 * @throws IllegalArgumentException if {@code harnessName} is blank
	 */
	public static String unconfinedReport(String harnessName)
	{
		requireThat(harnessName, "harnessName").isNotBlank();
		return "CAT: the sandbox-status command of this " + harnessName + " session ran without a sandbox, so a " +
			"command that runs as it did may write any folder that the user can, and CAT checks no folder on PATH.\n" +
			COVERAGE;
	}

	/**
	 * Returns the report that tells the user what the session's sandbox lets its commands do with each folder of the
	 * search path, what CAT could not read, and which commands the check covers. A reading that found no folder and
	 * failed nowhere names no folder, because the sandbox grants no write to one, or no sandbox is in effect and there is
	 * no grant to check. A reading that found no folder because CAT could not read the settings says that it could not
	 * check the folders and names what failed.
	 *
	 * @param harnessName the name of the harness whose sandbox it is, as the user knows it
	 * @param findings    what the sandbox lets its commands do with each folder, in the order of the search path
	 * @param problems    what CAT could not read, each as a sentence
	 * @return the report
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harnessName} is blank
	 */
	public static String report(String harnessName, List<Finding> findings, List<String> problems)
	{
		requireThat(harnessName, "harnessName").isNotBlank();
		requireThat(findings, "findings").isNotNull();
		requireThat(problems, "problems").isNotNull();
		StringJoiner report = new StringJoiner("\n");
		if (findings.isEmpty())
		{
			if (problems.isEmpty())
			{
				report.add("CAT: the sandbox of this " + harnessName + " session grants a write to no folder on PATH " +
					"that CAT can read, so no folder is listed. A session with no sandbox in effect has no grant to " +
					"check, and its commands may write anywhere.");
			}
			else
			{
				report.add("CAT: it could not check the folders on PATH against the sandbox of this " + harnessName +
					" session:");
			}
		}
		else
		{
			report.add("CAT: the folders on PATH, and what the sandbox of this " + harnessName + " session lets its " +
				"commands do there:");
			for (Finding finding : findings)
			{
				switch (finding)
				{
					case Finding.Certain certain ->
					{
						String settled = "";
						if (certain.tested())
							settled = "; the write test created a file there";
						report.add("- " + certain.folder() + ": writable, granted by " + certain.grant().setting() +
							settled);
					}
					case Finding.Uncertain uncertain ->
					{
						String cause = uncertain.couldNotTest().map(text -> "; could not test: " + text).orElse("");
						report.add("- " + uncertain.folder() + ": may be writable, because " +
							uncertain.grant().setting() + " may grant it and CAT cannot tell whether the sandbox " +
							"applies it" + cause);
					}
					case Finding.Unwritable unwritable ->
						report.add("- " + unwritable.folder() + ": not writable: " + unwritable.reason());
				}
			}
		}
		if (!problems.isEmpty())
		{
			if (!findings.isEmpty())
				report.add("CAT could not read everything that can grant a write, so other folders may be writable:");
			for (String problem : problems)
				report.add("- " + problem);
		}
		boolean anyWritable = false;
		for (Finding finding : findings)
		{
			if (!(finding instanceof Finding.Unwritable))
				anyWritable = true;
		}
		if (anyWritable)
		{
			report.add("A command could plant a program in a folder that is or may be writable, which CAT or another " +
				"tool outside the sandbox later runs. Remove the folder from PATH, or take the grant out of the " +
				"setting, to close this.");
		}
		report.add(COVERAGE);
		return report.toString();
	}

	/**
	 * Returns the verb that states how the sandbox treats the folders.
	 *
	 * @param writable the writable folders, which are not empty
	 * @return {@code "lets"} if the sandbox certainly lets its commands write all of them, {@code "may let"} if it may
	 *   let them write all of them, otherwise {@code "lets or may let"}
	 */
	private static String verb(List<Writable> writable)
	{
		boolean anyPossible = false;
		boolean anyCertain = false;
		for (Writable entry : writable)
		{
			if (entry.grant().possible())
				anyPossible = true;
			else
				anyCertain = true;
		}
		if (!anyPossible)
			return "lets";
		if (!anyCertain)
			return "may let";
		return "lets or may let";
	}

	/**
	 * Returns the folder that an entry of a search path names.
	 *
	 * @param entry            the entry, which may be empty or quoted
	 * @param projectDirectory the absolute project folder, which a relative or empty entry resolves against
	 * @return the absolute, normalized folder, or empty if the entry is not a path
	 */
	private static Optional<Path> folder(String entry, Path projectDirectory)
	{
		String text = entry.strip();
		if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\""))
			text = text.substring(1, text.length() - 1);
		try
		{
			// Resolving a Windows entry such as C:tools against a folder of another drive leaves it relative
			return Optional.of(projectDirectory.resolve(text).toAbsolutePath().normalize());
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
	}
}
