package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryLabel;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.proposal.ContractTools;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTestInit;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.report.PromptCertificationStatus;
import com.holdmyspot.cat.common.optimizer.report.ChoiceItem;
import com.holdmyspot.cat.common.optimizer.report.Continuation;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRefusedException;
import com.holdmyspot.cat.common.runner.HarnessSandbox;
import com.holdmyspot.cat.common.runner.WorktreeRequest;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.secrets.CommandsSecrets;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Parses the arguments of the {@code prompt-optimizer} launcher and dispatches the command to the {@link Core}.
 * <p>
 * Every outcome is one JSON object on the output stream, apart from the report of a contract tool, which a contract
 * author session reads as text. The exit codes are 0 for a result, 1 for a refusal or a failure, and 2 for invalid
 * input.
 * <p>
 * On a platform where the harness that runs the campaign's trials cannot sandbox them, every command that starts or
 * continues a campaign is refused before it reaches the core, so it changes nothing; {@code status} and
 * {@code stop} still run.
 * <p>
 * A former command name, such as {@code run} for {@code continue}, is refused as invalid input with a message that
 * names the command that replaced it, before the core is called; it is never an alias.
 */
public final class Commands
{
	static
	{
		CommandsSecrets.setCommandsAccess((commands, result) ->
		{
			requireThat(commands, "commands").isNotNull();
			requireThat(result, "result").isNotNull();
			return commands.render(result);
		});
	}

	/**
	 * The identifier that {@code decide} accepted for {@link Choice#ACCEPT_WITHOUT_PROMPT_CERTIFICATION} before the
	 * choice was renamed.
	 */
	private static final String EARLIER_ACCEPT_WITHOUT = "accept_without_certification";
	static final String MAX_CONCURRENCY = "--max-concurrency";
	private static final String GOAL = "--goal";
	private static final String EXTRA_PERMISSIONS = ExtraPermissions.OPTION;
	private static final String HARNESS = "--harness";
	/**
	 * The option of {@code contract init} that names a workspace link.
	 */
	private static final String LINK = "--link";
	/**
	 * The arguments of {@code start}.
	 */
	private static final String START_FORM = "<target> [%s <text>] [%s <1..%d>] [%s <file>] [%s <harness>]...".
		formatted(GOAL, MAX_CONCURRENCY, Campaign.MAXIMUM_CEILING, EXTRA_PERMISSIONS, HARNESS);
	/**
	 * The arguments of {@code contract workspace}.
	 */
	private static final String WORKSPACE_FORM = "<context file> <test directory> <test case number> <output directory>";
	/**
	 * The arguments of {@code contract init}.
	 */
	private static final String INIT_FORM = "<context file> <test directory> [--link <workspace path> <target>]...";
	/**
	 * The form of the arguments of {@code approve}.
	 */
	private static final String APPROVE_FORM = "<campaign> <proposal ID> [<scope>]";
	/**
	 * The command that replaced each former command name. An agent or skill that learned a former name is refused and
	 * told what to run instead.
	 */
	private static final Map<String, Replacement> FORMER_NAMES = Map.of(
		"run", new Replacement("continue", "<campaign>"),
		"confirm", new Replacement("approve", APPROVE_FORM),
		"revise", new Replacement("request-changes", "<campaign> <feedback>"),
		"choose", new Replacement("decide", "<campaign> <choice>"),
		"cancel", new Replacement("stop", "<campaign>"));

	/**
	 * The usage text.
	 */
	public static final String USAGE = """
		usage: prompt-optimizer <command> ...
		  start %s [--background]
		  continue <campaign> [--background]
		  status <campaign | target>
		  approve <campaign> <proposal ID> [<%s>]
		  request-changes <campaign> <feedback> [--background]
		  decide <campaign> <choice> [--attempt N | --review-point N] [--background]
		  stop <campaign>
		  contract check <context file>
		  contract init %s
		  contract workspace %s

		start prompts/example.md uses the current harness for a new campaign and the recorded harnesses on resume.
		start prompts/example.md %s selects each named evaluation harness.
		On resume, an explicit selection must match the recorded harnesses.""".formatted(START_FORM, scopeIds(),
		INIT_FORM, WORKSPACE_FORM, evaluationHarnessOptions());
	private final Core core;
	private final JsonMapper json;
	private final ZoneId zone;
	private final HarnessSandbox trialSandbox;
	private final OwnerSandbox ownerSandbox;
	private final Platform platform;

	/**
	 * Creates the commands.
	 *
	 * @param core         what the commands call
	 * @param json         the mapper that renders the output
	 * @param zone         the user's time zone, in which the human summary shows times
	 * @param trialSandbox decides whether the harness of the campaign's trials sandboxes them on {@code platform}
	 * @param ownerSandbox says why the session that runs the commands cannot start trials
	 * @param platform     the platform that runs the commands
	 * @throws NullPointerException if any argument is null
	 */
	public Commands(Core core, JsonMapper json, ZoneId zone, HarnessSandbox trialSandbox, OwnerSandbox ownerSandbox,
		Platform platform)
	{
		requireThat(core, "core").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(zone, "zone").isNotNull();
		requireThat(trialSandbox, "trialSandbox").isNotNull();
		requireThat(ownerSandbox, "ownerSandbox").isNotNull();
		requireThat(platform, "platform").isNotNull();
		this.core = core;
		this.json = json;
		this.zone = zone;
		this.trialSandbox = trialSandbox;
		this.ownerSandbox = ownerSandbox;
		this.platform = platform;
	}

	/**
	 * Validates the arguments of a command. This is the only place that arguments are validated.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return the command
	 * @throws NullPointerException if {@code args} is null
	 * @throws InvalidCommandException if the arguments are not a well-formed command, or name a former command
	 */
	public Command parse(List<String> args)
	{
		return parseArguments(args);
	}

	/**
	 * Validates the arguments of a command. A former command name is refused before its arguments are read.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return the command
	 * @throws NullPointerException    if {@code args} is null
	 * @throws InvalidCommandException if the arguments are not a well-formed command, or name a former command
	 */
	private static Command parseArguments(List<String> args)
	{
		requireThat(args, "args").isNotNull();
		if (args.isEmpty())
			throw new InvalidCommandException("Missing command.");
		String name = args.getFirst();
		Replacement replacement = FORMER_NAMES.get(name);
		if (replacement != null)
		{
			throw new InvalidCommandException(name + " is now " + replacement.command() + ": prompt-optimizer " +
				replacement.command() + " " + replacement.arguments());
		}
		if (args.size() > 1 && args.getLast().equals("--background"))
		{
			if (!List.of("start", "continue", "request-changes", "decide").contains(name) ||
				args.stream().filter("--background"::equals).count() != 1)
			{
				throw new InvalidCommandException(
					"--background is accepted once by start, continue, request-changes and decide.");
			}
			List<String> foreground = new ArrayList<>(args);
			foreground.remove("--background");
			return new Command.Background(parseArguments(foreground));
		}
		List<String> rest = args.subList(1, args.size());
		return switch (name)
		{
			case "start" -> start(rest);
			case "continue" ->
			{
				expect(name, rest, 1, "<campaign>");
				yield new Command.Continue(campaign(rest.getFirst()));
			}
			case "status" ->
			{
				expect(name, rest, 1, "<campaign | target>");
				yield new Command.Status(subject(rest.getFirst()));
			}
			case "approve" -> approve(rest);
			case "stop" ->
			{
				expect(name, rest, 1, "<campaign>");
				yield new Command.Stop(campaign(rest.getFirst()));
			}
			case "request-changes" ->
			{
				expect(name, rest, 2, "<campaign> <feedback>");
				String feedback = rest.get(1);
				if (feedback.isBlank())
					throw new InvalidCommandException("request-changes: the feedback is blank.");
				yield new Command.RequestChanges(campaign(rest.getFirst()), feedback);
			}
			case "decide" -> decide(rest);
			case "contract" -> contract(rest);
			default -> throw new InvalidCommandException("Unknown command: " + name);
		};
	}

	/**
	 * Parses {@code start}, whose options may appear in any order. Each evaluation harness may be named once. All
	 * other options may appear at most once. The ceiling defaults to 8, and the goal and extra permissions to none.
	 *
	 * @param rest the arguments after the command's name
	 * @return the command
	 * @throws InvalidCommandException if the arguments are not well-formed
	 */
	private static Command start(List<String> rest)
	{
		if (rest.isEmpty())
			throw new InvalidCommandException("start: expected " + START_FORM);
		Path target = target("start", rest.getFirst());
		Map<String, String> options = new HashMap<>();
		Set<Harness> evaluationHarnesses = EnumSet.noneOf(Harness.class);
		for (int i = 1; i < rest.size(); i += 2)
		{
			String option = rest.get(i);
			if (!option.equals(GOAL) && !option.equals(MAX_CONCURRENCY) && !option.equals(EXTRA_PERMISSIONS) &&
				!option.equals(HARNESS))
			{
				throw new InvalidCommandException("start: expected " + START_FORM + "; unknown option '" + option + "'.");
			}
			if (i + 1 == rest.size())
				throw new InvalidCommandException("start: " + option + " needs a value; expected " + START_FORM);

			String value = rest.get(i + 1);
			if (option.equals(HARNESS))
			{
				Harness harness = Harness.fromCommandName(value).orElseThrow(() ->
					new InvalidCommandException("Unknown evaluation harness '" + value + "'."));
				if (!evaluationHarnesses.add(harness))
					throw new InvalidCommandException("Repeated evaluation harness '" + value + "'.");
			}
			else if (options.putIfAbsent(option, value) != null)
			{
				throw new InvalidCommandException("start: expected " + START_FORM + "; " + option +
					" may appear only once.");
			}
		}

		int ceiling = ceiling(options.get(MAX_CONCURRENCY));
		String goal = options.get(GOAL);
		if (goal != null && goal.isBlank())
			throw new InvalidCommandException("start: the " + GOAL + " text is blank.");
		Path extraPermissions = null;
		String extraPermissionsText = options.get(EXTRA_PERMISSIONS);
		if (extraPermissionsText != null)
			extraPermissions = path("start", "the " + EXTRA_PERMISSIONS + " file", extraPermissionsText);
		return new Command.Start(target, ceiling, goal, extraPermissions, evaluationHarnesses);
	}

	/**
	 * Parses the value of {@value #MAX_CONCURRENCY}, which is the most sessions that a command runs at once.
	 *
	 * @param text the option's value, or {@code null} if the option was not given
	 * @return the number of sessions, which is {@value Campaign#DEFAULT_CEILING} if {@code text} is null
	 * @throws InvalidCommandException if {@code text} is not an integer in 1 through {@value Campaign#MAXIMUM_CEILING}
	 */
	static int ceiling(String text)
	{
		if (text == null)
			return Campaign.DEFAULT_CEILING;
		try
		{
			int ceiling = Integer.parseInt(text);
			requireThat(ceiling, "ceiling").isBetween(1, true, Campaign.MAXIMUM_CEILING, true);
			return ceiling;
		}
		catch (IllegalArgumentException _)
		{
			throw new InvalidCommandException(MAX_CONCURRENCY + " must be an integer in 1.." + Campaign.MAXIMUM_CEILING +
				", got '" + text + "'");
		}
	}

	/**
	 * Returns the evaluation options for selecting every supported harness in the usage example.
	 *
	 * @return one option and its canonical name per harness, separated by spaces
	 */
	private static String evaluationHarnessOptions()
	{
		StringJoiner options = new StringJoiner(" ");
		for (Harness harness : Harness.values())
			options.add(HARNESS + " " + harness.commandName());
		return options.toString();
	}

	/**
	 * Parses {@code approve}, whose prompt certification scope is the weakest cell only unless the user chose another.
	 *
	 * @param rest the arguments after the command's name
	 * @return the command
	 * @throws InvalidCommandException if the arguments are not well-formed or name an unknown prompt certification scope
	 */
	private static Command approve(List<String> rest)
	{
		if (rest.size() != 2)
			expect("approve", rest, 3, APPROVE_FORM);
		String campaign = campaign(rest.getFirst());
		String proposalId = rest.get(1);
		if (!Proposal.isId(proposalId))
		{
			throw new InvalidCommandException("approve: '" + proposalId + "' is not a proposal ID; pass the ID on the " +
				"first line of the proposal that the user reviewed.");
		}
		if (rest.size() == 2)
			return new Command.Approve(campaign, proposalId, PromptCertificationScope.WEAKEST_CELL);

		PromptCertificationScope scope = PromptCertificationScope.fromId(rest.get(2)).orElseThrow(() ->
			new InvalidCommandException("approve: unknown prompt certification scope '" + rest.get(2) + "'; choose " +
				PromptCertificationScope.choices() + "."));
		return new Command.Approve(campaign, proposalId, scope);
	}

	/**
	 * Parses {@code decide}.
	 *
	 * @param rest the arguments after the command's name
	 * @return the command
	 * @throws InvalidCommandException if the arguments are not well-formed
	 */
	private static Command decide(List<String> rest)
	{
		if (rest.size() < 2)
		{
			throw new InvalidCommandException("decide: expected <campaign> <choice> " +
				"[--attempt N | --review-point N]");
		}
		String campaign = campaign(rest.getFirst());
		String answer = rest.get(1);
		if (answer.startsWith("resolution_"))
		{
			expect("decide", rest, 2, "<campaign> resolution_<n>");
			return new Command.ResolveConflict(campaign, positive("resolution", answer.substring(11)));
		}
		Choice choice = choice(rest.get(1));
		int attempt = 0;
		int reviewPoint = 0;
		List<String> options = rest.subList(2, rest.size());
		if (!options.isEmpty())
		{
			if (options.size() != 2)
				throw new InvalidCommandException("decide: expected one option with one value, got " + options);
			switch (options.get(0))
			{
				case "--attempt" -> attempt = positive(options.get(0), options.get(1));
				case "--review-point" -> reviewPoint = positive(options.get(0), options.get(1));
				default -> throw new InvalidCommandException("decide: unknown option " + options.get(0));
			}
		}
		if (choice == Choice.KEEP_IMPROVEMENT && attempt == 0)
			throw new InvalidCommandException("decide " + id(Choice.KEEP_IMPROVEMENT) + " requires --attempt N.");
		if (choice != Choice.KEEP_IMPROVEMENT && attempt != 0)
			throw new InvalidCommandException("--attempt is valid only for " + id(Choice.KEEP_IMPROVEMENT) + ".");
		if (choice == Choice.MORE_EVIDENCE && reviewPoint == 0)
			throw new InvalidCommandException("decide " + id(Choice.MORE_EVIDENCE) + " requires --review-point N.");
		if (choice != Choice.MORE_EVIDENCE && reviewPoint != 0)
			throw new InvalidCommandException("--review-point is valid only for " + id(Choice.MORE_EVIDENCE) + ".");
		return new Command.Decide(campaign, choice, attempt, reviewPoint);
	}

	/**
	 * Parses a contract tool: {@code contract check}, {@code contract init} or {@code contract workspace}.
	 *
	 * @param rest the arguments after the command's name
	 * @return the command
	 * @throws InvalidCommandException if the arguments are not well-formed
	 */
	private static Command contract(List<String> rest)
	{
		String form = "check <context file> | init " + INIT_FORM + " | workspace " + WORKSPACE_FORM;
		if (rest.isEmpty())
			throw new InvalidCommandException("contract: expected " + form);
		List<String> arguments = rest.subList(1, rest.size());
		return switch (rest.getFirst())
		{
			case "check" ->
			{
				expect("contract check", arguments, 1, "<context file>");
				yield new Command.ContractCheck(path("contract check", "the context file", arguments.getFirst()));
			}
			case "init" -> contractInit(arguments);
			case "workspace" ->
			{
				String command = "contract workspace";
				expect(command, arguments, 4, WORKSPACE_FORM);
				yield new Command.ContractWorkspace(path(command, "the context file", arguments.get(0)),
					path(command, "the test directory", arguments.get(1)),
					positive("The test case number", arguments.get(2)),
					path(command, "the output directory", arguments.get(3)));
			}
			default -> throw new InvalidCommandException("contract: expected " + form + "; unknown tool '" +
				rest.getFirst() + "'.");
		};
	}

	/**
	 * Parses the arguments of {@code contract init}: the context file, the test directory and any number of
	 * {@code --link <workspace path> <target>} groups.
	 *
	 * @param arguments the arguments after {@code contract init}
	 * @return the command
	 * @throws InvalidCommandException if the arguments are not well-formed
	 */
	private static Command contractInit(List<String> arguments)
	{
		String command = "contract init";
		if (arguments.size() < 2)
		{
			throw new InvalidCommandException(command + ": expected " + INIT_FORM + ", got " + arguments.size() +
				" argument(s).");
		}
		List<PromptTestInit.Link> links = new ArrayList<>();
		int index = 2;
		while (index < arguments.size())
		{
			String option = arguments.get(index);
			if (!option.equals(LINK))
				throw new InvalidCommandException(command + ": expected " + INIT_FORM + "; unexpected '" + option + "'.");
			if (index + 2 >= arguments.size())
			{
				throw new InvalidCommandException(command + ": " + LINK + " takes a workspace path and a target: " +
					INIT_FORM + ".");
			}
			links.add(new PromptTestInit.Link(path(command, "the link's workspace path", arguments.get(index + 1)),
				path(command, "the link's target", arguments.get(index + 2))));
			index += 3;
		}
		return new Command.ContractInit(path(command, "the context file", arguments.get(0)),
			path(command, "the test directory", arguments.get(1)), links);
	}

	/**
	 * Checks the number of arguments.
	 *
	 * @param name the command's name
	 * @param rest the arguments after the command's name
	 * @param count the required number of arguments
	 * @param form the form of the arguments, for the message
	 * @throws InvalidCommandException if the number differs
	 */
	private static void expect(String name, List<String> rest, int count, String form)
	{
		if (rest.size() != count)
			throw new InvalidCommandException(name + ": expected " + form + ", got " + rest.size() + " argument(s).");
	}

	/**
	 * Validates a campaign identifier.
	 *
	 * @param value the argument
	 * @return the identifier
	 * @throws InvalidCommandException if the argument cannot be an identifier
	 */
	private static String campaign(String value)
	{
		if (!isCampaignId(value))
			throw new InvalidCommandException("Invalid campaign identifier: '" + value + "'");
		return value;
	}

	/**
	 * Indicates whether a value is a well-formed campaign identifier.
	 *
	 * @param value the value
	 * @return {@code true} if the value has the form of a campaign identifier
	 * @throws NullPointerException if {@code value} is null
	 */
	static boolean isCampaignId(String value)
	{
		return WorktreeRequest.isCampaignId(value);
	}

	/**
	 * Validates the subject of {@code status}: a campaign identifier or a target.
	 *
	 * @param value the argument
	 * @return the argument
	 * @throws InvalidCommandException if the argument is neither a campaign identifier nor a path
	 */
	private static String subject(String value)
	{
		if (!isCampaignId(value))
			target("status", value);
		return value;
	}

	/**
	 * Validates a target.
	 *
	 * @param command the command's name, which prefixes the message of a rejected argument
	 * @param value the argument
	 * @return the target
	 * @throws InvalidCommandException if the argument is not a path
	 */
	private static Path target(String command, String value)
	{
		return path(command, "the target", value);
	}

	/**
	 * Validates a path argument.
	 *
	 * @param command the command's name, which prefixes the message of a rejected argument
	 * @param name    what the argument names, such as {@code the target}
	 * @param value   the argument
	 * @return the path
	 * @throws InvalidCommandException if the argument is not a path
	 */
	private static Path path(String command, String name, String value)
	{
		if (value.isBlank())
			throw new InvalidCommandException(command + ": " + name + " is blank.");
		try
		{
			return Path.of(value);
		}
		catch (InvalidPathException e)
		{
			throw new InvalidCommandException(command + ": " + name + " is not a path: " + e.getMessage());
		}
	}

	/**
	 * Parses a choice. The identifier that the choice had before its rename is accepted as well.
	 *
	 * @param value the argument
	 * @return the choice
	 * @throws InvalidCommandException if no choice has this identifier
	 */
	private static Choice choice(String value)
	{
		String current;
		if (value.equals(EARLIER_ACCEPT_WITHOUT))
			current = id(Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION);
		else
			current = value;
		for (Choice choice : Choice.values())
			if (choice != Choice.RESOLUTION && id(choice).equals(current))
				return choice;
		throw new InvalidCommandException("Unknown choice: '" + value + "'");
	}

	/**
	 * Returns the identifier that {@code decide} accepts for a choice.
	 *
	 * @param choice the choice
	 * @return the identifier, such as {@code keep_improvement}
	 */
	private static String id(Choice choice)
	{
		return new ChoiceItem(choice, 0, false, 0).id();
	}

	/**
	 * Lists the prompt certification scopes that {@code approve} accepts, for the usage text.
	 *
	 * @return the scope identifiers separated by {@code " | "}, such as {@code weakest_cell | latest_versions}
	 */
	private static String scopeIds()
	{
		StringJoiner ids = new StringJoiner(" | ");
		for (PromptCertificationScope scope : PromptCertificationScope.values())
			ids.add(scope.id());
		return ids.toString();
	}

	/**
	 * Parses a positive integer.
	 *
	 * @param option the option's name
	 * @param value the argument
	 * @return the number
	 * @throws InvalidCommandException if the argument is not a positive integer
	 */
	private static int positive(String option, String value)
	{
		try
		{
			int number = Integer.parseInt(value);
			if (number > 0)
				return number;
		}
		catch (NumberFormatException _)
		{
			// Reported below
		}
		throw new InvalidCommandException(option + " must be a positive integer, got '" + value + "'");
	}

	/**
	 * Indicates whether arguments name a command that may start sessions.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return {@code false} if the arguments are invalid, or name a command that starts no session
	 * @throws NullPointerException if {@code args} is null
	 */
	public boolean startsSessions(List<String> args)
	{
		return mayStartSessions(args);
	}

	/**
	 * Indicates whether arguments name a command that may start sessions, without a scope.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return {@code false} if the arguments are invalid, or name a command that starts no session
	 * @throws NullPointerException if {@code args} is null
	 */
	static boolean mayStartSessions(List<String> args)
	{
		return sessionStartingCommand(args).isPresent();
	}

	/**
	 * Parses the session-starting command for the launch preflight.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return the parsed command, or empty for invalid input and commands that cannot start sessions
	 * @throws NullPointerException if {@code args} is null
	 */
	static Optional<Command> sessionStartingCommand(List<String> args)
	{
		requireThat(args, "args").isNotNull();
		if (isHelpRequest(args) || isContractTool(args))
			return Optional.empty();
		try
		{
			Command command = parseArguments(args);
			if (canStartTrial(command))
				return Optional.of(command);
		}
		catch (InvalidCommandException _)
		{
			// The command runner reports invalid arguments.
		}
		return Optional.empty();
	}

	/**
	 * Runs a command and prints its JSON result.
	 *
	 * @param args the arguments, starting with the command's name
	 * @param out where the JSON goes
	 * @return the exit code
	 * @throws NullPointerException if any argument is null
	 */
	public int execute(List<String> args, PrintStream out)
	{
		requireThat(args, "args").isNotNull();
		requireThat(out, "out").isNotNull();
		if (isHelpRequest(args))
		{
			out.println(statusMessage(json, "help", USAGE));
			return 0;
		}
		if (isContractTool(args))
			return executeContractTool(json, args, out);
		Command command;
		try
		{
			command = parse(args);
		}
		catch (InvalidCommandException e)
		{
			out.println(statusMessage(json, "invalid_input", e.getMessage() + "\n" + USAGE));
			return 2;
		}
		try
		{
			ObjectNode result = node(dispatch(command));
			// `status` only reads the campaign, so its caller did not ask to advance it: the host agent must be able to
			// tell what the campaign permits from what the command it ran asks it to do next
			if (command instanceof Command.Status)
				((ObjectNode) result.get("continuation")).put("informational", true);
			out.println(json.writeValueAsString(result));
			return 0;
		}
		catch (CommandRefusedException e)
		{
			ObjectNode refusal = statusNode(json, "refused", e.getMessage());
			if (e.reason() != null)
				refusal.put("reason", e.reason().name().toLowerCase(Locale.ROOT));
			if (e.current() != null)
				refusal.set("current", currentDecision(e.current()));
			out.println(json.writeValueAsString(refusal));
			return 1;
		}
		catch (WorktreeRefusedException e)
		{
			// Nothing serves the optimization worktree's registration, as nothing serves a refused launch
			out.println(statusMessage(json, "refused", e.getMessage()));
			return 2;
		}
		catch (IOException e)
		{
			out.println(statusMessage(json, "error", e.getClass().getSimpleName() + ": " + e.getMessage()));
			return 1;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			out.println(statusMessage(json, "error", "Interrupted."));
			return 1;
		}
	}

	/**
	 * Indicates whether arguments run a contract tool, which needs no campaign and no harness.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return {@code true} if the command is {@code contract}
	 * @throws NullPointerException if {@code args} is null
	 */
	public static boolean isContractTool(List<String> args)
	{
		requireThat(args, "args").isNotNull();
		return !args.isEmpty() && args.getFirst().equals("contract");
	}

	/**
	 * Runs a contract tool and prints its report as text for the contract author session that runs it.
	 *
	 * @param json the JSON mapper that reads the session's files
	 * @param args the arguments, starting with {@code contract}
	 * @param out  receives the report
	 * @return 0 if the tool found no problem, 1 if it found one or failed, or 2 for invalid input
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the arguments do not start with {@code contract}
	 */
	public static int executeContractTool(JsonMapper json, List<String> args, PrintStream out)
	{
		requireThat(json, "json").isNotNull();
		requireThat(out, "out").isNotNull();
		requireThat(isContractTool(args), "isContractTool(args)").isTrue();
		Command.ContractTool tool;
		try
		{
			tool = (Command.ContractTool) parseArguments(args);
		}
		catch (InvalidCommandException e)
		{
			out.println(e.getMessage() + "\n" + USAGE);
			return 2;
		}
		ContractTools tools = new ContractTools(json);
		try
		{
			return switch (tool)
			{
				case Command.ContractCheck check -> tools.check(check.context(), out);
				case Command.ContractInit init -> tools.init(init.context(), init.testDirectory(), init.links(), out);
				case Command.ContractWorkspace workspace -> tools.workspace(workspace.context(),
					workspace.testDirectory(), workspace.testCase(), workspace.output(), out);
			};
		}
		catch (IOException e)
		{
			out.println("The contract tool failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
			return 1;
		}
	}

	/**
	 * Calls the core.
	 *
	 * @param command the command
	 * @return the core's result
	 * @throws CommandRefusedException if the command can start a trial and the session that runs the command has no
	 *                                 sandbox, or the harness that runs the campaign's trials cannot sandbox them on
	 *                                 the platform, or if the core refuses the command
	 * @throws IOException             if the core fails, or the session's sandbox cannot be determined
	 * @throws InterruptedException    if the thread is interrupted
	 */
	private CommandResult dispatch(Command command) throws CommandRefusedException, IOException, InterruptedException
	{
		core.validate(command);
		if (canStartTrial(command))
		{
			// The platform's refusal needs no request, so it comes first
			Optional<String> refusal = trialSandbox.refusal(platform);
			if (refusal.isEmpty())
				refusal = ownerSandbox.refusal();
			if (refusal.isPresent())
				throw new CommandRefusedException(refusal.get());
		}
		return switch (command)
		{
			case Command.Background background -> core.background(() -> dispatch(background.command()));
			case Command.Start start -> core.start(start.target(), start.ceiling(), start.goal(), start.extraPermissions(),
				start.evaluationHarnesses());
			case Command.Continue continued -> core.continueCampaign(continued.campaign());
			case Command.Status status -> core.status(status.subject());
			case Command.Approve approve -> core.approve(approve.campaign(), approve.proposalId(), approve.scope());
			case Command.RequestChanges request -> core.requestChanges(request.campaign(), request.feedback());
			case Command.Decide decide ->
				core.decide(decide.campaign(), decide.choice(), decide.attempt(), decide.reviewPoint());
			case Command.ResolveConflict resolve -> core.resolveConflict(resolve.campaign(), resolve.resolution());
			case Command.Stop stop -> core.stop(stop.campaign());
			case Command.ContractTool _ -> throw new AssertionError("A contract tool does not reach the core");
		};
	}

	/**
	 * Indicates whether a command starts or continues a campaign, which can start a trial.
	 *
	 * @param command the command
	 * @return {@code false} for {@code status} and {@code stop}, which start no trial; otherwise {@code true}
	 */
	private static boolean canStartTrial(Command command)
	{
		return switch (command)
		{
			case Command.Background background -> canStartTrial(background.command());
			case Command.Status _, Command.Stop _ -> false;
			case Command.Start _, Command.Continue _, Command.Approve _, Command.RequestChanges _, Command.Decide _,
				Command.ResolveConflict _ -> true;
			case Command.ContractTool _ -> throw new AssertionError("A contract tool does not reach the core");
		};
	}

	/**
	 * Renders a result.
	 *
	 * @param result the result
	 * @return the JSON text
	 */
	String render(CommandResult result)
	{
		return json.writeValueAsString(node(result));
	}

	/**
	 * Returns what a campaign permits now, as a refusal shows it: the campaign's {@code status}, identifier and
	 * {@code continuation}, and the fields that the continuation tells the host agent to show, apart from the
	 * {@code summary}. The summary is the campaign's whole report, which {@code status} returns to a caller that
	 * needs it, so the continuation that the refusal shows names only the fields that the refusal holds.
	 *
	 * @param current the campaign's status
	 * @return the JSON object
	 */
	private ObjectNode currentDecision(CommandResult current)
	{
		ObjectNode status = node(current);
		ObjectNode decision = json.createObjectNode();
		for (String field : List.of("status", "campaign"))
			decision.set(field, status.path(field));
		ObjectNode continuation = ((ObjectNode) status.get("continuation")).deepCopy();
		ArrayNode show = continuation.putArray("show");
		for (JsonNode field : status.path("continuation").path("show"))
		{
			String name = field.asString();
			if (name.equals("summary"))
				continue;
			decision.set(name, status.path(name));
			show.add(name);
		}
		decision.set("continuation", continuation);
		return decision;
	}

	/**
	 * Returns a result's JSON object.
	 *
	 * @param result the result
	 * @return the JSON object
	 */
	private ObjectNode node(CommandResult result)
	{
		if (result.backgroundResult() != null)
		{
			ObjectNode saved = result.backgroundResult().deepCopy();
			saved.put("summary", result.summary(zone));
			if (!result.notices().isEmpty() && !saved.path("proposal_file").isNull())
			{
				String message = saved.path("message").asString("");
				if (!message.isEmpty())
					message += "\n";
				saved.put("message", message + String.join("\n", result.notices()));
			}
			// The driver's last response says what follows its work, unless the caller may not continue the campaign now
			if (result.status() != null)
			{
				Continuation current = result.status().continuation();
				if (!saved.has("continuation") || current.operation() == Continuation.Operation.WAIT ||
					current.operation() == Continuation.Operation.RESUME_OWNER)
				{
					putContinuation(saved, current);
				}
			}
			return saved;
		}
		ObjectNode root;
		Continuation continuation;
		if (result.status() == null)
		{
			root = promptCertification(result.promptCertification());
			root.putNull("harness");
			continuation = Continuation.REPORT;
		}
		else
		{
			root = result.status().toJson(json);
			root.put("harness", result.harness().commandName());
			continuation = result.status().continuation();
		}
		root.put("summary", result.summary(zone));
		if (result.proposalFile() == null)
			root.putNull("proposal_file");
		else
			root.put("proposal_file", result.proposalFile().toAbsolutePath().toString());
		if (result.delivery() == null)
			root.putNull("delivery_result");
		else
			root.set("delivery_result", DeliveryJson.of(result.delivery(), json));
		if (result.message() == null)
			root.putNull("message");
		else
			root.put("message", result.message());
		putContinuation(root, continuation);
		return root;
	}

	/**
	 * Sets a result's {@code continuation}: the operation that the host agent may do next, the command that it runs
	 * or the decision that it asks the user for, and under {@code show} the names of the result's fields that it shows
	 * the user, in the order in which it shows them. A field that holds nothing to show is not named.
	 * <p>
	 * Its {@code informational} is {@code false}: the continuation is what the command that returns it asks the host
	 * agent to do next. Only the result of {@code status}, which did not act on the campaign, reports {@code true}.
	 *
	 * @param root the result's JSON object, which holds the fields to show
	 * @param continuation what the host agent may do next
	 */
	private void putContinuation(ObjectNode root, Continuation continuation)
	{
		List<String> fields = switch (continuation.operation())
		{
			case RUN, WAIT, RESUME_OWNER -> List.of("summary", "message");
			case REPORT -> List.of("summary", "delivery_result", "choices", "message");
			case ASK -> switch (continuation.decision())
			{
				case CONTRACT_CONFIRMATION, CONTRACT_FEEDBACK -> List.of("proposal_file", "message");
				case CHOICE, DIRECTION -> List.of("summary", "choices", "blocked_edits", "message");
			};
		};
		ObjectNode node = continuation.toJson(json);
		node.put("informational", false);
		ArrayNode show = node.putArray("show");
		for (String field : fields)
		{
			JsonNode value = root.path(field);
			boolean holdsNothing = value.isMissingNode() || value.isNull() || value.isArray() && value.isEmpty();
			if (!holdsNothing)
				show.add(field);
		}
		root.set("continuation", node);
	}

	/**
	 * Renders the prompt certification history of a target that has no campaign: the latest entry of each harness with
	 * its applicability, and the earlier entries. The {@code status} is the label that every latest entry shares, or
	 * {@code prompt certification history} if their labels differ.
	 *
	 * @param promptCertification the latest entry of each harness with its applicability, and the earlier entries
	 * @return the JSON object, without the fields that every result has
	 */
	private ObjectNode promptCertification(PromptCertificationStatus promptCertification)
	{
		ObjectNode root = json.createObjectNode();
		Set<DeliveryLabel> labels = EnumSet.noneOf(DeliveryLabel.class);
		for (PromptCertificationStatus.Latest entry : promptCertification.latest())
			labels.add(entry.entry().label());
		if (labels.size() == 1)
			root.put("status", labels.iterator().next().label());
		else
			root.put("status", "prompt certification history");
		root.putNull("campaign");
		root.put("target", promptCertification.target().toString());
		ArrayNode latest = root.putArray("latest");
		for (PromptCertificationStatus.Latest entry : promptCertification.latest())
		{
			ObjectNode node = entryNode(latest.addObject(), entry.entry());
			DeliveryJson.applicability(node.putObject("applicability"), entry.applicability());
			if (entry.superseded().isPresent())
			{
				PromptCertificationStatus.Superseded superseded = entry.superseded().get();
				ObjectNode promptCertificationNode = entryNode(node.putObject("superseded_prompt_certification"),
					superseded.record());
				if (superseded.isHistorical())
					promptCertificationNode.put("applicability", "historical");
				else
					promptCertificationNode.put("applicability", "current");
				ArrayNode changed = promptCertificationNode.putArray("changed_sources");
				for (Path path : superseded.changedSources())
					changed.add(PortablePaths.text(path));
			}
		}
		ArrayNode earlier = root.putArray("earlier");
		for (HistoryEntry entry : promptCertification.earlier())
			entryNode(earlier.addObject(), entry);
		return root;
	}

	/**
	 * Describes an entry of the prompt certification history.
	 *
	 * @param node the object to describe the entry in
	 * @param entry the entry
	 * @return {@code node}
	 */
	private static ObjectNode entryNode(ObjectNode node, HistoryEntry entry)
	{
		Optional<String> harness = entry.harness();
		if (harness.isPresent())
			node.put("harness", harness.get());
		else
			node.putNull("harness");
		node.put("label", entry.label().label());
		switch (entry)
		{
			case PromptCertificationRecord record ->
			{
				node.put("attempt", record.promptCertificationIndex());
				node.put("scope", record.scope().id());
				Set<String> cellHarnesses = record.harnessCells().keySet();
				if (cellHarnesses.size() > 1)
				{
					ArrayNode harnesses = node.putArray("evaluation_harnesses");
					cellHarnesses.forEach(harnesses::add);
					record.snapshot().ifPresent(snapshot -> node.put("snapshot", snapshot.hex()));
				}
			}
			case DeliveryEntry delivery ->
			{
				node.put("attempt", delivery.attempt());
				ArrayNode provenBetter = node.putArray("proven_better");
				for (String cell : delivery.provenBetter())
					provenBetter.add(cell);
				node.put("incumbent", delivery.incumbent().hex());
			}
		}
		return node;
	}

	/**
	 * Indicates whether the arguments ask for the usage text.
	 *
	 * @param args the arguments, starting with the command's name
	 * @return {@code true} for {@code help} alone, or for {@code --help} or {@code -h} anywhere
	 */
	static boolean isHelpRequest(List<String> args)
	{
		if (args.equals(List.of("help")))
			return true;
		return args.contains("--help") || args.contains("-h");
	}

	/**
	 * Renders a failure or the usage text.
	 *
	 * @param json the JSON mapper
	 * @param status {@code "refused"}, {@code "invalid_input"}, {@code "error"} or {@code "help"}
	 * @param message the explanation
	 * @return the JSON text
	 */
	static String statusMessage(JsonMapper json, String status, String message)
	{
		return json.writeValueAsString(statusNode(json, status, message));
	}

	/**
	 * Creates the shared fields of a failure or usage result.
	 *
	 * @param json the JSON mapper
	 * @param status the result status
	 * @param message the explanation
	 * @return the JSON object
	 */
	private static ObjectNode statusNode(JsonMapper json, String status, String message)
	{
		ObjectNode root = json.createObjectNode();
		root.put("status", status);
		root.put("message", message);
		return root;
	}

	/**
	 * The command that replaced a former command name, which the refusal of the former name shows.
	 *
	 * @param command   the current command's name, such as {@code continue}
	 * @param arguments the current command's arguments, such as {@code <campaign>}
	 */
	private record Replacement(String command, String arguments)
	{
	}
}
