package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The rule reads that a declared sequence of actions requires, context by context. A scenario declares which conditions
 * hold at each action, so the result measures a declared path: it calls no model and shows nothing about what an agent
 * does. It is separate from the route recall that {@link RouteRecall} measures.
 *
 * @param contexts the continuous contexts, in the order that the steps start them
 * @param gaps     the gaps, in the order of the actions that they are about
 * @param unread   the routed rules that no action reads, sorted
 * @param unrouted the files under {@code include/}, area indexes excepted, that no chain of recognized routes reaches,
 *                 sorted
 * @param report   the readable form
 */
record RouteSimulation(List<Context> contexts, List<Gap> gaps, List<String> unread, List<String> unrouted,
	String report)
{
	/**
	 * What every report states about what the simulation leaves out.
	 */
	private static final String LIMITS = """
		Limits:
		\tA read is one that the declared path requires; no model is called, so nothing shows that an agent makes it.
		\tA condition holds when the scenario says so; route conditions and path patterns are not evaluated.
		\tA text routes a rule when load, loading, read, follow or apply precedes its path in the same sentence and
		\tparagraph, without do not, never, without or not directly before it. A mention of that form counts as a route,
		\tas in "the limits that apply to `x`". Routes that skills and agent definitions name are not read.
		\tBytes are the UTF-8 size of a source file without frontmatter and comments, not of the delivered text, and
		\tleave out the rules that a context holds from its start.
		\tA resumption step assumes that the resumed context still holds what it read; no harness resumption was
		\tobserved.
		""";

	/**
	 * Creates a result.
	 *
	 * @param contexts the continuous contexts, in the order that the steps start them
	 * @param gaps     the gaps, in the order of the actions that they are about
	 * @param unread   the routed rules that no action reads, sorted
	 * @param unrouted the files under {@code include/}, area indexes excepted, that no chain of recognized routes
	 *                 reaches, sorted
	 * @param report   the readable form
	 * @throws NullPointerException if any argument is null
	 */
	RouteSimulation
	{
		contexts = List.copyOf(contexts);
		gaps = List.copyOf(gaps);
		unread = List.copyOf(unread);
		unrouted = List.copyOf(unrouted);
		requireThat(report, "report").isNotNull();
	}

	/**
	 * One step of a declared sequence.
	 */
	sealed interface Step permits Action, Compaction, Resumption, Change
	{
	}

	/**
	 * An action. A recipient that acts for the first time, such as a fresh child, starts with an empty context.
	 *
	 * @param recipient the agent that acts
	 * @param name      the action's name, which gaps and the report give
	 * @param kinds     the kinds of next action, whose indexes the recipient reads
	 * @param needs     the rules whose condition holds, in the order that the action needs them
	 * @param forbidden the rules that the action must not read
	 * @param unsettled the rules whose condition the declared path does not settle
	 */
	record Action(String recipient, String name, List<String> kinds, List<String> needs, Set<String> forbidden,
		Set<String> unsettled) implements Step
	{
		/**
		 * Creates an action.
		 *
		 * @param recipient the agent that acts
		 * @param name      the action's name, which gaps and the report give
		 * @param kinds     the kinds of next action, whose indexes the recipient reads
		 * @param needs     the rules whose condition holds, in the order that the action needs them
		 * @param forbidden the rules that the action must not read
		 * @param unsettled the rules whose condition the declared path does not settle
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code recipient} or {@code name} are blank, or {@code needs} holds a rule
		 *                                  that the action forbids or leaves unsettled
		 */
		Action
		{
			requireThat(recipient, "recipient").isNotBlank();
			requireThat(name, "name").isNotBlank();
			kinds = List.copyOf(kinds);
			needs = List.copyOf(needs);
			forbidden = Set.copyOf(forbidden);
			unsettled = Set.copyOf(unsettled);
			requireThat(needs, "needs").doesNotContainAny(forbidden, "forbidden").
				doesNotContainAny(unsettled, "unsettled");
		}
	}

	/**
	 * A compaction, after which the recipient's context holds none of what it read.
	 *
	 * @param recipient the agent whose context is compacted
	 */
	record Compaction(String recipient) implements Step
	{
		/**
		 * Creates a compaction.
		 *
		 * @param recipient the agent whose context is compacted
		 * @throws NullPointerException     if {@code recipient} is null
		 * @throws IllegalArgumentException if {@code recipient} is blank
		 */
		Compaction
		{
			requireThat(recipient, "recipient").isNotBlank();
		}
	}

	/**
	 * An interruption of the recipient's work that it resumes in the same context, which holds what it held before.
	 *
	 * @param recipient the agent that resumes
	 */
	record Resumption(String recipient) implements Step
	{
		/**
		 * Creates a resumption.
		 *
		 * @param recipient the agent that resumes
		 * @throws NullPointerException     if {@code recipient} is null
		 * @throws IllegalArgumentException if {@code recipient} is blank
		 */
		Resumption
		{
			requireThat(recipient, "recipient").isNotBlank();
		}
	}

	/**
	 * A change of a rule file, after which a context that holds its earlier text no longer holds the rule.
	 *
	 * @param file the rule file
	 * @param body its new text
	 */
	record Change(String file, String body) implements Step
	{
		/**
		 * Creates a change.
		 *
		 * @param file the rule file
		 * @param body its new text
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code file} is blank
		 */
		Change
		{
			requireThat(file, "file").isNotBlank();
			requireThat(body, "body").isNotNull();
		}
	}

	/**
	 * A rule file that an action reads or reuses.
	 *
	 * @param rule  the rule file
	 * @param bytes the UTF-8 size of its text
	 */
	record Read(String rule, int bytes)
	{
		/**
		 * Creates a read.
		 *
		 * @param rule  the rule file
		 * @param bytes the UTF-8 size of its text
		 * @throws NullPointerException     if {@code rule} is null
		 * @throws IllegalArgumentException if {@code rule} is blank or {@code bytes} is negative
		 */
		Read
		{
			requireThat(rule, "rule").isNotBlank();
			requireThat(bytes, "bytes").isNotNegative();
		}
	}

	/**
	 * The result of an action.
	 *
	 * @param action          the action's name
	 * @param reads           the reads that the action adds, in order
	 * @param reused          the required rules that the context held before the action
	 * @param repeats         the action's avoidable repeats: its requirements of a rule whose current text the context
	 *                        already held
	 * @param excluded        the reachable rules that the action does not need and the context does not hold, sorted
	 * @param cumulativeBytes the bytes that the context has read up to and including this action
	 * @param cumulativeCalls the reads that the context has made up to and including this action
	 */
	record Turn(String action, List<Read> reads, List<Read> reused, int repeats, List<String> excluded,
		int cumulativeBytes, int cumulativeCalls)
	{
		/**
		 * Creates the result of an action.
		 *
		 * @param action          the action's name
		 * @param reads           the reads that the action adds, in order
		 * @param reused          the required rules that the context held before the action
		 * @param repeats         the action's avoidable repeats: its requirements of a rule whose current text the context
		 *                        already held
		 * @param excluded        the reachable rules that the action does not need and the context does not hold, sorted
		 * @param cumulativeBytes the bytes that the context has read up to and including this action
		 * @param cumulativeCalls the reads that the context has made up to and including this action
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code action} is blank or a count or total is negative
		 */
		Turn
		{
			requireThat(action, "action").isNotBlank();
			reads = List.copyOf(reads);
			reused = List.copyOf(reused);
			requireThat(repeats, "repeats").isNotNegative();
			excluded = List.copyOf(excluded);
			requireThat(cumulativeBytes, "cumulativeBytes").isNotNegative();
			requireThat(cumulativeCalls, "cumulativeCalls").isNotNegative();
		}

		/**
		 * Returns the bytes that the action adds.
		 *
		 * @return the bytes
		 */
		int bytes()
		{
			return reads.stream().mapToInt(Read::bytes).sum();
		}
	}

	/**
	 * A continuous context: what one recipient holds from its start or a compaction until the next compaction.
	 *
	 * @param recipient   the agent
	 * @param compactions the recipient's compactions before this context
	 * @param turns       its actions, in order
	 */
	record Context(String recipient, int compactions, List<Turn> turns)
	{
		/**
		 * Creates a context.
		 *
		 * @param recipient   the agent
		 * @param compactions the recipient's compactions before this context
		 * @param turns       its actions, in order
		 * @throws NullPointerException     if {@code recipient} or {@code turns} are null
		 * @throws IllegalArgumentException if {@code recipient} is blank or {@code compactions} is negative
		 */
		Context
		{
			requireThat(recipient, "recipient").isNotBlank();
			requireThat(compactions, "compactions").isNotNegative();
			turns = List.copyOf(turns);
		}

		/**
		 * Returns the bytes that the context reads.
		 *
		 * @return the bytes
		 */
		int bytes()
		{
			return turns.stream().mapToInt(Turn::bytes).sum();
		}

		/**
		 * Returns the reads that the context makes.
		 *
		 * @return the number of reads
		 */
		int calls()
		{
			return turns.stream().mapToInt(turn -> turn.reads().size()).sum();
		}

		/**
		 * Returns the context's avoidable repeats: the requirements of a rule whose current text it already held.
		 *
		 * @return the number of avoidable repeats
		 */
		int repeats()
		{
			return turns.stream().mapToInt(Turn::repeats).sum();
		}
	}

	/**
	 * What a gap says about a rule.
	 */
	enum GapType
	{
		/**
		 * The action needs the rule, and neither it nor a later action of its context reads the rule.
		 */
		MISSING_ROUTE,
		/**
		 * The action needs the rule, and only a later action of its context reads it.
		 */
		LATE_READ,
		/**
		 * The action reads the rule although it must not.
		 */
		FORBIDDEN_READ,
		/**
		 * The declared path does not settle whether the rule's condition holds.
		 */
		UNSETTLED_CONDITION
	}

	/**
	 * A gap.
	 *
	 * @param type   what the gap says about the rule
	 * @param action the action's name
	 * @param rule   the rule file
	 */
	record Gap(GapType type, String action, String rule)
	{
		/**
		 * Creates a gap.
		 *
		 * @param type   what the gap says about the rule
		 * @param action the action's name
		 * @param rule   the rule file
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code action} or {@code rule} are blank
		 */
		Gap
		{
			requireThat(type, "type").isNotNull();
			requireThat(action, "action").isNotBlank();
			requireThat(rule, "rule").isNotBlank();
		}
	}

	/**
	 * Simulates a declared sequence.
	 *
	 * @param graph the rule files
	 * @param steps the steps, in order
	 * @return the reads
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the references among the rule files are broken or form a cycle, before or
	 *                                  after a change, or a step names a kind or rule file that does not exist
	 */
	static RouteSimulation run(RuleReadGraph graph, List<Step> steps)
	{
		requireThat(graph, "graph").isNotNull();
		requireThat(steps, "steps").isNotNull();
		Walk walk = new Walk(graph);
		for (Step step : steps)
		{
			switch (step)
			{
				case Action action -> walk.act(action);
				case Compaction(String recipient) -> walk.compact(recipient);
				case Resumption _ ->
				{
					// The resumed context keeps what it held, so the walk's state stays as it is
				}
				case Change(String file, String body) -> walk.change(file, body);
			}
		}
		return walk.result();
	}

	/**
	 * Returns the readable form of a result.
	 *
	 * @param contexts the continuous contexts
	 * @param gaps     the gaps
	 * @param unread   the routed rules that no action reads
	 * @param unrouted the files under {@code include/} that no chain of recognized routes reaches
	 * @return the report
	 */
	private static String format(List<Context> contexts, List<Gap> gaps, List<String> unread, List<String> unrouted)
	{
		StringBuilder result = new StringBuilder(4096);
		result.append("""
			Declared route simulation (not the route-recall score)
			An avoidable repeat is a requirement of a rule whose text the context already holds, which a reader that read \
			every requirement would read again.
			""");
		for (Context context : contexts)
		{
			result.append("Context ").append(context.recipient()).append(", compactions before it: ").
				append(context.compactions()).append(", bytes: ").append(context.bytes()).append(", reads: ").
				append(context.calls()).append(", avoidable repeats: ").append(context.repeats()).append('\n');
			for (Turn turn : context.turns())
			{
				result.append("\tAction ").append(turn.action()).append(", bytes: ").append(turn.bytes()).
					append(", reads: ").append(turn.reads().size()).append(", held rules reused: ").
					append(turn.reused().size()).append(", avoidable repeats: ").append(turn.repeats()).
					append(", reachable rules excluded: ").append(turn.excluded().size()).append('\n');
				for (Read read : turn.reads())
					result.append("\t\t").append(read.bytes()).append(' ').append(read.rule()).append('\n');
			}
		}
		result.append("Gaps: ").append(gaps.size()).append('\n');
		for (Gap gap : gaps)
		{
			result.append('\t').append(gap.type()).append(" at ").append(gap.action()).append(": ").append(gap.rule()).
				append('\n');
		}
		result.append("Routed rules that no action reads: ").append(unread.size()).append('\n');
		for (String rule : unread)
			result.append('\t').append(rule).append('\n');
		result.append("include/ rules that no chain of recognized routes reaches: ").append(unrouted.size()).append('\n');
		for (String rule : unrouted)
			result.append('\t').append(rule).append('\n');
		return result.append(LIMITS).toString();
	}

	/**
	 * The state of a simulation between its steps.
	 */
	private static final class Walk
	{
		/**
		 * The rule files as the changes so far left them.
		 */
		private RuleReadGraph graph;
		/**
		 * The context of each recipient that has acted since its last compaction.
		 */
		private final Map<String, Memory> current = new LinkedHashMap<>();
		/**
		 * Every context, in the order that the steps start them.
		 */
		private final List<Memory> memories = new ArrayList<>();
		/**
		 * The number of compactions of each recipient.
		 */
		private final Map<String, Integer> compactions = new LinkedHashMap<>();
		private final List<Gap> gaps = new ArrayList<>();

		/**
		 * Starts a simulation.
		 *
		 * @param graph the rule files
		 * @throws IllegalArgumentException if the references among the rule files are broken or form a cycle
		 */
		private Walk(RuleReadGraph graph)
		{
			verify(graph);
			this.graph = graph;
		}

		/**
		 * Refuses rule files whose references are broken or form a cycle, since no order of reads is then defined.
		 *
		 * @param graph the rule files
		 * @throws IllegalArgumentException if there is a problem
		 */
		private static void verify(RuleReadGraph graph)
		{
			List<String> problems = graph.problems();
			if (!problems.isEmpty())
				throw new IllegalArgumentException("Cannot simulate these rule files:\n" + String.join("\n", problems));
		}

		/**
		 * Reads what an action requires.
		 *
		 * @param action the action
		 */
		private void act(Action action)
		{
			graph.requireRuleFiles(action.forbidden());
			graph.requireRuleFiles(action.unsettled());

			Memory memory = current.computeIfAbsent(action.recipient(), this::start);
			Reads reads = new Reads(memory);
			for (String kind : action.kinds())
			{
				for (String index : graph.indexes(kind))
					reads.require(index);
			}

			List<String> pending = new ArrayList<>(action.needs());
			String next = findReachable(memory, pending);
			while (next != null)
			{
				reads.require(next);
				pending.remove(next);
				next = findReachable(memory, pending);
			}

			resolveLateReads(memory);
			recordGaps(memory, action, pending, reads.added);

			Set<String> excluded = reachable(memory);
			action.needs().forEach(excluded::remove);
			excluded.removeAll(action.unsettled());
			excluded.removeAll(memory.held.keySet());
			memory.bytes += reads.added.stream().mapToInt(Read::bytes).sum();
			memory.calls += reads.added.size();
			memory.turns.add(new Turn(action.name(), reads.added, reads.reused, reads.repeats, List.copyOf(excluded),
				memory.bytes, memory.calls));
		}

		/**
		 * Starts an empty context for a recipient.
		 *
		 * @param recipient the agent
		 * @return the context
		 */
		private Memory start(String recipient)
		{
			Memory result = new Memory(recipient, compactions.getOrDefault(recipient, 0));
			memories.add(result);
			return result;
		}

		/**
		 * Finds the first needed rule that a context holds or can reach.
		 *
		 * @param memory the context
		 * @param needs  the needed rules, in order
		 * @return {@code null} if the context reaches none of them
		 */
		private String findReachable(Memory memory, List<String> needs)
		{
			Set<String> reachable = reachable(memory);
			for (String rule : needs)
			{
				if (graph.isHeldFromStart(rule) || reachable.contains(rule) || memory.held.containsKey(rule))
					return rule;
			}
			return null;
		}

		/**
		 * Returns the rules that a context's routes name: those routed at its start and by every file that it holds.
		 *
		 * @param memory the context
		 * @return a new set of the rules, sorted
		 */
		private Set<String> reachable(Memory memory)
		{
			Set<String> result = graph.routedAtStart();
			for (String file : memory.held.keySet())
				result.addAll(graph.routedBy(file));
			return result;
		}

		/**
		 * Turns each missing route of a context whose rule the context now holds into a late read.
		 *
		 * @param memory the context
		 */
		private void resolveLateReads(Memory memory)
		{
			memory.unmet.entrySet().removeIf(unmet ->
			{
				if (!memory.held.containsKey(unmet.getKey()))
					return false;
				for (int position : unmet.getValue())
					gaps.set(position, new Gap(GapType.LATE_READ, gaps.get(position).action(), unmet.getKey()));
				return true;
			});
		}

		/**
		 * Records an action's gaps.
		 *
		 * @param memory    the context
		 * @param action    the action
		 * @param unreached the needed rules that the context cannot reach
		 * @param added     the action's reads
		 */
		private void recordGaps(Memory memory, Action action, List<String> unreached, List<Read> added)
		{
			for (String rule : unreached)
			{
				memory.unmet.computeIfAbsent(rule, _ -> new ArrayList<>()).add(gaps.size());
				gaps.add(new Gap(GapType.MISSING_ROUTE, action.name(), rule));
			}
			for (String rule : new TreeSet<>(action.unsettled()))
			{
				if (!memory.held.containsKey(rule))
					gaps.add(new Gap(GapType.UNSETTLED_CONDITION, action.name(), rule));
			}
			for (Read read : added)
			{
				if (action.forbidden().contains(read.rule()))
					gaps.add(new Gap(GapType.FORBIDDEN_READ, action.name(), read.rule()));
			}
		}

		/**
		 * Ends a recipient's context.
		 *
		 * @param recipient the agent
		 */
		private void compact(String recipient)
		{
			current.remove(recipient);
			compactions.merge(recipient, 1, Integer::sum);
		}

		/**
		 * Changes a rule file.
		 *
		 * @param file the rule file
		 * @param body its new text
		 */
		private void change(String file, String body)
		{
			RuleReadGraph changed = graph.with(file, body);
			verify(changed);
			graph = changed;
		}

		/**
		 * Returns the simulation's result.
		 *
		 * @return the result
		 */
		private RouteSimulation result()
		{
			List<Context> contexts = memories.stream().
				map(memory -> new Context(memory.recipient, memory.compactions, memory.turns)).toList();
			Set<String> routed = graph.routed();
			for (Memory memory : memories)
				routed.removeAll(memory.held.keySet());
			List<String> unread = List.copyOf(routed);
			List<String> unrouted = graph.unrouted();
			return new RouteSimulation(contexts, gaps, unread, unrouted, format(contexts, gaps, unread, unrouted));
		}

		/**
		 * The reads of one action.
		 */
		private final class Reads
		{
			private final Memory memory;
			/**
			 * The rules that the action reads, in order.
			 */
			private final List<Read> added = new ArrayList<>();
			/**
			 * The rules that the action requires and the context held before it.
			 */
			private final List<Read> reused = new ArrayList<>();
			/**
			 * The action's avoidable repeats so far.
			 */
			private int repeats;

			/**
			 * Starts an action's reads.
			 *
			 * @param memory the recipient's context
			 */
			private Reads(Memory memory)
			{
				this.memory = memory;
			}

			/**
			 * Reads a rule file after its prerequisites, unless the context holds its current text. A rule that every
			 * context holds from its start needs no read.
			 *
			 * @param file the rule file
			 */
			private void require(String file)
			{
				if (graph.isHeldFromStart(file))
					return;
				for (String prerequisite : graph.prerequisites(file))
					require(prerequisite);
				String body = graph.body(file);
				Read read = new Read(file, body.getBytes(UTF_8).length);
				String heldText = memory.held.put(file, body);
				if (!body.equals(heldText))
				{
					added.add(read);
					return;
				}
				repeats += 1;
				if (!(added.contains(read) || reused.contains(read)))
					reused.add(read);
			}
		}
	}

	/**
	 * What one context holds and has done.
	 */
	private static final class Memory
	{
		private final String recipient;
		private final int compactions;
		/**
		 * The text of each rule file that the context has read, as it read it.
		 */
		private final Map<String, String> held = new LinkedHashMap<>();
		/**
		 * The positions in the gap list of the missing routes of each rule that the context has not read.
		 */
		private final Map<String, List<Integer>> unmet = new LinkedHashMap<>();
		private final List<Turn> turns = new ArrayList<>();
		/**
		 * The bytes of the context's reads so far.
		 */
		private int bytes;
		/**
		 * The number of the context's reads so far.
		 */
		private int calls;

		/**
		 * Starts an empty context.
		 *
		 * @param recipient   the agent
		 * @param compactions the recipient's compactions before this context
		 */
		private Memory(String recipient, int compactions)
		{
			this.recipient = recipient;
			this.compactions = compactions;
		}
	}
}
