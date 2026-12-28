package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that the bundled rules carry the engineering decisions that were adopted from an external rule source after
 * comparison with every rule source, and that the routing indexes load each of them when its observable condition
 * arises.
 */
public final class AdoptedRulesTest
{
	/**
	 * The bundled top-level routing, relative to the class path.
	 */
	private static final String ROUTING = "rules/common/rule-routing.md";
	/**
	 * The bundled routing index for changes, relative to the class path.
	 */
	private static final String CHANGE_ROUTING = "rules/include/common/rule-routing/changes.md";
	/**
	 * The bundled routing index for tests, builds and evidence, relative to the class path.
	 */
	private static final String BUILD_ROUTING = "rules/include/common/rule-routing/tests-and-builds.md";
	/**
	 * The bundled routing index for text written for a reader, relative to the class path.
	 */
	private static final String WRITING_ROUTING = "rules/include/common/rule-routing/writing.md";
	/**
	 * The bundled routing index for code writing, relative to the class path.
	 */
	private static final String CODE_ROUTING = "rules/include/common/rule-routing/code.md";
	/**
	 * The bundled routing index for Java, relative to the class path.
	 */
	private static final String JAVA_ROUTING = "rules/common/java.md";

	/** Creates a test instance. */
	public AdoptedRulesTest()
	{
	}

	/**
	 * Verifies that a prevention that is itself wrong is analyzed separately from the operational failure it addressed.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void wrongPreventionAnalyzedSeparately() throws IOException
	{
		String name = "rules/include/common/failure-prevention.md";
		requireThat(bundled(name), name).
			contains("When a proposed prevention, rule revision, or prompt-file change is itself wrong in its owner, " +
				"scope, trigger, evidence, or remedy").
			contains("keep two causes distinct").
			contains("what allowed the prevention proposal to select the wrong owner, scope, trigger, evidence, or " +
				"remedy").
			contains("absent, ambiguous, routed too late, unverified, or not applied").
			contains("which existing artifact owns that change").
			contains("distinguish a verified cause from a hypothesis");
	}

	/**
	 * Verifies that a hosted build that is fragile runs with full diagnostics from its first attempt, that the GitHub
	 * specifics live with the GitHub Actions rule, and that the routing index loads the rule before such a build is
	 * started.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void fragileBuildKeepsDiagnostics() throws IOException
	{
		String name = "rules/include/common/fragile-hosted-builds.md";
		requireThat(bundled(name), name).
			contains("runs a test that is new or changed for a platform that the local build cannot run").
			contains("failed or flaked on that platform before").
			contains("with full diagnostics from its first attempt").
			contains("name the input that broke it").
			contains("complete, untrimmed stack traces").
			contains("Keep its reports as an artifact").
			contains("hosted provider's debug logging").
			contains("`ci-debugging/github-actions.md`").
			doesNotContain("CAT").
			doesNotContain("codex");
		String github = "rules/include/common/ci-debugging/github-actions.md";
		requireThat(bundled(github), github).
			contains("`gh run rerun <run> --failed --debug`").
			contains("`ACTIONS_STEP_DEBUG`").
			contains("`ACTIONS_RUNNER_DEBUG`");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).contains("lazy load `../fragile-hosted-builds.md`").
			contains("dispatching, pushing or rerunning a hosted build");
	}

	/**
	 * Verifies that applying a requirement across existing artifacts requires the complete requirement set, a candidate
	 * search derived from the generalized predicate and from derived representations, and completion evidence, and that
	 * the routing index loads the rule for such a request.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void sweepRequirementCovered() throws IOException
	{
		String name = "rules/include/common/requirement-coverage.md";
		requireThat(bundled(name), name).
			contains("derive the complete applicable requirement set before defining candidates").
			contains("Treat examples in a requirement as illustrations, not as an exhaustive candidate definition").
			contains("generalized predicate and artifact scope").
			contains("enumerate every representation that formats, encodes, prefixes, suffixes, or embeds").
			contains("inventory every value-bearing field before filtering candidates").
			contains("do not infer complete coverage from a reported example, recently edited files, or a " +
				"representative sample").
			contains("rerun every coverage check and the relevant quality gate").
			doesNotContain("CAT").
			doesNotContain("codex");
		String routing = bundled(CHANGE_ROUTING);
		requireThat(routing, CHANGE_ROUTING).contains("lazy load `../requirement-coverage.md`").
			contains("apply a convention, policy, standard, migration, or systematic correction across existing " +
				"artifacts");
	}

	/**
	 * Verifies that a script that starts a program for its caller keeps the program's environment equal to the caller's
	 * apart from its intended changes, and that the code routing index loads the rule when such a script is written.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void launcherKeepsCallerEnvironment() throws IOException
	{
		String name = "rules/include/common/launcher-environment.md";
		requireThat(bundled(name), name).
			contains("the program's environment equals the caller's environment except for the changes the script " +
				"exists to make").
			contains("never give an internal variable a name the caller may export").
			contains("reserved prefix").
			contains("never export an internal variable").
			contains("ends its setlocal scope before it starts the program").
			contains("keep each intended removal scoped").
			contains("exported by the caller with a value, with an empty value, and unset").
			contains("every form of the script that the project ships").
			doesNotContain("CAT");
		String routing = bundled(CODE_ROUTING);
		requireThat(routing, CODE_ROUTING).contains("lazy load `../launcher-environment.md`").
			contains("starts another program for its caller");
	}

	/**
	 * Verifies that input whose size is not bounded by the operation is processed with bounded working memory, without
	 * naming a language's API, and that the code routing index loads the rule when such input is read.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void unboundedInputUsesBoundedMemory() throws IOException
	{
		String name = "rules/include/common/bounded-input-memory.md";
		requireThat(bundled(name), name).
			contains("read one record or a bounded chunk, process it, and discard it before reading the next").
			contains("Consume a producer's output as it is produced").
			contains("Keep only aggregates, explicit look-behind, or state with a documented size bound").
			contains("external or spillable algorithm").
			contains("remains appropriate").
			doesNotContain("readAllLines").
			doesNotContain("Jackson");
		String routing = bundled(CODE_ROUTING);
		requireThat(routing, CODE_ROUTING).contains("lazy load `../bounded-input-memory.md`");
	}

	/**
	 * Verifies that output that another program consumes is a stable contract with a payload-only standard output,
	 * and that the code routing index loads the rule for such a command.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void consumedCommandOutputIsContract() throws IOException
	{
		String name = "rules/include/common/cli-output.md";
		requireThat(bundled(name), name).
			contains("Write only the documented payload to standard output and diagnostics to standard error").
			contains("field names, line endings, ordering, and error behavior deterministic").
			contains("separately assert standard output, standard error, and exit status").
			contains("verify the consumer's current documentation");
		String routing = bundled(CODE_ROUTING);
		requireThat(routing, CODE_ROUTING).contains("lazy load `../cli-output.md`");
	}

	/**
	 * Verifies that documentation states what an operation that discards state or needs a precondition does, shows
	 * one invocation per command mode, uses a short example for an unclear label, and lets an audience find every
	 * entry, update and exit action, with the writing routing index loading each rule.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void documentationStatesConsequences() throws IOException
	{
		String contracts = "rules/include/documentation/interface-contracts.md";
		requireThat(bundled(contracts), contracts).
			contains("document the condition that triggers it, the affected state, and the resulting state").
			contains("state the observable outcome when the condition is not met").
			contains("concrete invocation for each mode and state its effect");
		String documentation = "rules/include/documentation.md";
		requireThat(bundled(documentation), documentation).
			contains("use the shortest");
		String standalone = "rules/include/documentation/standalone-documents.md";
		requireThat(bundled(standalone), standalone).
			contains("find every entry, update, and exit or").
			contains("install, upgrade, and uninstall");
		requireThat(bundled(WRITING_ROUTING), WRITING_ROUTING).
			contains("lazy load `../../documentation/interface-contracts.md`").
			contains("lazy load `../../documentation/standalone-documents.md`");
	}

	/**
	 * Verifies that a date or time that an agent writes for a file, name, identifier, or log uses ISO 8601, including
	 * its basic format where a name cannot hold a colon, with the existing timezone route loading the rule.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void writtenTimesUseIso8601() throws IOException
	{
		String name = "rules/include/common/user-timezone.md";
		requireThat(bundled(name), name).
			contains("Write each such date and time in ISO 8601").
			contains("a calendar date as `2026-10-05` and a date-time as `2026-10-05T15:58:05Z`").
			contains("Where a name or identifier cannot hold `:`").
			contains("ISO 8601 basic format, such as `20261005T155805Z`").
			contains("keeps that format at that tool's boundary").
			contains("convert it to ISO 8601 before storing or showing it");
		String routing = bundled(WRITING_ROUTING);
		requireThat(routing, WRITING_ROUTING).contains("lazy load `../user-timezone.md`");
	}

	/**
	 * Verifies that the hidden-member routes state their condition by visibility: the Java rule matches a member that
	 * access or module rules keep from the code, and the code routing index matches an override of access control only
	 * when it reaches a non-public member.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void hiddenMemberRoutedByVisibility() throws IOException
	{
		requireThat(bundled(JAVA_ROUTING), JAVA_ROUTING).
			contains("that needs a member that Java's access or module rules keep from it, such as a private method " +
				"that a test checks, or that obtains a class or member by name");
		requireThat(bundled(CODE_ROUTING), CODE_ROUTING).
			contains("or overrides access control to reach a non-public member, lazy load `../reflection.md`");
	}

	/**
	 * Verifies that a test that checks the content of a resource owned by another named Java module reads it by path
	 * instead of through a resource lookup that the module's encapsulation hides, and that the Java routing index loads
	 * the rule for such a lookup.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void encapsulatedResourceReadByPath() throws IOException
	{
		String name = "rules/include/java/module-resources.md";
		requireThat(bundled(name), name).
			contains("does not open unconditionally").
			contains("`Class.getResourceAsStream`").
			contains("return `null`").
			contains("test in a different module than the main module it tests").
			contains("read the file by path from the owning module's resource source directory").
			doesNotContain("CAT");
		String routing = bundled(JAVA_ROUTING);
		requireThat(routing, JAVA_ROUTING).contains("lazy load `../include/java/module-resources.md`");
	}

	/**
	 * Verifies that a command that the user runs outside the session's tool shell sets only the environment values it
	 * needs, takes session values from the session, hands them off through a file, and is relied on only after its effect
	 * is confirmed at the session's paths, and that the routing index loads the rule for such a command.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void userRunCommandMatchesSession() throws IOException
	{
		String name = "rules/include/common/user-run-commands.md";
		requireThat(bundled(name), name).
			contains("Trace what the command reads").
			contains("Read the session's value of each listed variable from the session").
			contains("Do not use a remembered or assumed value").
			contains("Set `HOME`, with the session's value, only when").
			contains("Do not add the variable to the command: that presents a precaution as a requirement").
			contains("write the complete command to a file that shell can read").
			contains("check the effect at the session's paths").
			doesNotContain("/home/gili");
		String routing = bundled(WRITING_ROUTING);
		requireThat(routing, WRITING_ROUTING).contains("lazy load `../user-run-commands.md`");
	}

	/**
	 * Verifies that a request to simplify a rule, prompt, route or workflow reaches guidance that reduces what the
	 * reader receives before each decision, defers guidance behind an observable trigger, and does not treat a loaded
	 * route as irreducible.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void simplifyingReducesReaderGuidance() throws IOException
	{
		String parent = "rules/include/common/rule-organization.md";
		requireThat(bundled(parent), parent).
			contains("When a request asks to simplify, shorten or reduce a rule, prompt, route, or workflow, lazy load " +
				"`rule-organization/simplifying-guidance.md`");
		String name = "rules/include/common/rule-organization/simplifying-guidance.md";
		requireThat(bundled(name), name).
			contains("reduce the guidance its reader receives before each decision").
			contains("rather than as a request to shorten a report").
			contains("first reader decision and observable state that require it").
			contains("narrower, observable trigger or companion route").
			contains("one case that needs the deferred decision and one that does not").
			contains("merely because all of its files were selected together").
			contains("report the route as not yet analyzed").
			contains("[contract-design.md](../contract-design.md)").
			doesNotContain("/home/gili").
			doesNotContain(".cat/rules").
			doesNotContain("CAT");
	}

	/**
	 * Verifies that writing or changing code that logs or prints diagnostics reaches guidance that keeps sensitive values
	 * out of each entry.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void loggingKeepsSensitiveValuesOut() throws IOException
	{
		requireThat(bundled(CODE_ROUTING), CODE_ROUTING).
			contains("When writing or changing code that logs or prints a diagnostic, lazy load `../log-content.md`");
		String name = "rules/include/common/log-content.md";
		requireThat(bundled(name), name).
			contains("states the event and only the safe context needed to diagnose or correlate it").
			contains("Do not log credentials, tokens, secrets, private content, or other sensitive values").
			contains("use a safe identifier or redacted summary").
			doesNotContain("/home/gili").
			doesNotContain(".cat/rules").
			doesNotContain("CAT");
	}

	/**
	 * Verifies that a change tested on a hosted run goes to the platform with the most available runners, and then the
	 * fastest, unless the change is specific to a scarcer platform, that the limits are learned from queueing, that the
	 * acceptance gate keeps every platform it requires, that a slow target starts first only when the targets can run at
	 * the same time, and that the routing index loads the rule for such a run.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void testsRunOnPlatformWithMostRunners() throws IOException
	{
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("when a job of such a run that you started has failed while other jobs of it are queued or " +
				"running, lazy load `../expensive-verification-runs.md`");
		String name = "rules/include/common/expensive-verification-runs.md";
		requireThat(bundled(name), name).
			contains("differ in how many runners they allow at once or how long their jobs queue").
			contains("platform that has the most runners available, and among those the fastest").
			contains("as long as that platform can exercise the change").
			contains("only when the change is specific to it or its behavior is what is under test").
			contains("The acceptance run still runs on every platform that the acceptance gate requires").
			contains("a job that waited long to start while jobs on other platforms started at once").
			contains("start that target first or in parallel with the others only when it can run at the same time").
			contains("the round takes the sum of their times in any order").
			contains("start that target last in the acceptance run too");
	}

	/**
	 * Verifies that an agent leaves Git's author and committer identity to the user, reports a missing identity instead
	 * of inventing one, may copy the source repository's identity into a throwaway repository that a workflow creates,
	 * and that the Git routing index and the routing index's Git trigger load the rule when an identity is about to
	 * change or a commit fails for lack of one.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void gitIdentityStaysWithUser() throws IOException
	{
		String name = "rules/include/common/git-identity.md";
		requireThat(bundled(name), name).
			contains("Do not set, unset or override Git's `user.name` or `user.email` at any config level").
			contains("pass `--author`").
			contains("`GIT_AUTHOR_NAME`").
			contains("`GIT_COMMITTER_EMAIL`").
			contains("unless the user explicitly asks for that identity change").
			contains("misattributes the work").
			contains("When a commit fails because Git has no configured identity, stop").
			contains("and the command the user can run to supply it").
			contains("Do not invent a value").
			contains("a throwaway repository that the workflow itself creates").
			contains("the identity that Git resolves in the source repository, which the workflow copies into it").
			contains("documented fixture identity").
			contains("which the project documents for its test fixtures and the workflow documents for the " +
				"repositories it creates").
			contains("Test or fixture code that you write, which runs `git init` and sets an identity").
			contains("only in that throwaway repository's own configuration").
			contains("a clearly synthetic placeholder such as `Test User <test@example.invalid>`").
			contains("a clone that carries the user's work").
			doesNotContain("/home/gili").
			doesNotContain(".cat/rules").
			doesNotContain("CAT");
		String git = "rules/include/common/rule-routing/git.md";
		requireThat(bundled(git), git).
			contains("Before running a command that sets, unsets or overrides Git's author or committer identity, or " +
				"after a commit fails because Git has no configured identity, lazy load `../git-identity.md`.").
			contains("commit-identity and staging decision");
		requireThat(bundled(ROUTING), ROUTING).
			contains("setting Git's identity or writing commands that do, pushing or tagging: read " +
				"`../include/common/rule-routing/git.md`");
		String harnessRunners = "rules/include/common/harness-runners.md";
		requireThat(bundled(harnessRunners), harnessRunners).
			contains("as Git resolves `user.name` and `user.email` in the source project").
			contains("commits use `CAT fixture <cat-fixture@example.invalid>` for both values");
		String delegation = "rules/include/common/delegation.md";
		requireThat(bundled(delegation), delegation).
			contains("Set a clone's `user.name` and `user.email` to the source repository's before the delegate commits").
			contains("When the source repository resolves no identity, follow the missing-identity handling in " +
				"`git-identity.md`");
	}

	/**
	 * Verifies that a boolean or null-sentinel parameter that selects between behaviors is treated as a constrained
	 * domain choice, with the two exceptions that keep the boolean.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void behaviorSelectorNamesItsBehaviors() throws IOException
	{
		String name = "rules/include/class-design.md";
		requireThat(bundled(name), name).
			contains("Treat a boolean or null-sentinel parameter that selects between behaviors as such a choice when " +
				"call sites would show only a bare literal, such as `render(true)` or `find(null)`").
			contains("split it into two named operations when each behavior is a distinct operation").
			contains("otherwise accept a constrained type whose values name the behaviors").
			contains("A bare literal forces readers to open the declaration and lets callers swap adjacent flags " +
				"without a type error").
			contains("Keep the boolean when the language requires named arguments at the call site").
			contains("a genuine true/false domain fact, such as a setter for an enabled state").
			contains("rather than a behavior selector").
			contains("so a call site names the behavior it selects");
	}

	/**
	 * Verifies that the shortest-response guidance limits concision to the response text, so that it never reduces the
	 * investigation the answer depends on.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void concisionLeavesInvestigationIntact() throws IOException
	{
		String name = "rules/include/common/write-clearly/replies.md";
		requireThat(bundled(name), name).
			contains("Concision governs the response text only: it never reduces the files read, checks run, or depth " +
				"of cause analysis that the answer depends on").
			contains("because a shorter reply built on a shallower check trades correctness for length").
			contains("without reducing the investigation the answer depends on");
	}

	/**
	 * Reads a bundled rule and collapses its whitespace so that a line break does not split an expected phrase.
	 *
	 * @param name the rule's location on the class path
	 * @return the rule's text
	 * @throws IOException if the rule cannot be read
	 */
	private static String bundled(String name) throws IOException
	{
		List<URL> rules = Collections.list(AdoptedRulesTest.class.getClassLoader().getResources(name));
		requireThat(rules, name).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
