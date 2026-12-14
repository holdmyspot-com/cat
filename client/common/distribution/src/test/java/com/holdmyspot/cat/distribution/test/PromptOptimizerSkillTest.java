package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;

/**
 * Tests the guidance that the {@code prompt-optimizer} skill gives an agent for the commands it runs.
 */
public final class PromptOptimizerSkillTest
{
	/** Creates a test instance. */
	public PromptOptimizerSkillTest()
	{
	}

	/**
	 * Verifies that the skill tells an agent that passes a goal containing an apostrophe to write the apostrophe itself
	 * and never an escape sequence for it. A shell passes an escape such as {@code \x27} inside quotes unchanged, so
	 * {@code start} records the escape text as the goal, and a later {@code start} with the goal the user wrote is
	 * refused as naming a different goal.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void goalApostropheIsNotEscaped() throws IOException
	{
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			// The skill's source wraps lines, so phrases are matched across line breaks
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("Add `--goal <text>`");
		requireThat(start, "goalStep").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("If the user only asks to improve", start);
		requireThat(end, "goalStepEnd").isGreaterThan(start);
		String goalStep = body.substring(start, end);
		requireThat(goalStep, "goalStep").contains("apostrophe").contains("`\\x27`");
	}

	/**
	 * Verifies that the skill tells an agent that is to start a new campaign without the user's selection of
	 * evaluation harnesses to ask which harnesses the prompt should support, to offer the three choices, to end the
	 * turn while the question is pending, and to set up the request server and run {@code start} only after the
	 * user's choice, and to use an existing campaign's recorded selection instead of asking again.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void asksForOmittedHarnessSelection() throws IOException
	{
		// Requirement: R-L6
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			// The skill's source wraps lines, so phrases are matched across line breaks
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("## Evaluation harnesses");
		requireThat(start, "sectionStart").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("## Supported environments", start);
		requireThat(end, "sectionEnd").isGreaterThan(start);
		String section = body.substring(start, end);
		requireThat(section, "section").
			contains("For a new campaign, use the evaluation harnesses the user explicitly selected.").
			contains("For an existing campaign, use its recorded selection.").
			contains("If a new campaign still needs a selection, ask which harnesses the prompt should support.").
			contains("Codex only, Claude Code only, and both").
			contains("If the question is pending, end the turn.").
			contains("Proceed to request-server setup and `start` only after receiving the user's choice.");
		int question = body.indexOf("ask which harnesses the prompt should support");
		int server = body.indexOf("start the server once by its absolute path");
		requireThat(server, "serverSetup").isGreaterThan(question);
	}

	/**
	 * Verifies that the skill's shared instructions and each harness's {@code SKILL.md} tell an agent to run the
	 * launcher's commands by their current names and never by a former name, which the launcher refuses.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void namesOnlyCurrentCommands() throws IOException
	{
		// Requirement: R-I17
		List<URL> skills = new ArrayList<>(Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md")));
		List<URL> wrappers = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/SKILL.md"));
		requireThat(wrappers, "wrappers").size().isEqualTo(2);
		skills.addAll(wrappers);
		// A former name in a code span, as in `run` or `cancel <campaign>`, or after the launcher's name
		Pattern formerName = Pattern.compile("`(run|confirm|revise|choose|cancel)[`\\s]|" +
			"prompt-optimizer (run|confirm|revise|choose|cancel)\\b");
		StringBuilder instructions = new StringBuilder();
		for (URL skill : skills)
		{
			String text;
			try (InputStream in = skill.openStream())
			{
				text = new String(in.readAllBytes(), UTF_8);
			}
			Matcher matcher = formerName.matcher(text);
			if (matcher.find())
				throw new AssertionError(skill + " names a former command: " + matcher.group());
			instructions.append(text);
		}
		for (String command : List.of("start", "continue", "status", "approve", "request-changes", "decide", "stop"))
			requireThat(instructions.toString(), "instructions").contains("`" + command);
	}

	/**
	 * Verifies that the skill tells an agent to present choice labels with their descriptions, including recorded and
	 * observed values for a measurement-condition change pause, and never uses the retired identity labels.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void decideRelaysChoiceDescriptions() throws IOException
	{
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("4. **Decide.**");
		requireThat(start, "decideStart").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("5. **Busy.**", start);
		requireThat(end, "decideEnd").isGreaterThan(start);
		String decide = body.substring(start, end);
		requireThat(decide, "decide").
			contains("`label`").
			contains("`description`").
			contains("measurement-condition change").
			contains("recorded and observed values");
		String lower = body.toLowerCase(java.util.Locale.ROOT);
		requireThat(lower, "bodyLower").
			doesNotContain("new identity").
			doesNotContain("keep identity").
			doesNotContain("new_identity").
			doesNotContain("keep_identity");
	}

	/**
	 * Verifies that the skill tells an agent whose result names no proposal and continues through {@code start}, as
	 * before a lint repair round, to show the summary, which names the prompt test that the contract author is
	 * revising and why, to run the command that the result names, which starts the round, and to ask the user nothing
	 * until lint and the guard pilot end.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void relaysLintRepairNotice() throws IOException
	{
		// Requirement: R-I98
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("2. **Confirm the contract.**");
		requireThat(start, "confirmStart").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("3. **Run.**", start);
		requireThat(end, "confirmEnd").isGreaterThan(start);
		String confirm = body.substring(start, end);
		requireThat(confirm, "confirm").
			contains("When a result names no proposal and its `continuation` runs `start <target>`").
			contains("that command continues lint or the guard pilot").
			contains("before a lint repair round, which prompt test the contract author is revising and why").
			contains("then run `continuation.command` with the same tool timeout as `continue`").
			contains("Ask the user nothing for such a result: the proposal is shown once lint and the pilot end");
	}

	/**
	 * Verifies that the skill tells an agent to show each blocked edit of the proposal with its requirements, path,
	 * resolved target, limit and edit, to say that CAT cannot make it and that no answer makes its file editable, and
	 * to ask the user to make an edit that resolves a conflict outside CAT before it runs {@code request-changes}.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void presentsBlockedEditsOfTheProposal() throws IOException
	{
		// Requirement: R-I117
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("2. **Confirm the contract.**");
		requireThat(start, "confirmStart").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("3. **Run.**", start);
		requireThat(end, "confirmEnd").isGreaterThan(start);
		String confirm = body.substring(start, end);
		requireThat(confirm, "confirm").
			contains("When the proposal has a \"Blocked edits\" section with entries, show each blocked edit after the " +
				"proposal").
			contains("its requirements, `path`, resolved target, limit and edit").
			contains("that CAT cannot make the edit, that confirming does not make its file editable").
			contains("no answer of the user's makes a file outside the project editable").
			contains("the user chooses among confirming, stopping the campaign with `stop <campaign>` and making " +
				"the edit first").
			contains("a resolution that the proposal marks as an edit that CAT cannot make").
			contains("ask the user to make the edit outside CAT and to tell you when it is done").
			contains("with feedback that says the user made the edit").
			contains("Do not make the edit yourself").
			contains("confirming accepts that the campaign cannot repair those requirements through that file");
	}

	/**
	 * Verifies that the skill tells an agent that finds only refusal sentences in a "Blocked edits" section to relay
	 * those sentences, to say that confirmation is refused and that the user runs {@code request-changes} with
	 * feedback, and never to say that CAT cannot make an edit that the campaign can make.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void blockedEditsWithoutEntriesRelayRefusals() throws IOException
	{
		// Requirement: R-I117
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("2. **Confirm the contract.**");
		requireThat(start, "confirmStart").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("3. **Run.**", start);
		requireThat(end, "confirmEnd").isGreaterThan(start);
		String confirm = body.substring(start, end);
		requireThat(confirm, "confirm").
			contains("When the section has only refusal sentences and no entries, relay those sentences after the " +
				"proposal").
			contains("say that confirmation is refused").
			contains("tell the user to run `request-changes <campaign> <feedback>` with feedback").
			contains("Never say that CAT cannot make an edit that the campaign can make");
	}

	/**
	 * Verifies that the skill's run step tells an agent to run the command that the result's continuation names,
	 * which is {@code continue} for a confirmed campaign and {@code start} while the lint, guard pilot or proposal of
	 * the confirmation step is unfinished, and not to replace one with the other.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void runStepRunsNamedCommand() throws IOException
	{
		// Requirement: R-I98
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		String body;
		try (InputStream in = bodies.getFirst().openStream())
		{
			body = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
		int start = body.indexOf("3. **Run.**");
		requireThat(start, "runStart").isGreaterThanOrEqualTo(0);
		int end = body.indexOf("4. **Decide.**", start);
		requireThat(end, "runEnd").isGreaterThan(start);
		requireThat(body.substring(start, end), "run").
			contains("while the result's `continuation` names a command, run that command").
			contains("`continue <campaign>` for a confirmed campaign and `start <target>` while step 2's lint, guard " +
				"pilot or proposal is unfinished").
			contains("Do not replace one with the other.");
	}

	/**
	 * Verifies that the skill tells an agent that presents a proposal to begin its reply with the complete text of
	 * the proposal file, with nothing before it, and to end the same reply with the step's question, with nothing
	 * after it: the question that offers confirmation and the prompt certification scopes, or, when confirmation is
	 * unavailable, the question that asks only for feedback.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void proposalIsShownVerbatimBeforeQuestion() throws IOException
	{
		String confirm = step(firstUse(), "2. **Confirm the contract.**", "3. **Run.**");
		requireThat(confirm, "confirm").
			contains("begin the proposal reply with the file's text exactly as the file has it, from its first line " +
				"to its last").
			contains("The reply's first character is the file's first character").
			contains("write no introduction, summary, status update or comment before it").
			contains("end that same reply with the question that this step asks, as its last sentence: write nothing " +
				"after it").
			contains("finish the reply with this question: \"What feedback would you like CAT to incorporate, or " +
				"which prompt certification scope would you like to confirm?\"").
			contains("The feedback question when confirmation is unavailable is \"What feedback, if any, would you " +
				"like CAT to incorporate?\" Put it on its own final line");
	}

	/**
	 * Verifies that the skill tells an agent to take what it does after every command from the latest result's
	 * continuation: to show the fields that the continuation names, to run only the command that it names, and
	 * otherwise to ask, wait, resume the owner or report. The skill no longer selects a step from a status, from the
	 * absence of a proposal or from a summary's wording.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void followsContinuationOfLatestResult() throws IOException
	{
		String body = firstUse();
		String workflow = step(body, "## Workflow", "1. **Start.**");
		requireThat(workflow, "workflow").
			contains("After every command, do what the latest result's `continuation` says.").
			contains("Never choose the next command from `status`, `summary`, `message` or a result that you remember").
			contains("Show the user each field that `continuation.show` names, in that order").
			contains("`\"run\"`: run `continuation.command` with exactly its arguments").
			contains("In background mode, append `--background` and nothing else.").
			contains("`\"ask\"` with `decision` `\"contract_confirmation\"` or `\"contract_feedback\"`: " +
				"follow step 2.").
			contains("`\"ask\"` with `decision` `\"choice\"` or `\"direction\"`: follow step 4.").
			contains("`\"wait\"`: follow step 5.").
			contains("`\"resume_owner\"`: another session owns the campaign.").
			contains("Run no command that advances or changes the campaign from this session.").
			contains("`\"report\"`: follow step 6.");
		requireThat(body, "body").
			contains("continue the campaign without the user's answer only by the command that the result's " +
				"`continuation` names").
			doesNotContain("that its `status` selects").
			doesNotContain("the new result's `status`").
			doesNotContain("Follow its status").
			doesNotContain("has `status` `running` and no `proposal_file`").
			doesNotContain("While the summary says");
		requireThat(step(body, "5. **Busy.**", "6. **Report.**"), "busy").
			contains("When the `continuation` says to wait, another process is running the campaign.").
			contains("Run no command for the campaign except `status`, or `stop` when the user asks to stop it.");
		requireThat(step(body, "6. **Report.**", "To stop a campaign"), "report").
			contains("the campaign has reached an outcome and no command continues it");
	}

	/**
	 * Verifies that the skill tells an agent to tell a read of a campaign's state from a command that advanced the
	 * campaign by the continuation's {@code informational} field: the agent shows what an informational continuation
	 * names and runs its command only when the user asked to advance the campaign or the agent's own background
	 * command just ended, and otherwise stops.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void statusRequestDoesNotAdvance() throws IOException
	{
		String body = firstUse();
		requireThat(step(body, "## Workflow", "1. **Start.**"), "workflow").
			contains("A `continuation` whose `informational` is `true` comes from `status`, which only reads the " +
				"campaign").
			contains("is not an instruction to advance the campaign").
			contains("Run the command of an informational `\"run\"` only in two cases: the user asked to start, " +
				"continue or resume the campaign, in the request that made you call `status` or in a message after " +
				"its result; or you called `status` on the exit notice of a background command that you started for " +
				"the campaign.").
			contains("In every other case, such as a request for the campaign's state or progress, a resumed " +
				"session, or a recovery after a context reset or a compaction, show the named fields, tell the user " +
				"that the campaign continues when they ask, and stop: do not run `continuation.command`.").
			contains("nothing first, unless the `continuation` is informational");
		requireThat(body, "body").
			contains("To show a campaign's state without advancing it, run `status <campaign>` or `status <target>`, " +
				"which changes nothing, and stop after showing its fields");
	}

	/**
	 * Verifies that the skill tells an agent whose command is refused with the campaign's current decision, as a
	 * choice that the campaign no longer offers is, to show the refusal's message and to follow that decision instead
	 * of sending the choice again, to read the campaign's report from {@code status} because the decision holds none,
	 * and to stop after a refusal that shows no current decision.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void staleChoiceFollowsCurrentDecision() throws IOException
	{
		String body = firstUse();
		requireThat(step(body, "## Workflow", "1. **Start.**"), "workflow").
			contains("When that result holds `current`, `current` is the campaign's decision now: follow it as the " +
				"latest result").
			contains("`current` holds the `continuation` and the fields that it names, without the campaign's " +
				"`summary`: where a step tells you to show the `summary`, run `status <campaign>`, which changes " +
				"nothing, show the `summary` of its result and take nothing else from that result.").
			contains("A refusal for any other reason, such as a request server that does not run, holds no " +
				"`current`, because the campaign is still as the latest result described it: stop, unless this skill " +
				"explicitly says how to continue after that result.");
		requireThat(step(body, "4. **Decide.**", "5. **Busy.**"), "decide").
			contains("A choice is stale when the campaign no longer offers it.").
			contains("show the refusal's `message`, then follow `current` instead of sending the choice again").
			contains("After `decide` or `request-changes`, follow the new result's `continuation`.");
	}

	/**
	 * Verifies that the skill tells an agent that lost a campaign's latest result, such as after a compaction, to
	 * read the campaign's state with {@code status}, to treat its continuation as information that advances the
	 * campaign only when the user asks, and never to act on a result, a proposal or a question that it remembers.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void recoversFromStatusAfterContextLoss() throws IOException
	{
		String body = firstUse();
		String recovery = body.substring(body.indexOf("When the session that drove a campaign is gone"));
		requireThat(recovery, "recovery").
			contains("or this conversation no longer shows the campaign's latest result").
			contains("including after a context reset, a compaction, a crash or a killed session, run " +
				"`status <campaign>`, or `status <target>` when the campaign's identifier is lost, and follow its " +
				"`continuation`").
			contains("and follow its `continuation`, which is informational: show the fields that it names and run " +
				"its command only when the user asks to continue the campaign").
			contains("Do not act on a result, a proposal or a question that you remember: show a proposal only from " +
				"a `proposal_file` that a launcher result names after the loss.").
			contains("Never discard the campaign or start a new one for the same target merely because the earlier " +
				"session ended.");
	}

	/**
	 * Verifies that the skill tells an agent to take the question that ends a proposal reply from the result's
	 * decision: the confirmation question with the prompt certification scopes when confirmation is offered, and the
	 * feedback question, without an offer of confirmation, when it is unavailable.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void finalQuestionFollowsDecision() throws IOException
	{
		String confirm = step(firstUse(), "2. **Confirm the contract.**", "3. **Run.**");
		requireThat(confirm, "confirm").
			contains("The result's `continuation.decision` says which question ends the reply").
			contains("with `\"contract_confirmation\"`, confirmation is offered, so end with the prompt " +
				"certification scope choices and their question below").
			contains("with `\"contract_feedback\"`, confirmation is unavailable, so offer no confirmation and end " +
				"with the feedback question below");
	}

	/**
	 * Verifies that each harness's {@code SKILL.md} tells an agent whose background command ended to read the
	 * campaign's state and follow its continuation.
	 *
	 * @throws IOException if the skill cannot be read
	 */
	@Test
	public void wrappersFollowContinuationOnExitNotice() throws IOException
	{
		List<URL> wrappers = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/SKILL.md"));
		requireThat(wrappers, "wrappers").size().isEqualTo(2);
		for (URL wrapper : wrappers)
		{
			try (InputStream in = wrapper.openStream())
			{
				String text = new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
				requireThat(text, "text").withContext(wrapper, "wrapper").
					contains("On the exit notice call `status` and follow its `continuation`.");
			}
		}
	}

	/**
	 * Reads the skill's shared instructions with each run of whitespace replaced by one space, because the source
	 * wraps lines and a phrase may span a line break.
	 *
	 * @return the instructions
	 * @throws IOException if the skill cannot be read
	 */
	private static String firstUse() throws IOException
	{
		List<URL> bodies = Collections.list(PromptOptimizerSkillTest.class.getClassLoader().
			getResources("skills/prompt-optimizer/first-use.md"));
		requireThat(bodies, "bodies").size().isEqualTo(1);
		try (InputStream in = bodies.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}

	/**
	 * Returns one part of the skill's instructions.
	 *
	 * @param body  the instructions
	 * @param start the text that begins the part
	 * @param end   the text that follows the part
	 * @return the part, from {@code start} up to {@code end}
	 */
	private static String step(String body, String start, String end)
	{
		int startIndex = body.indexOf(start);
		requireThat(startIndex, "startIndex").withContext(start, "start").isGreaterThanOrEqualTo(0);
		int endIndex = body.indexOf(end, startIndex);
		requireThat(endIndex, "endIndex").withContext(end, "end").isGreaterThan(startIndex);
		return body.substring(startIndex, endIndex);
	}
}
