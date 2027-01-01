package com.holdmyspot.cat.common.git;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A subcommand that CAT runs on a repository that it did not create. Every other subcommand is refused before Git
 * starts, such as {@code merge}, which starts merge drivers, {@code commit}, after which Git runs further commands
 * that the repository's state selects, such as the one that applies an autostash through a merge driver, or an alias
 * that the repository defines, which starts any command. So is every option that a subcommand's constant does not list,
 * because a later option overrides an earlier one and so could switch a program on again, and every word before the
 * subcommand that the subcommand does not take, such as a {@code -c} setting that switches a program on.
 * <p>
 * {@link RepositoryPrograms} keeps each of these from running a hook, the file system monitor, background maintenance,
 * an editor and a program that fetches from a remote. Git starts no pager, because its output is a pipe. Each constant
 * names the further programs that Git can start for its subcommand and how each is switched off. A "filter" is a filter
 * program that the repository's configuration names; the command line replaces it with the filter that the
 * configuration outside the repository names, or with none.
 */
enum AllowedSubcommand
{
	/**
	 * Starts filters, which are replaced, and a submodule's programs, because Git runs {@code status} in each submodule
	 * that it adds: each submodule that the index records is excluded.
	 */
	ADD("add", List.of("--all", "--force", "--intent-to-add"), List.of()),
	/**
	 * Starts no further program in the form that CAT runs it, which prints the names and types of objects. With
	 * {@code --filters} or {@code --textconv}, which CAT does not pass, it would start filters or text converters.
	 */
	CAT_FILE("cat-file",
		List.of("--batch-all-objects", "--batch-check=%(objecttype) %(objectname)", "--buffer", "--unordered"),
		List.of()),
	/**
	 * Starts no further program.
	 */
	CHECK_IGNORE("check-ignore", List.of("--no-index", "--quiet"), List.of()),
	/**
	 * Starts filters, which are replaced, and a submodule's programs, because Git lists the changed files after a
	 * checkout: {@code --quiet} leaves out the list, and {@code submodule.recurse=false} keeps the checkout out of
	 * submodules.
	 */
	CHECKOUT("checkout", List.of("--detach"), List.of(), "--quiet"),
	/**
	 * Starts no program that the source repository names, because only a repository in a local folder is read: the
	 * {@code file} protocol is the only one allowed, and Git takes {@code uploadpack.packObjectsHook} only from
	 * configuration outside the repository.
	 */
	CLONE("clone", List.of("--no-checkout", "--quiet", "--shared"), List.of()),
	/**
	 * Starts a signing program for {@code -S}, which is not listed: {@code --no-gpg-sign} keeps signing off.
	 */
	COMMIT_TREE("commit-tree", List.of(), List.of("-m"), "--no-gpg-sign"),
	/**
	 * Starts an editor for the {@code edit} command of Git 2.46 and later: the first word that is not an option must be
	 * a variable's name, which holds a "." as no command's name does. CAT also lists the names of one file's settings,
	 * which starts no program, with {@code --file <file> --no-includes --name-only --list -z}: these options are accepted
	 * only all together, in this order, with no other word.
	 */
	CONFIG("config", List.of("--get"), List.of()),
	/**
	 * Starts external diff programs ({@code --no-ext-diff}), text converters ({@code --no-textconv}), filters, which are
	 * replaced, and a submodule's programs: {@code --ignore-submodules=dirty} and {@code diff.submodule=short}. "dirty",
	 * unlike "all", still reports a changed submodule commit.
	 */
	DIFF("diff", List.of("--no-color", "--no-ext-diff"), List.of(),
		"--ignore-submodules=dirty", "--no-ext-diff", "--no-textconv"),
	/**
	 * Starts filters, which are replaced. CAT passes {@code --no-filters}, with which it starts none.
	 */
	HASH_OBJECT("hash-object", List.of("--no-filters"), List.of()),
	/**
	 * Starts no program besides the hook that Git 2.46 and later runs during it, which is switched off as every hook is.
	 * It must initialize the folder that it runs in, so a command passes no other folder, because CAT reads the
	 * configured hooks from that one.
	 */
	INIT("init", List.of("--quiet"), List.of()),
	/**
	 * Starts no further program in the forms that CAT runs it, which read no file content, also with
	 * {@code --literal-pathspecs} before it.
	 */
	LS_FILES("ls-files",
		List.of("--directory", "--error-unmatch", "--exclude-standard", "--ignored", "--others", "--stage", "-z"),
		List.of()),
	/**
	 * Starts no further program.
	 */
	LS_TREE("ls-tree", List.of("-r", "-z"), List.of()),
	/**
	 * Starts no further program: without {@code -u}, which is not listed, it changes no file of the work tree.
	 */
	READ_TREE("read-tree", List.of(), List.of()),
	/**
	 * Starts filters, which are replaced, and would change the files of submodules, which
	 * {@code submodule.recurse=false} switches off.
	 */
	RESET("reset", List.of("--hard", "--no-recurse-submodules", "--quiet"), List.of()),
	/**
	 * Starts no further program in the form that CAT runs it, which prints nothing. With {@code --alternate-refs}, or a
	 * format that shows a signature, neither of which CAT passes, it would start the program that the configuration
	 * names for that.
	 */
	REV_LIST("rev-list", List.of("--all", "--quiet", "--reflog"), List.of()),
	/**
	 * Starts no further program. It reads only the repository that {@code --git-dir=} before it names, whose index it
	 * reads for a name such as {@code :file}.
	 */
	REV_PARSE("rev-parse",
		List.of("--absolute-git-dir", "--git-common-dir", "--is-inside-work-tree", "--path-format=", "--quiet",
			"--show-cdup", "--show-toplevel", "--verify"),
		List.of()),
	/**
	 * Starts text converters ({@code --no-textconv}) and the program that checks a signature
	 * ({@code --no-show-signature}). A format that the repository configures can also start that program, through a
	 * placeholder such as {@code %GG}: {@code --format=medium}.
	 */
	SHOW("show", List.of(), List.of(), "--no-textconv", "--no-show-signature", "--format=medium"),
	/**
	 * Starts filters, which are replaced, and a submodule's programs: {@code --ignore-submodules=dirty} and
	 * {@code status.submoduleSummary=false}.
	 */
	STATUS("status", List.of("--porcelain", "--untracked-files=", "-z"), List.of(),
		"--ignore-submodules=dirty"),
	/**
	 * Starts filters, which are replaced.
	 */
	UPDATE_INDEX("update-index", List.of("--add", "--assume-unchanged"), List.of("--cacheinfo")),
	/**
	 * Starts no program besides the hook that it runs, which is switched off as every hook is.
	 */
	UPDATE_REF("update-ref", List.of(), List.of()),
	/**
	 * Its {@code add} would check files out with the filters that the new work tree's configuration names, which can
	 * differ from the ones that CAT reads, such as through {@code includeIf "gitdir:..."}: a command must pass
	 * {@code --no-checkout}. Its {@code remove} without {@code --force} runs {@code status} in the work tree, also inside
	 * submodules: a command must pass that option. Only {@code add}, {@code prune} and {@code remove} run.
	 */
	WORKTREE("worktree", List.of("--detach", "--force", "--no-checkout"), List.of()),
	/**
	 * Starts no further program.
	 */
	WRITE_TREE("write-tree", List.of(), List.of());

	/**
	 * The subcommand as Git's command line names it, which is compared with the command's own word.
	 */
	private final String word;
	/**
	 * The options without a separate value that CAT passes to this subcommand, and no others are accepted. An entry that
	 * ends with "=" accepts any value; any other entry is accepted only as written, not abbreviated or joined with
	 * another option. A new entry must not let Git start a program that the repository names.
	 */
	private final List<String> options;
	/**
	 * The options of this subcommand that CAT passes with their value as the next word, accepted only as written. The
	 * same condition admits an entry as for the other options.
	 */
	private final List<String> valueOptions;
	/**
	 * The options that the command line receives directly after the subcommand, to switch off programs that this
	 * subcommand can start.
	 */
	private final List<String> switchOffOptions;

	/**
	 * Creates a constant.
	 *
	 * @param word             the subcommand as Git's command line names it
	 * @param options          the accepted options without a separate value
	 * @param valueOptions     the accepted options whose value is the next word
	 * @param switchOffOptions the options that switch off programs of this subcommand
	 */
	AllowedSubcommand(String word, List<String> options, List<String> valueOptions, String... switchOffOptions)
	{
		this.word = word;
		this.options = options;
		this.valueOptions = valueOptions;
		this.switchOffOptions = List.of(switchOffOptions);
	}

	/**
	 * Returns the options that the command line receives directly after the subcommand, to switch off programs that this
	 * subcommand can start.
	 *
	 * @return the options, which may be none
	 */
	List<String> switchOffOptions()
	{
		return switchOffOptions;
	}

	/**
	 * Finds the constant of a command's subcommand, and refuses a command that CAT does not run on a repository that it
	 * did not create.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of the subcommand in {@code command}, or the size of {@code command} if it has
	 *                        none
	 * @return the subcommand's constant
	 * @throws UnsupportedOperationException if the command has no subcommand or an unlisted one, passes an unlisted
	 *                                       option or a word before the subcommand that the subcommand does not take,
	 *                                       or breaks a further condition of the subcommand's constant
	 */
	static AllowedSubcommand resolve(List<String> command, int subcommandIndex)
	{
		for (AllowedSubcommand subcommand : values())
		{
			if (subcommandIndex < command.size() && command.get(subcommandIndex).equals(subcommand.word))
			{
				subcommand.requireListedWordsBefore(command, subcommandIndex);
				subcommand.requireListedOptions(command, subcommandIndex);
				return subcommand;
			}
		}
		String allowed = Arrays.stream(values()).map(subcommand -> subcommand.word).collect(Collectors.joining(", "));
		throw refusal(command, "CAT runs only these Git subcommands: " + allowed + ". Before a subcommand, it passes " +
			"only \"--literal-pathspecs\", \"--git-dir=\", \"--work-tree=.\", \"--no-replace-objects\", " +
			"\"-c core.commitGraph=false\" and \"-c index.threads=false\", each only to the subcommands that take it.");
	}

	/**
	 * Returns the words that CAT passes before this subcommand, and no others are accepted. An entry that ends with "="
	 * accepts any value; any other entry is accepted only as written. A {@code -c} setting and its {@code -c} are one
	 * entry. A new entry must not let Git start a program that the repository names.
	 *
	 * @return the words, which may be none
	 */
	private List<String> wordsBefore()
	{
		return switch (this)
		{
			case CAT_FILE, LS_TREE -> List.of("--git-dir=.git", "--work-tree=.", "--no-replace-objects");
			case HASH_OBJECT -> List.of("--git-dir=.git", "--work-tree=.");
			case LS_FILES -> List.of("--literal-pathspecs", "--git-dir=", "--work-tree=.", "--no-replace-objects",
				"-c index.threads=false");
			case REV_LIST, REV_PARSE -> List.of("--git-dir=", "--work-tree=.", "--no-replace-objects",
				"-c core.commitGraph=false");
			default -> List.of();
		};
	}

	/**
	 * Refuses a command that passes, before this subcommand, a word that the subcommand does not take.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of the subcommand in {@code command}
	 * @throws UnsupportedOperationException if the command passes such a word
	 */
	private void requireListedWordsBefore(List<String> command, int subcommandIndex)
	{
		List<String> taken = wordsBefore();
		int index = 1;
		while (index < subcommandIndex)
		{
			String argument = command.get(index);
			++index;
			// A setting is listed together with its "-c", so that "-c" cannot bring in another setting
			if (argument.equals("-c"))
			{
				argument = "-c " + command.get(index);
				++index;
			}
			if (!isListed(taken, argument))
				throw refusal(command, "CAT does not pass \"" + argument + "\" before \"git " + word + "\".");
		}
	}

	/**
	 * Refuses a command that passes an option that this constant does not list, or that breaks a further condition of
	 * this subcommand. Words after {@code --} are not options.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of the subcommand in {@code command}
	 * @throws UnsupportedOperationException if the command is refused
	 */
	private void requireListedOptions(List<String> command, int subcommandIndex)
	{
		if (this == CONFIG && listsSettingNames(command.subList(subcommandIndex + 1, command.size())))
			return;

		Set<String> passed = new HashSet<>();
		List<String> operands = new ArrayList<>();
		int index = subcommandIndex + 1;
		while (index < command.size() && !command.get(index).equals("--"))
		{
			String argument = command.get(index);
			++index;
			// A lone "-" is not an option: "checkout" reads it as the previous branch
			boolean isOption = argument.length() > 1 && argument.startsWith("-");
			if (!isOption)
			{
				operands.add(argument);
				// "git config" takes every word after its first operand as an operand, also one that starts with "-"
				if (this == CONFIG)
					break;
			}
			else if (valueOptions.contains(argument))
				++index;
			else if (isListed(options, argument))
				passed.add(argument);
			else
				throw refusal(command, refusedOption(argument));
		}
		// The words after "--" are operands too
		if (index < command.size())
			operands.addAll(command.subList(index + 1, command.size()));
		if (this == CONFIG && !operands.isEmpty() && !operands.getFirst().contains("."))
		{
			throw refusal(command, "the first word of a \"git config\" that is not an option must be a variable's name, " +
				"which holds a \".\". Git 2.46 and later reads a word without one as a command, such as \"edit\", which " +
				"starts the editor that the repository names.");
		}
		if (this == INIT && !operands.isEmpty())
		{
			throw refusal(command, "a \"git init\" must initialize the folder that it runs in, so it passes no folder. " +
				"CAT reads the configured hooks from the folder that it runs in.");
		}
		if (this == WORKTREE)
			requireListedWorkTreeCommand(command, subcommandIndex, passed);
	}

	/**
	 * Refuses a {@code worktree} command whose first word is not a command that CAT runs, or that lacks an option that
	 * its command must pass.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of {@code worktree} in {@code command}
	 * @param passed          the listed options that the command passes
	 * @throws UnsupportedOperationException if the command is refused
	 */
	private static void requireListedWorkTreeCommand(List<String> command, int subcommandIndex, Set<String> passed)
	{
		String verb = "";
		if (subcommandIndex + 1 < command.size())
			verb = command.get(subcommandIndex + 1);
		if (!List.of("add", "prune", "remove").contains(verb))
		{
			throw refusal(command, "CAT runs only \"git worktree add\", \"prune\" and \"remove\", with that word " +
				"directly after \"worktree\".");
		}
		if (verb.equals("add") && !passed.contains("--no-checkout"))
		{
			throw refusal(command, "a \"git worktree add\" must pass \"--no-checkout\". Without it, Git checks files out " +
				"with the filters that the new work tree's configuration names, which CAT has not read.");
		}
		if (verb.equals("remove") && !passed.contains("--force"))
		{
			throw refusal(command, "a \"git worktree remove\" must pass \"--force\". Without it, Git runs \"status\" " +
				"in the work tree and its submodules, which runs the programs that a submodule names.");
		}
	}

	/**
	 * Describes why an option is refused.
	 *
	 * @param option the option that this constant does not list
	 * @return the text of the refusal, which names the options that are listed
	 */
	private String refusedOption(String option)
	{
		List<String> listed = new ArrayList<>(options);
		listed.addAll(valueOptions);
		String names = "none";
		if (!listed.isEmpty())
			names = String.join(", ", listed);
		String settingNameList = "";
		if (this == CONFIG)
		{
			settingNameList = " It also passes \"--file <file> --no-includes --name-only --list -z\", only all together " +
				"and with no other word.";
		}
		return "CAT does not pass \"" + option + "\" to \"git " + word + "\". The options that it passes, each written " +
			"in full, are: " + names + "." + settingNameList;
	}

	/**
	 * Indicates whether the words after {@code config} are the ones with which CAT lists the names of one file's
	 * settings.
	 *
	 * @param words the words after {@code config}
	 * @return {@code true} if they are {@code --file}, a file and then {@code --no-includes --name-only --list -z}
	 */
	private static boolean listsSettingNames(List<String> words)
	{
		List<String> wordsAfterFile = List.of("--no-includes", "--name-only", "--list", "-z");
		return words.size() > 2 && words.getFirst().equals("--file") &&
			words.subList(2, words.size()).equals(wordsAfterFile);
	}

	/**
	 * Indicates whether a list accepts a word.
	 *
	 * @param list     the accepted words; an entry that ends with "=" accepts each word that starts with it
	 * @param argument the word
	 * @return {@code true} if an entry equals the word, or equals its text up to and including its first "="
	 */
	private static boolean isListed(List<String> list, String argument)
	{
		int nameEnd = argument.indexOf('=') + 1;
		return list.contains(argument) || (nameEnd > 0 && list.contains(argument.substring(0, nameEnd)));
	}

	/**
	 * Creates the failure of a command that is refused.
	 *
	 * @param command the Git program followed by its arguments
	 * @param rule    the rule that the command breaks
	 * @return the failure
	 */
	private static UnsupportedOperationException refusal(List<String> command, String rule)
	{
		return new UnsupportedOperationException("Refusing to run " + String.join(" ", command) +
			": on a repository that it did not create, " + rule);
	}
}
