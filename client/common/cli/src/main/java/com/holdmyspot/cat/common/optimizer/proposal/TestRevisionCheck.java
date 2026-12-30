package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision.TestRevisionBlocked;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValueJson;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.inventory.UnifiedDiff;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext.Revision.Kind;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.ProposalResult;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.Round;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TestResult;
import com.holdmyspot.cat.common.optimizer.proposal.TestRevisionProtocol.Result;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.BiFunction;
import java.util.function.Function;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Validates the result file of a session that examines prompt tests of a confirmed contract, together with the files
 * of each corrected test in the session's draft directory. A test revision examines one prompt test; a lint repair
 * round repairs every prompt test that lint failed.
 * <p>
 * Each corrected test's item replaces the examined test's item in the confirmed proposal file, and the result is
 * validated as a proposal whose other prompt tests are the confirmed ones. A corrected test must keep the examined
 * test's directory, requirements and absent triggers. A test revision's test cases may not repeat a confirmed one; a
 * lint repair round's may, but each assertion that a round keeps must keep its requirement. The session end and the
 * contract tools' {@code contract check} both validate through this class.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class TestRevisionCheck
{
	/**
	 * The result of a session that corrected the test.
	 */
	static final String REVISED = "revised";
	/**
	 * The result of a session that found the test sound.
	 */
	static final String SOUND = "sound";
	/**
	 * The result of a test revision that found no organic test able to prove a requirement.
	 */
	static final String UNPROVABLE = "unprovable";
	/**
	 * The result of a session that found that a requirement must change.
	 */
	static final String REQUIREMENT_CHANGE = "requirement_change";
	/**
	 * The result of a lint repair round that repaired the failure of the trial check of the whole proposal.
	 */
	static final String REPAIRED = "repaired";
	/**
	 * The result of a lint repair round that found that no test can take a required trial path without a persistent
	 * write.
	 */
	static final String NO_SAFE_PATH = "no_safe_path";
	private final ProposalCheck check;
	private final ObjectNode proposalFile;
	/**
	 * Every confirmed prompt test, each in its completed form, by directory.
	 */
	private final Map<Path, ObjectNode> confirmed = new HashMap<>();
	private final Kind kind;
	/**
	 * The examined prompt tests, by identifier, in order.
	 */
	private final Map<String, Examined> examined = new LinkedHashMap<>();
	/**
	 * Why the proposal's lint trials cannot run, which a lint repair round repairs in its section for the whole
	 * proposal.
	 */
	private final List<TrialCheckFailure> failures;

	/**
	 * Creates the validator of a test revision.
	 *
	 * @param check        validates proposal files against the target's recorded prompt tests
	 * @param proposalFile the confirmed proposal file
	 * @param tests        the confirmed prompt tests, each in the form that a completed proposal holds it
	 * @param test         the identifier of the examined prompt test
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code tests} holds no test with the identifier {@code test} or a test
	 *                                  without a draft directory
	 */
	TestRevisionCheck(ProposalCheck check, ObjectNode proposalFile, ArrayNode tests, String test)
	{
		this(check, proposalFile, tests, Kind.TEST_REVISION, List.of(test));
	}

	/**
	 * Creates a validator.
	 *
	 * @param check        validates proposal files against the target's recorded prompt tests
	 * @param proposalFile the confirmed proposal file
	 * @param tests        the confirmed prompt tests, each in the form that a completed proposal holds it
	 * @param kind         the kind of session
	 * @param examined     the identifiers of the examined prompt tests, in order
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code examined} is empty, repeats a test or names a test that
	 *                                  {@code tests} does not hold, a test revision examines more than one test, or
	 *                                  {@code tests} holds a test without a draft directory
	 */
	TestRevisionCheck(ProposalCheck check, ObjectNode proposalFile, ArrayNode tests, Kind kind,
		List<String> examined)
	{
		this(check, proposalFile, tests, kind, examined, List.of());
	}

	/**
	 * Creates a validator.
	 *
	 * @param check        validates proposal files against the target's recorded prompt tests
	 * @param proposalFile the confirmed proposal file
	 * @param tests        the confirmed prompt tests, each in the form that a completed proposal holds it
	 * @param kind         the kind of session
	 * @param examined     the identifiers of the examined prompt tests, in order
	 * @param failures     why the proposal's lint trials cannot run; empty unless a lint repair round repairs them
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code examined} repeats a test, names a test that the confirmed tests do
	 *                                  not hold, or is empty although the proposal's lint trials can run, a test
	 *                                  revision examines more than one test, a session other than a lint repair
	 *                                  round has failures, or {@code tests} holds a test without a draft directory
	 */
	TestRevisionCheck(ProposalCheck check, ObjectNode proposalFile, ArrayNode tests, Kind kind,
		List<String> examined, List<TrialCheckFailure> failures)
	{
		requireThat(check, "check").isNotNull();
		requireThat(proposalFile, "proposalFile").isNotNull();
		requireThat(tests, "tests").isNotNull();
		requireThat(kind, "kind").isNotNull();
		requireThat(examined, "examined").doesNotContainDuplicates();
		requireThat(failures, "failures").isNotNull();
		if (kind != Kind.LINT_REPAIR)
			requireThat(failures, "failures").isEmpty();
		if (failures.isEmpty())
			requireThat(examined, "examined").isNotEmpty();
		if (kind == Kind.TEST_REVISION)
			requireThat(examined, "examined").size().isEqualTo(1);
		this.failures = List.copyOf(failures);
		this.check = check;
		this.proposalFile = proposalFile.deepCopy();
		this.kind = kind;
		Map<String, ObjectNode> byId = new HashMap<>();
		for (JsonNode node : tests)
		{
			JsonNode draft = node.get("draft");
			if (draft == null)
				throw new IllegalArgumentException("The confirmed test " + node.get("id") + " has no draft directory");
			byId.put(node.get("id").asString(), (ObjectNode) node);
			confirmed.put(Path.of(draft.get("directory").asString()), ((ObjectNode) node).deepCopy());
		}
		for (String test : examined)
		{
			ObjectNode node = byId.get(test);
			if (node == null)
				throw new IllegalArgumentException("The confirmed contract has no test " + test);
			this.examined.put(test, Examined.of(node));
		}
	}

	/**
	 * Returns the strings of a JSON array.
	 *
	 * @param array the array
	 * @return the strings
	 */
	private static List<String> strings(JsonNode array)
	{
		List<String> strings = new ArrayList<>();
		for (JsonNode element : array)
			strings.add(element.asString());
		return strings;
	}

	/**
	 * Returns the examined prompt test's directory, for a session that examines one test.
	 *
	 * @return the directory, relative to the draft directories
	 * @throws IllegalStateException if the session examines more than one test
	 */
	Path directory()
	{
		if (examined.size() != 1)
			throw new IllegalStateException("The session examines " + examined.size() + " tests");
		return examined.values().iterator().next().directory();
	}

	/**
	 * Returns the examined prompt tests' directories.
	 *
	 * @return the directories, relative to the draft directories, in the order of the examined tests
	 */
	List<Path> directories()
	{
		return examined.values().stream().map(Examined::directory).toList();
	}

	/**
	 * Returns the directories of the prompt tests whose files the session's draft directory receives: the examined
	 * tests', or every test's when the proposal's lint trials cannot run, since a round may then add a disposable
	 * fixture to any test's workspace.
	 *
	 * @return the directories, relative to the draft directories, in order
	 */
	List<Path> received()
	{
		if (failures.isEmpty())
			return directories();
		return confirmed.keySet().stream().sorted().toList();
	}

	/**
	 * Returns the directory of an examined prompt test.
	 *
	 * @param test the test's identifier
	 * @return the directory, relative to the draft directories
	 * @throws IllegalArgumentException if the session does not examine {@code test}
	 */
	Path directory(String test)
	{
		Examined found = examined.get(test);
		if (found == null)
			throw new IllegalArgumentException("The session does not examine the test " + test);
		return found.directory();
	}

	/**
	 * Returns the problems of a result that changed files outside the directories of the tests that it corrected.
	 *
	 * @param draftName the name of the session's draft directory, relative to its project
	 * @param changed   the changed files, relative to the draft directory
	 * @param corrected the directories of the tests that the result corrected, relative to the draft directory
	 * @return a problem for each file
	 */
	List<String> outsideProblems(String draftName, List<Path> changed, List<Path> corrected)
	{
		return outsideProblems(draftName, changed, Map.of(), new RoundFiles(corrected, Set.of()));
	}

	/**
	 * Returns the problems of a lint repair round that changed files outside the directories of the tests that it
	 * corrected, other than the disposable fixtures that it added, or that names as a fixture a file that it did not
	 * add.
	 *
	 * @param draftName the name of the session's draft directory, relative to its project
	 * @param changed   the changed files, relative to the draft directory
	 * @param received  the hash of each file that the draft directory received, by its path relative to it
	 * @param files     the directories of the tests that the round corrected and the fixtures that it added
	 * @return a problem for each file
	 */
	List<String> outsideProblems(String draftName, List<Path> changed, Map<Path, Sha256> received,
		RoundFiles files)
	{
		List<String> problems = new ArrayList<>();
		for (Path fixture : files.fixtures())
		{
			if (received.containsKey(fixture))
			{
				problems.add(draftName + "/" + PortablePaths.text(fixture) + ": the session received this file, " +
					"and a disposable fixture is a file that the round adds; name a new file, or keep the scope " +
					"condition");
			}
		}
		List<Path> outside = new ArrayList<>();
		for (Path file : changed)
		{
			if (!files.fixtures().contains(file))
				outside.add(file);
		}
		problems.addAll(outsideProblems(draftName, outside, files.corrected(), !files.fixtures().isEmpty()));
		return problems;
	}

	/**
	 * Returns the problems of files that a session changed outside the directories of the tests that it corrected.
	 *
	 * @param draftName the name of the session's draft directory, relative to its project
	 * @param changed   the changed files, relative to the draft directory
	 * @param corrected the directories of the tests that the result corrected, relative to the draft directory
	 * @param fixtures  {@code true} if the round added disposable fixtures, which it may
	 * @return a problem for each file
	 */
	private List<String> outsideProblems(String draftName, List<Path> changed, List<Path> corrected,
		boolean fixtures)
	{
		String allowed;
		if (kind == Kind.TEST_REVISION)
		{
			allowed = "a correction changes only the files in the test's directory `" + draftName + "/" +
				PortablePaths.text(directory()) + "`";
		}
		else if (corrected.isEmpty())
			allowed = "a round that revises no test changes no file";
		else
		{
			StringJoiner directories = new StringJoiner("`, `", "`", "`");
			for (Path directory : corrected)
				directories.add(draftName + "/" + PortablePaths.text(directory));
			allowed = "a round changes only the files in the directories of the tests that it revises: " + directories;
		}
		if (kind == Kind.LINT_REPAIR && (fixtures || !failures.isEmpty()))
			allowed += ", apart from the disposable fixtures that its removed scope conditions name";
		List<String> problems = new ArrayList<>();
		for (Path file : changed)
		{
			problems.add(draftName + "/" + PortablePaths.text(file) + ": " + allowed + "; restore this file as the " +
				"session received it");
		}
		return problems;
	}

	/**
	 * Validates a test revision's result.
	 *
	 * @param output          the result file's object, which this method does not change
	 * @param project         the session's project, which holds the draft directory; problems name files relative
	 *                        to it
	 * @param draft           the session's draft directory, which holds the examined prompt test's files
	 * @param observedSources the prompt sources that the harness reported loading when the contract author ran
	 * @param profiles        the profile evidence that the confirmed proposal was derived with
	 * @param salt            the salt that validates the corrected contract
	 * @param split           {@code true} to refuse a corrected test with fewer than
	 *                        {@value Proposal#MINIMUM_OUTCOMES} distinct expected outcomes in a part of the split that
	 *                        {@code salt} draws
	 * @return the outcome; a corrected test's proposal has the session's draft directory, which holds only the
	 *   examined prompt test, and no derived sources
	 * @throws IllegalStateException    if the session is not a test revision
	 * @throws InvalidProposalException if the object has an unknown {@code result}, blank {@code reasons}, a
	 *                                  {@code test} that does not match its {@code result}, or a
	 *                                  {@code proposed_change} that does not match it; or if the corrected test
	 *                                  changes the examined test's directory, requirements or absent triggers,
	 *                                  repeats one of its test cases, lacks distinct expected outcomes in a part of
	 *                                  the split, or makes the contract invalid. The exception lists every problem
	 *                                  found.
	 */
	Result validate(ObjectNode output, Path project, Path draft, String observedSources, ProfileEvidence profiles,
		long salt, boolean split) throws InvalidProposalException
	{
		return validate(output, project, project, draft, observedSources, profiles, salt, split, ignored -> List.of());
	}

	/**
	 * Validates a test revision's result and checks the new test after its mechanical checks pass.
	 *
	 * @param output          the result file's object
	 * @param project         the session's project
	 * @param authored        the directory that held the project's files, with each symbolic link intact, when the
	 *                        contract author ran, in which the declared referenced files are read
	 * @param draft           the session's draft directory
	 * @param observedSources the prompt sources reported when the contract author ran
	 * @param profiles        the confirmed proposal's profile evidence
	 * @param salt            the confirmed contract's salt
	 * @param split           whether to check distinct outcomes in each part
	 * @param checkReadyTest  returns additional problems of a mechanically valid revision
	 * @return the examination outcome
	 * @throws IllegalStateException    if the session is not a test revision
	 * @throws InvalidProposalException if any check refuses it
	 */
	Result validate(ObjectNode output, Path project, Path authored, Path draft, String observedSources,
		ProfileEvidence profiles, long salt, boolean split,
		Function<ProposalCheck.Assessment, List<String>> checkReadyTest)
		throws InvalidProposalException
	{
		if (kind != Kind.TEST_REVISION)
			throw new IllegalStateException("A " + kind + " session's result is a round");
		Examined test = examined.values().iterator().next();
		List<String> problems = new ArrayList<>();
		String result = text(output, "result");
		String reasons = text(output, "reasons");
		String proposedChange = text(output, "proposed_change");
		JsonNode corrected = output.get("test");
		if (reasons == null)
			problems.add("$.reasons: state the rule that the test breaks or follows, and the evidence for it");
		Result outcome = null;
		switch (result)
		{
			case REVISED ->
			{
				requireNull(proposedChange, "$.proposed_change", result, problems);
				if (corrected instanceof ObjectNode item)
				{
					Optional<Assessed> revised = Optional.empty();
					if (keepsDirectory(item, test, "$.test", "revision", problems))
					{
						revised = revised(Map.of(test, item), Map.of(test.id(), "$.test"), null, project, authored,
							draft, observedSources, profiles, salt, split, problems);
					}
					if (revised.isPresent() && problems.isEmpty())
						problems.addAll(checkReadyTest.apply(revised.get().assessment()));
					if (revised.isPresent() && reasons != null)
						outcome = new Result.Revised(revised.get().proposal(), reasons);
				}
				else
				{
					problems.add("$.test: a revised result holds the corrected test's item, as the proposal file's " +
						"tests hold it");
				}
			}
			case SOUND ->
			{
				requireNull(corrected, "$.test", result, problems);
				requireNull(proposedChange, "$.proposed_change", result, problems);
				if (reasons != null)
					outcome = new Result.Sound(reasons);
			}
			case UNPROVABLE ->
			{
				requireNull(corrected, "$.test", result, problems);
				if (reasons != null)
				{
					outcome = new Result.Blocked(TestRevisionBlocked.Reason.UNPROVABLE, reasons,
						Optional.ofNullable(proposedChange).orElse(""));
				}
			}
			case REQUIREMENT_CHANGE ->
			{
				requireNull(corrected, "$.test", result, problems);
				if (proposedChange == null)
				{
					problems.add("$.proposed_change: a requirement_change result states the requirement change as " +
						"feedback on the confirmed contract");
				}
				else if (reasons != null)
				{
					outcome = new Result.Blocked(TestRevisionBlocked.Reason.REQUIREMENT_CHANGE, reasons,
						proposedChange);
				}
			}
			case null, default -> problems.add("$.result: must be one of " + REVISED + ", " + SOUND + ", " +
				UNPROVABLE + " or " + REQUIREMENT_CHANGE);
		}
		if (!problems.isEmpty())
			throw new InvalidProposalException(problems);
		return outcome;
	}

	/**
	 * Validates a lint repair round's result, which gives one entry for each prompt test that the round repairs, and
	 * checks the files that the round changed once its entries are valid.
	 *
	 * @param output          the result file's object, which this method does not change
	 * @param project         the session's project, which holds the draft directory; problems name files relative to
	 *                        it
	 * @param authored        the directory that held the project's files, with each symbolic link intact, when the
	 *                        contract author ran, in which the declared referenced files are read
	 * @param draft           the session's draft directory, which holds the repaired prompt tests' files
	 * @param observedSources the prompt sources that the harness reported loading when the contract author ran
	 * @param profiles        the profile evidence that the confirmed proposal was derived with
	 * @param salt            the salt that validates the corrected contract
	 * @param split           {@code true} to refuse a corrected test with fewer than
	 *                        {@value Proposal#MINIMUM_OUTCOMES} distinct expected outcomes in a part of the split that
	 *                        {@code salt} draws
	 * @param unsound         the tests that may not be reported sound, because they failed a lint check or have a
	 *                        failure among their lint trial findings
	 * @param checkReadyRound returns the additional problems of a round whose entries are valid, given the
	 *                        directories of the tests that it revised with the disposable fixtures that it added, and
	 *                        the assessment of its corrected contract, which is empty if it changed nothing
	 * @return the round's outcome for each test and for the proposal; its proposal, if it revised a test or repaired
	 *   the proposal, has the session's draft directory and no derived sources
	 * @throws IllegalStateException    if the session is not a lint repair round
	 * @throws InvalidProposalException if the object lacks an entry for a repaired test or has an entry for another
	 *                                  test or a second one for a test, or an entry has a result other than
	 *                                  {@code revised}, {@code sound} or {@code requirement_change}, a
	 *                                  {@code sound} result for a test of {@code unsound}, blank {@code reasons}, or
	 *                                  a {@code test} or {@code proposed_change} that does not match its result; if a
	 *                                  corrected test changes its directory, requirements, absent triggers or the
	 *                                  requirement of an assertion that it keeps, lacks
	 *                                  distinct expected outcomes in a part of the split, or makes the contract
	 *                                  invalid; if its section for the proposal is present although the proposal's
	 *                                  lint trials can run or absent although they cannot, or does not repair the
	 *                                  proposal within its bounds; or if {@code checkReadyRound} finds a problem. The
	 *                                  exception lists every problem found. A draft directory that exceeds a limit
	 *                                  that {@link WorkspaceReadBudget} sets is refused before the object is checked,
	 *                                  and the exception lists only that problem.
	 */
	Round validateRound(ObjectNode output, Path project, Path authored, Path draft, String observedSources,
		ProfileEvidence profiles, long salt, boolean split, Set<String> unsound,
		BiFunction<RoundFiles, Optional<ProposalCheck.Assessment>, List<String>> checkReadyRound)
		throws InvalidProposalException
	{
		requireThat(unsound, "unsound").isNotNull();
		if (kind != Kind.LINT_REPAIR)
			throw new IllegalStateException("A " + kind + " session's result is not a round");
		DraftDirectory.requireCheckable(draft);
		List<String> problems = new ArrayList<>();
		if (!(output.get("tests") instanceof ArrayNode entries))
		{
			throw new InvalidProposalException(List.of("$.tests: list one entry for each test that the round " +
				"repairs: " + String.join(", ", examined.keySet())));
		}
		Map<String, TestResult> results = new HashMap<>();
		Map<Examined, ObjectNode> corrected = new LinkedHashMap<>();
		Map<String, String> locations = new HashMap<>();
		for (int i = 0; i < entries.size(); ++i)
		{
			String location = "$.tests[" + i + "]";
			if (!(entries.get(i) instanceof ObjectNode entry))
			{
				problems.add(location + ": must be an object");
				continue;
			}
			String id = text(entry, "id");
			Examined test = null;
			if (id == null)
				problems.add(location + ".id: name the test that the entry concerns");
			else if (!examined.containsKey(id))
			{
				problems.add(location + ".id: `" + id + "` is not a test that this round repairs; give entries only " +
					"for " + String.join(", ", examined.keySet()));
			}
			else if (locations.containsKey(id))
				problems.add(location + ".id: test `" + id + "` already has an entry; give each test one entry");
			else
			{
				test = examined.get(id);
				locations.put(id, location);
			}
			Optional<TestResult> result = entry(entry, location, test, unsound, corrected, problems);
			if (result.isPresent())
				results.put(id, result.get());
		}
		for (String id : examined.keySet())
		{
			if (!locations.containsKey(id))
				problems.add("$.tests: has no entry for test `" + id + "`; give each test that the round repairs one entry");
		}
		ProposalRepair section = proposalRepair(output, draft, problems);
		if (!problems.isEmpty())
			throw new InvalidProposalException(problems);

		Optional<Assessed> assessed = Optional.empty();
		boolean repaired = section != null && section.result() == ProposalResult.Outcome.REPAIRED;
		if (!corrected.isEmpty() || repaired)
		{
			Map<String, String> testLocations = new HashMap<>();
			for (Examined test : corrected.keySet())
				testLocations.put(test.id(), locations.get(test.id()) + ".test");
			assessed = revised(corrected, testLocations, section, project, authored, draft, observedSources, profiles,
				salt, split, problems);
		}
		if (problems.isEmpty())
		{
			List<Path> directories = corrected.keySet().stream().map(Examined::directory).toList();
			Set<Path> fixtures = Set.of();
			if (section != null)
				fixtures = section.fixtures().keySet();
			problems.addAll(checkReadyRound.apply(new RoundFiles(directories, fixtures),
				assessed.map(Assessed::assessment)));
		}
		if (!problems.isEmpty())
			throw new InvalidProposalException(problems);
		List<TestResult> ordered = new ArrayList<>();
		for (String id : examined.keySet())
			ordered.add(results.get(id));
		Optional<ProposalResult> proposalResult = Optional.empty();
		if (section != null)
		{
			Set<Path> fixtureDirectories = new HashSet<>(section.fixtures().values());
			List<String> fixtureTests = new ArrayList<>();
			for (JsonNode item : proposalFile.path("tests"))
			{
				Path directory = Path.of(item.path("directory").asString());
				if (fixtureDirectories.contains(directory))
					fixtureTests.add(confirmed.get(directory).path("id").asString());
			}
			proposalResult = Optional.of(new ProposalResult(section.result(), section.reasons(),
				List.copyOf(section.fixtures().keySet()), fixtureTests, dependentsDifference(section),
				section.removed()));
		}
		return new Round(assessed.map(Assessed::proposal), ordered, proposalResult);
	}

	/**
	 * Returns the change that a round's section for the whole proposal makes to the proposal file's dependents.
	 *
	 * @param section the section
	 * @return the change as a unified diff of the dependents' JSON, empty if the round keeps them
	 */
	private String dependentsDifference(ProposalRepair section)
	{
		if (section.dependents() == null)
			return "";
		String before = proposalFile.path("dependents").toPrettyString() + "\n";
		String after = section.dependents().toPrettyString() + "\n";
		if (before.equals(after))
			return "";
		return UnifiedDiff.of(List.of(new FileDelta(Path.of("dependents"),
			new FileContent(before.getBytes(StandardCharsets.UTF_8)),
			new FileContent(after.getBytes(StandardCharsets.UTF_8)), Set.of())));
	}

	/**
	 * Validates a lint repair round's section for the whole proposal, which it gives when the proposal's lint trials
	 * cannot run.
	 *
	 * @param output   the result file's object
	 * @param draft    the session's draft directory
	 * @param problems the problems found so far, which this method adds to
	 * @return the section, or {@code null} if the proposal's lint trials can run or the section has a problem
	 */
	private ProposalRepair proposalRepair(ObjectNode output, Path draft, List<String> problems)
	{
		JsonNode node = output.get("proposal");
		boolean absent = node == null || node.isNull();
		if (failures.isEmpty())
		{
			if (!absent)
			{
				problems.add("$.proposal: must be null, because the proposal's lint trials can run; a round gives a " +
					"result for the proposal only when its request lists failures for the proposal");
			}
			return null;
		}
		if (!(node instanceof ObjectNode section))
		{
			problems.add("$.proposal: the proposal's lint trials cannot run, so give the proposal's result: " +
				REPAIRED + " or " + NO_SAFE_PATH);
			return null;
		}
		List<String> found = new ArrayList<>();
		String result = text(section, "result");
		String reasons = text(section, "reasons");
		if (reasons == null)
		{
			found.add("$.proposal.reasons: state why the proposal's lint trials cannot run, and how the result " +
				"addresses it");
		}
		JsonNode dependents = section.get("dependents");
		if (dependents != null && dependents.isNull())
			dependents = null;
		if (dependents != null && !dependents.isArray())
		{
			found.add("$.proposal.dependents: must be null to keep the dependents, or the corrected list of " +
				"every dependent");
		}
		Set<Integer> failing = new HashSet<>();
		for (TrialCheckFailure failure : failures)
			failure.scopeCondition().ifPresent(failing::add);
		Map<Integer, List<Path>> removed = new LinkedHashMap<>();
		Map<Path, Path> fixtures = new LinkedHashMap<>();
		JsonNode removals = section.get("removed_scope_conditions");
		if (removals != null && !removals.isNull() && !removals.isArray())
			found.add("$.proposal.removed_scope_conditions: must be a list");
		else if (removals != null)
		{
			for (int i = 0; i < removals.size(); ++i)
			{
				String location = "$.proposal.removed_scope_conditions[" + i + "]";
				JsonNode removal = removals.get(i);
				JsonNode condition = removal.get("scope_condition");
				Integer position = null;
				if (condition == null || !condition.isInt() || !failing.contains(condition.asInt()))
				{
					found.add(location + ".scope_condition: name, by its position in the proposal file's " +
						"scope_conditions, an ineligible_trial_effect scope condition that the request lists among the " +
						"proposal's failures");
				}
				else if (removed.containsKey(condition.asInt()))
				{
					found.add(location + ".scope_condition: scope condition " + condition.asInt() + " is already " +
						"removed; remove each scope condition once");
				}
				else
					position = condition.asInt();
				JsonNode names = removal.path("fixtures");
				if (!names.isArray() || names.isEmpty())
				{
					found.add(location + ".fixtures: a round removes a scope condition only when a disposable " +
						"fixture that it adds keeps every required trial path of the condition inside the trial copy; " +
						"name each such fixture, or keep the scope condition");
					continue;
				}
				Map<Path, Path> named = new LinkedHashMap<>();
				for (int j = 0; j < names.size(); ++j)
					fixture(names.get(j), location + ".fixtures[" + j + "]", draft, named, found);
				fixtures.putAll(named);
				if (position != null)
					removed.put(position, List.copyOf(named.keySet()));
			}
		}
		switch (result)
		{
			case REPAIRED ->
			{
				if (dependents == null && removed.isEmpty() && found.isEmpty())
				{
					found.add("$.proposal: a repaired result corrects the dependents, removes a scope condition " +
						"with the disposable fixture that resolves it, or both");
				}
			}
			case NO_SAFE_PATH ->
			{
				if (dependents != null)
					found.add("$.proposal.dependents: must be null when the result is " + NO_SAFE_PATH);
				if (removals != null && !removals.isNull() && !removals.isEmpty())
				{
					found.add("$.proposal.removed_scope_conditions: must be empty when the result is " +
						NO_SAFE_PATH);
				}
			}
			case null, default -> found.add("$.proposal.result: must be " + REPAIRED + ", when the round " +
				"repaired why the proposal's lint trials cannot run, or " + NO_SAFE_PATH + ", when no test can take " +
				"a required trial path without a persistent write");
		}
		problems.addAll(found);
		if (!found.isEmpty())
			return null;
		ProposalResult.Outcome outcome = ProposalResult.Outcome.NO_SAFE_PATH;
		if (result.equals(REPAIRED))
			outcome = ProposalResult.Outcome.REPAIRED;
		return new ProposalRepair(outcome, reasons, dependents, removed, fixtures);
	}

	/**
	 * Validates the name of a disposable fixture that a round adds to a prompt test's workspace.
	 *
	 * @param name     the fixture's name in the result file
	 * @param location the name's location in the result file
	 * @param draft    the session's draft directory
	 * @param fixtures receives the fixture's path with the directory of its test, both relative to the draft
	 *                 directory
	 * @param problems the problems found so far, which this method adds to
	 * @throws UncheckedIOException if the draft directory cannot be read
	 */
	private void fixture(JsonNode name, String location, Path draft, Map<Path, Path> fixtures,
		List<String> problems)
	{
		Path path = null;
		if (name != null && name.isString() && !name.asString().isBlank())
		{
			try
			{
				path = Path.of(name.asString()).normalize();
			}
			catch (InvalidPathException _)
			{
				path = null;
			}
		}
		Path test = null;
		if (path != null && !PortablePaths.isRooted(path) && !path.startsWith(".."))
		{
			for (Path directory : confirmed.keySet())
			{
				Path workspace = directory.resolve(PromptTestFiles.WORKSPACE);
				if (path.startsWith(workspace) && !path.equals(workspace))
					test = directory;
			}
		}
		if (test == null)
		{
			problems.add(location + ": name a file in a prompt test's workspace directory, relative to the draft " +
				"directory, such as `<test directory>/" + PromptTestFiles.WORKSPACE + "/<file>`");
			return;
		}
		Path file = draft.resolve(path.toString());
		boolean regular;
		try
		{
			// A fixture reached through a link would place another directory's file in the trial's workspace
			regular = Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) &&
				file.toRealPath().equals(draft.toRealPath().resolve(path.toString()));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		if (!regular)
		{
			problems.add(location + ": the draft directory has no regular file `" + PortablePaths.text(path) +
				"` outside a link; write the fixture there");
			return;
		}
		fixtures.put(path, test);
	}

	/**
	 * Adds a problem if a corrected test's item names another directory than the examined test's.
	 *
	 * @param item     the corrected test's item
	 * @param test     the examined test
	 * @param location the item's location in the result file
	 * @param session  the session's result as a problem names it, such as {@code revision} or {@code round}
	 * @param problems the problems found so far, which this method adds to
	 * @return {@code true} if the item keeps the examined test's directory
	 */
	private static boolean keepsDirectory(ObjectNode item, Examined test, String location, String session,
		List<String> problems)
	{
		String directory = PortablePaths.text(test.directory());
		JsonNode itemDirectory = item.get("directory");
		if (itemDirectory != null && itemDirectory.isString() && itemDirectory.asString().equals(directory))
			return true;
		problems.add(location + ".directory: a " + session + " keeps the directory `" + directory + "`");
		return false;
	}

	/**
	 * Validates one entry of a lint repair round's result.
	 *
	 * @param entry     the entry
	 * @param location  the entry's location in the result file
	 * @param test      the test that the entry concerns, or {@code null} if its {@code id} names no repaired test or
	 *                  repeats one
	 * @param unsound   the tests that may not be reported sound
	 * @param corrected receives the corrected test's item of a revised entry, by its test
	 * @param problems  the problems found so far, which this method adds to
	 * @return the test's outcome, or empty if the entry has a problem
	 */
	private static Optional<TestResult> entry(ObjectNode entry, String location, Examined test,
		Set<String> unsound, Map<Examined, ObjectNode> corrected, List<String> problems)
	{
		int before = problems.size();
		String result = text(entry, "result");
		String reasons = text(entry, "reasons");
		String proposedChange = text(entry, "proposed_change");
		JsonNode item = entry.get("test");
		if (reasons == null)
		{
			problems.add(location + ".reasons: state what lint found, the cause in the test, and how the result " +
				"addresses it");
		}
		LintRound.Outcome outcome = null;
		switch (result)
		{
			case REVISED ->
			{
				outcome = LintRound.Outcome.REVISED;
				requireNull(proposedChange, location + ".proposed_change", result, problems);
				if (!(item instanceof ObjectNode testItem))
				{
					problems.add(location + ".test: a revised entry holds the corrected test's item, as the proposal " +
						"file's tests hold it");
				}
				else if (test != null && keepsDirectory(testItem, test, location + ".test", "round", problems))
					corrected.put(test, testItem);
			}
			case SOUND ->
			{
				outcome = LintRound.Outcome.SOUND;
				requireNull(item, location + ".test", result, problems);
				requireNull(proposedChange, location + ".proposed_change", result, problems);
				if (test != null && unsound.contains(test.id()))
				{
					problems.add(location + ".result: test `" + test.id() + "` failed a lint check or a lint trial " +
						"that only a correction repairs, so it cannot be reported sound. Return a revised test that " +
						"repairs every failure");
				}
			}
			case REQUIREMENT_CHANGE ->
			{
				outcome = LintRound.Outcome.REQUIREMENT_CHANGE;
				requireNull(item, location + ".test", result, problems);
				if (proposedChange == null)
				{
					problems.add(location + ".proposed_change: a requirement_change entry states the requirement " +
						"change as feedback on the contract");
				}
			}
			case null, default -> problems.add(location + ".result: must be one of " + REVISED + ", " + SOUND +
				" or " + REQUIREMENT_CHANGE + "; a round repairs a test, reports a flagged test sound or reports " +
				"that a requirement must change");
		}
		if (test == null || problems.size() > before)
			return Optional.empty();
		return Optional.of(new TestResult(test.id(), outcome, reasons, Optional.ofNullable(proposedChange).
			orElse("")));
	}

	/**
	 * Returns a non-blank string property.
	 *
	 * @param output the session's output
	 * @param name   the property's name
	 * @return the property's value, or {@code null} if it is absent, not a string or blank
	 */
	private static String text(ObjectNode output, String name)
	{
		JsonNode value = output.get(name);
		if (value == null || !value.isString() || value.asString().isBlank())
			return null;
		return value.asString();
	}

	/**
	 * Adds a problem if a property that the result leaves out has a value.
	 *
	 * @param value    the property's value, or {@code null}
	 * @param location the property's location in the result file
	 * @param result   the result
	 * @param problems the problems found so far
	 */
	private static void requireNull(Object value, String location, String result, List<String> problems)
	{
		if (value != null && !(value instanceof JsonNode node && node.isNull()))
			problems.add(location + ": must be null when the result is " + result);
	}

	/**
	 * Replaces each examined test's item with its corrected one in the confirmed proposal file and validates the
	 * result with the corrected tests' files. The other prompt tests, including examined tests that are not corrected,
	 * stay as confirmed.
	 *
	 * @param corrected       the corrected item of each corrected test
	 * @param locations       the location of each corrected test's item in the result file, by the test's identifier
	 * @param section         a lint repair round's section for the whole proposal, whose dependents, removed scope
	 *                        conditions and fixtures the result also holds, or {@code null} if there is none
	 * @param project         the session's project
	 * @param authored        the directory that held the project's files, with each symbolic link intact, when the
	 *                        contract author ran, in which the declared referenced files are read
	 * @param draft           the session's draft directory
	 * @param observedSources the prompt sources that the harness reported loading when the contract author ran
	 * @param profiles        the profile evidence that the confirmed proposal was derived with
	 * @param salt            the salt that validates the corrected contract
	 * @param split           {@code true} to check each corrected test's expected outcomes in each part of the split
	 * @param problems        the problems found so far, which this method adds to
	 * @return the revised proposal with its assessment, or empty if it has a problem
	 */
	private Optional<Assessed> revised(Map<Examined, ObjectNode> corrected, Map<String, String> locations,
		ProposalRepair section, Path project, Path authored, Path draft, String observedSources,
		ProfileEvidence profiles, long salt, boolean split, List<String> problems)
	{
		ObjectNode spliced = proposalFile.deepCopy();
		ArrayNode items = (ArrayNode) spliced.get("tests");
		Map<String, String> itemLocations = new HashMap<>();
		Map<Path, ObjectNode> fixed = new HashMap<>(confirmed);
		if (section != null)
		{
			if (section.dependents() != null)
			{
				spliced.set("dependents", section.dependents().deepCopy());
				itemLocations.put("$.dependents", "$.proposal.dependents");
			}
			ArrayNode conditions = (ArrayNode) spliced.get("scope_conditions");
			List<Integer> removed = new ArrayList<>(section.removed().keySet());
			removed.sort(Comparator.reverseOrder());
			for (int position : removed)
				conditions.remove(position);
		}
		for (Map.Entry<Examined, ObjectNode> entry : corrected.entrySet())
		{
			Examined test = entry.getKey();
			String directoryText = PortablePaths.text(test.directory());
			int index = -1;
			for (int i = 0; i < items.size(); ++i)
			{
				if (items.get(i).path("directory").asString().equals(directoryText))
				{
					items.set(i, entry.getValue().deepCopy());
					index = i;
				}
			}
			if (index == -1)
				throw new AssertionError("The confirmed proposal file has no item for " + directoryText);
			itemLocations.put("$.tests[" + index + "]", locations.get(test.id()));
			fixed.remove(test.directory());
		}
		Map<String, List<TestCase>> earlier = new HashMap<>();
		for (Examined test : corrected.keySet())
		{
			ObjectNode completed = confirmed.get(test.directory());
			List<TestCase> committed = ProposalCheck.testCases(completed.path(ProposalSchema.COMMITTED_TEST_CASES));
			if (!committed.isEmpty())
				earlier.put(test.id(), committed);
		}
		if (section != null && !withFixtures(fixed, section.fixtures(), draft, problems))
			return Optional.empty();
		ProposalCheck.Assessment assessment = check.inspect(spliced, project, authored, draft, observedSources,
			profiles, salt, fixed, earlier);
		if (!assessment.problems().isEmpty())
		{
			for (String problem : assessment.problems())
				problems.add(relocated(problem, itemLocations));
			return Optional.empty();
		}

		DerivedProposal revised = assessment.proposal().orElseThrow();
		List<String> changes = new ArrayList<>();
		for (Examined test : corrected.keySet())
		{
			PromptTest after = revised.contract().findTest(test.id()).orElseThrow();
			changes.addAll(test.changes(after, locations.get(test.id()), kind, project, draft));
			if (split)
			{
				Split parts = revised.contract().split();
				int development = parts.outcomeCount(after, Part.DEVELOPMENT);
				int heldOut = parts.outcomeCount(after, Part.HELD_OUT);
				if (development < Proposal.MINIMUM_OUTCOMES || heldOut < Proposal.MINIMUM_OUTCOMES)
				{
					changes.add(test.valuesFile(project, draft) + ": the test has " + development + " distinct " +
						"expected outcomes in the development part and " + heldOut + " in the held-out part, but each " +
						"part needs at least " + Proposal.MINIMUM_OUTCOMES + "; write test cases with more expected " +
						"outcomes");
				}
			}
		}
		if (!changes.isEmpty())
		{
			problems.addAll(changes);
			return Optional.empty();
		}
		return Optional.of(new Assessed(revised, assessment));
	}

	/**
	 * Adds each disposable fixture to the workspace files of its test, when the round did not revise the test: the
	 * test keeps its completed form, whose assertion examples the session's draft directory lacks. A revised test's
	 * directory is read from the draft directory, which holds the fixture.
	 *
	 * @param fixed    the completed form of each test that the draft directory need not hold, by its directory, which
	 *                 this method updates
	 * @param fixtures the directory of the test of each fixture, by the fixture's path; both relative to the draft
	 *                 directory
	 * @param draft    the session's draft directory
	 * @param problems the problems found so far, which this method adds to
	 * @return {@code false} if a fixture is not a valid workspace file or the fixtures hold too many bytes
	 * @throws UncheckedIOException if a fixture cannot be read
	 */
	private static boolean withFixtures(Map<Path, ObjectNode> fixed, Map<Path, Path> fixtures, Path draft,
		List<String> problems)
	{
		boolean valid = true;
		Map<Path, ObjectNode> updated = new HashMap<>();
		// The session names the fixtures, so all of them share one bound on the content that is held
		WorkspaceReadBudget budget = new WorkspaceReadBudget();
		for (Map.Entry<Path, Path> entry : fixtures.entrySet())
		{
			Path fixture = entry.getKey();
			Path directory = entry.getValue();
			ObjectNode completed = fixed.get(directory);
			if (completed == null)
				continue;
			String path = PortablePaths.text(directory.resolve(PromptTestFiles.WORKSPACE).relativize(fixture));
			WorkspaceFile workspaceFile;
			try
			{
				workspaceFile = WorkspaceFile.copied(path, draft.resolve(fixture.toString()), PortablePaths.text(fixture),
					budget);
			}
			catch (IllegalArgumentException e)
			{
				problems.add(PortablePaths.text(fixture) + ": " + e.getMessage());
				valid = false;
				continue;
			}
			catch (WorkspaceLimitException e)
			{
				problems.add(e.getMessage());
				valid = false;
				continue;
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			ObjectNode test = updated.computeIfAbsent(directory, _ -> completed.deepCopy());
			ArrayNode workspaceFiles;
			if (test.get(ProposalSchema.RECORDED_WORKSPACE_FILES) instanceof ArrayNode existing)
				workspaceFiles = existing;
			else
				workspaceFiles = test.putArray(ProposalSchema.RECORDED_WORKSPACE_FILES);
			ObjectNode node = workspaceFiles.objectNode();
			ProposalSchema.write(workspaceFile, node);
			// The workspace files stay sorted by path, as reading the test's directory lists them
			int position = 0;
			while (position < workspaceFiles.size() &&
				workspaceFiles.get(position).path("path").asString().compareTo(workspaceFile.path()) < 0)
			{
				++position;
			}
			workspaceFiles.insert(position, node);
		}
		fixed.putAll(updated);
		return valid;
	}

	/**
	 * Returns a problem of the spliced proposal file with the location of a corrected item replaced by its location
	 * in the result file.
	 *
	 * @param problem   the problem
	 * @param locations the location of each corrected item in the result file, by its location in the spliced
	 *                  proposal file
	 * @return the problem
	 */
	private static String relocated(String problem, Map<String, String> locations)
	{
		for (Map.Entry<String, String> entry : locations.entrySet())
		{
			String location = entry.getKey();
			if (!problem.startsWith(location))
				continue;
			String rest = problem.substring(location.length());
			if (rest.isEmpty() || rest.startsWith(".") || rest.startsWith("[") || rest.startsWith(":"))
				return entry.getValue() + rest;
		}
		return problem;
	}

	/**
	 * A revised proposal with the assessment that produced it.
	 *
	 * @param proposal   the proposal
	 * @param assessment the assessment
	 */
	private record Assessed(DerivedProposal proposal, ProposalCheck.Assessment assessment)
	{
	}

	/**
	 * The files that a lint repair round may change: the directories of the tests that it revised, and the disposable
	 * fixtures that it added for the scope conditions that it removed.
	 *
	 * @param corrected the directories of the tests that the round revised, relative to the draft directory
	 * @param fixtures  the fixtures, relative to the draft directory
	 */
	record RoundFiles(List<Path> corrected, Set<Path> fixtures)
	{
		/**
		 * Creates the files that a round may change.
		 *
		 * @param corrected the directories of the tests that the round revised, relative to the draft directory
		 * @param fixtures  the fixtures, relative to the draft directory
		 * @throws NullPointerException if any of the arguments are null
		 */
		RoundFiles
		{
			corrected = List.copyOf(corrected);
			fixtures = Set.copyOf(fixtures);
		}
	}

	/**
	 * A lint repair round's valid section for the whole proposal.
	 *
	 * @param result     the round's result for the proposal
	 * @param reasons    the contract author's reasons
	 * @param dependents the corrected dependents, or {@code null} to keep them
	 * @param removed    the disposable fixtures that resolve each scope condition that the round removes, relative to
	 *                   the draft directory, by the condition's position in the proposal file's
	 *                   {@code scope_conditions}
	 * @param fixtures   the directory of the test of each disposable fixture that the round adds, by the fixture's
	 *                   path; both relative to the draft directory
	 */
	private record ProposalRepair(ProposalResult.Outcome result, String reasons, JsonNode dependents,
		Map<Integer, List<Path>> removed, Map<Path, Path> fixtures)
	{
	}

	/**
	 * What a corrected test must keep of an examined prompt test.
	 *
	 * @param id                    the test's identifier
	 * @param directory             the test's directory, relative to the draft directories
	 * @param requirementIds        the test's requirements
	 * @param absentTriggers        the test's absent triggers
	 * @param testCases             the test's confirmed test cases
	 * @param assertionRequirements the requirement that each of the test's assertions proves, by the assertion's
	 *                              identifier
	 */
	private record Examined(String id, Path directory, List<String> requirementIds, List<String> absentTriggers,
		List<TestCase> testCases, Map<String, String> assertionRequirements)
	{
		/**
		 * Returns what a corrected test must keep of a confirmed prompt test.
		 *
		 * @param node the test in the form that a completed proposal holds it
		 * @return the examined test
		 */
		static Examined of(ObjectNode node)
		{
			List<TestCase> testCases = new ArrayList<>();
			for (String name : List.of("committed_test_cases", "test_cases"))
			{
				for (JsonNode testCase : node.path(name))
				{
					testCases.add(new TestCase(TestValueJson.read(testCase.get("values")),
						testCase.get(TestCase.EXPECTED_OUTCOME).asString()));
				}
			}
			Map<String, String> assertionRequirements = new HashMap<>();
			for (JsonNode assertion : node.path("assertions"))
				assertionRequirements.put(assertion.path("id").asString(), assertion.path("requirement_id").asString());
			return new Examined(node.get("id").asString(),
				Path.of(node.get("draft").get("directory").asString()), strings(node.get("requirement_ids")),
				strings(node.get("absent_triggers")), List.copyOf(testCases), Map.copyOf(assertionRequirements));
		}

		/**
		 * Returns the problems of a corrected test that changes what a correction keeps.
		 *
		 * @param after    the corrected test
		 * @param location the corrected item's location in the result file
		 * @param kind     the kind of session
		 * @param project  the session's project
		 * @param draft    the session's draft directory
		 * @return the problems
		 */
		List<String> changes(PromptTest after, String location, Kind kind, Path project, Path draft)
		{
			List<String> changes = new ArrayList<>();
			if (!after.requirementIds().equals(requirementIds))
			{
				changes.add(location + ".requirement_ids: a correction keeps the requirements " + requirementIds +
					" that the user confirmed. A test that needs other requirements is a requirement_change result");
			}
			if (!after.absentTriggers().equals(absentTriggers))
			{
				changes.add(location + ".absent_triggers: a correction keeps the absent triggers " + absentTriggers +
					" that the user confirmed");
			}
			if (kind == Kind.TEST_REVISION)
			{
				for (TestCase testCase : after.testCases())
				{
					if (testCases.contains(testCase))
					{
						changes.add(valuesFile(project, draft) + ": the test case whose expected outcome is `" +
							testCase.expectedOutcome() + "` repeats a test case of the confirmed test; write new test " +
							"cases");
					}
				}
			}
			else
			{
				for (Assertion assertion : after.allAssertions())
				{
					String before = assertionRequirements.get(assertion.id());
					String now = after.requirementId(assertion.id());
					if (before != null && !before.equals(now))
					{
						changes.add(location + ".assertions: assertion `" + assertion.id() + "` proves requirement " +
							before + " in the contract, and a round keeps the requirement that each assertion " +
							"proves; it now proves " + now + ". A test whose assertions need other requirements is a " +
							"requirement_change result");
					}
				}
			}
			return changes;
		}

		/**
		 * Returns the location of the test's values file in a problem.
		 *
		 * @param project the session's project
		 * @param draft   the session's draft directory
		 * @return the values file, relative to the project
		 */
		String valuesFile(Path project, Path draft)
		{
			return PortablePaths.text(project.relativize(draft.resolve(directory))) + "/values.json";
		}
	}
}
