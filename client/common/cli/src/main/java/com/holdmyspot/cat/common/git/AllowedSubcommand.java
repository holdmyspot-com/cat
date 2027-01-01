package com.holdmyspot.cat.common.git;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A subcommand that CAT runs on a repository that it did not create. Every other subcommand is refused before Git
 * starts, such as {@code merge}, which starts merge drivers, or an alias that the repository defines, which starts any
 * command. So is every option that a subcommand's constant does not list, and every {@code -c} setting that CAT does
 * not pass, because a later option or setting overrides an earlier one and so could switch a program on again.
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
	CHECKOUT("checkout", List.of("--detach", "--quiet"), List.of(), "--quiet"),
	/**
	 * Starts no program that the source repository names, because only a repository in a local folder is read: the
	 * {@code file} protocol is the only one allowed, and Git takes {@code uploadpack.packObjectsHook} only from
	 * configuration outside the repository.
	 */
	CLONE("clone", List.of("--no-checkout", "--quiet", "--shared"), List.of()),
	/**
	 * Starts a signing program: {@code --no-gpg-sign}. Starts merge drivers when it replays the recorded resolution of a
	 * conflict: {@code rerere.enabled=false}. Starts filters, which are replaced, and a submodule's programs when Git
	 * lists the changed files, either for the text that an editor receives, which {@code --no-status} leaves out, or to
	 * explain that nothing is staged, which Git does not do with {@code --allow-empty}: a command must pass that option.
	 */
	COMMIT("commit", List.of("--all", "--allow-empty", "--no-verify", "--quiet"), List.of("--message", "-m"),
		"--no-gpg-sign", "--no-status"),
	/**
	 * Starts no further program.
	 */
	CONFIG("config",
		List.of("--get", "--global", "--list", "--local", "--name-only", "--no-includes", "--unset", "-z"),
		List.of("--file")),
	/**
	 * Starts external diff programs ({@code --no-ext-diff}), text converters ({@code --no-textconv}), filters, which are
	 * replaced, and a submodule's programs: {@code --ignore-submodules=dirty} and {@code diff.submodule=short}. "dirty",
	 * unlike "all", still reports a changed submodule commit.
	 */
	DIFF("diff", List.of("--name-only", "--no-color", "--no-ext-diff"), List.of(),
		"--ignore-submodules=dirty", "--no-ext-diff", "--no-textconv"),
	/**
	 * Starts filters, which are replaced. CAT passes {@code --no-filters}, with which it starts none.
	 */
	HASH_OBJECT("hash-object", List.of("--no-filters"), List.of()),
	/**
	 * Starts no program besides the hook that Git 2.46 and later runs during it, which is switched off as every hook is.
	 */
	INIT("init", List.of("--bare", "--quiet", "--separate-git-dir=", "-q"), List.of()),
	/**
	 * Starts no further program in the forms that CAT runs it, which read no file content.
	 */
	LS_FILES("ls-files",
		List.of("--directory", "--error-unmatch", "--exclude-standard", "--ignored", "--others", "--stage", "-z"),
		List.of()),
	/**
	 * Starts no further program.
	 */
	LS_TREE("ls-tree", List.of("-r", "-z"), List.of()),
	/**
	 * With {@code -u}, starts filters, which are replaced, and would change the files of submodules, which
	 * {@code submodule.recurse=false} switches off.
	 */
	READ_TREE("read-tree", List.of("--reset", "-u"), List.of()),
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
	 * Starts no further program.
	 */
	REV_PARSE("rev-parse",
		List.of("--absolute-git-dir", "--git-common-dir", "--git-dir", "--is-inside-work-tree", "--path-format=", "--quiet",
			"--show-cdup", "--show-toplevel", "--symbolic-full-name", "--verify"),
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
	STATUS("status", List.of("--branch", "--porcelain", "--porcelain=", "--untracked-files=", "-z"), List.of(),
		"--ignore-submodules=dirty"),
	/**
	 * Starts filters, which are replaced.
	 */
	UPDATE_INDEX("update-index", List.of("--add", "--assume-unchanged"), List.of("--cacheinfo")),
	/**
	 * Its {@code add} starts filters, which are replaced, when it checks files out. Its {@code remove} without
	 * {@code --force} runs {@code status} in the work tree, also inside submodules: a command must pass that option.
	 */
	WORKTREE("worktree", List.of("--detach", "--force", "--no-checkout", "--porcelain", "--quiet"), List.of()),
	/**
	 * Starts no further program.
	 */
	WRITE_TREE("write-tree", List.of(), List.of());

	/**
	 * The settings that CAT passes with {@code -c} before a subcommand. An entry that ends with "=" accepts any value;
	 * any other entry is accepted only as written. None of them names a program.
	 */
	private static final List<String> SETTINGS = List.of("commit.gpgSign=false", "commit.gpgsign=false",
		"core.commitGraph=false", "index.threads=false", "user.email=", "user.name=");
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
	 * @throws UnsupportedOperationException if the command has no subcommand or an unlisted one, passes a setting or an
	 *                                       option that is not listed, commits without passing {@code --allow-empty},
	 *                                       or removes a worktree without passing {@code --force}
	 */
	static AllowedSubcommand resolve(List<String> command, int subcommandIndex)
	{
		for (AllowedSubcommand subcommand : values())
		{
			if (subcommandIndex < command.size() && command.get(subcommandIndex).equals(subcommand.word))
			{
				requireListedSettings(command, subcommandIndex);
				subcommand.requireListedOptions(command, subcommandIndex);
				return subcommand;
			}
		}
		String allowed = Arrays.stream(values()).map(subcommand -> subcommand.word).collect(Collectors.joining(", "));
		throw refusal(command, "CAT runs only these Git subcommands: " + allowed + ". Before the subcommand, it passes " +
			"only the options \"-c\", \"--literal-pathspecs\", \"--git-dir=\", \"--work-tree=.\" and " +
			"\"--no-replace-objects\".");
	}

	/**
	 * Refuses a command that passes, with {@code -c}, a setting that {@link #SETTINGS} does not list.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of the subcommand in {@code command}
	 * @throws UnsupportedOperationException if the command passes such a setting
	 */
	private static void requireListedSettings(List<String> command, int subcommandIndex)
	{
		int index = 1;
		while (index < subcommandIndex)
		{
			if (!command.get(index).equals("-c"))
			{
				++index;
				continue;
			}
			String setting = command.get(index + 1);
			if (!isListed(SETTINGS, setting))
			{
				throw refusal(command, "CAT passes only these settings with \"-c\": " + String.join(", ", SETTINGS) + ".");
			}
			index += 2;
		}
	}

	/**
	 * Refuses a command that passes an option that this constant does not list, or that lacks an option that this
	 * subcommand must pass. Words after {@code --} are not options.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of the subcommand in {@code command}
	 * @throws UnsupportedOperationException if the command is refused
	 */
	private void requireListedOptions(List<String> command, int subcommandIndex)
	{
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
		if (this == COMMIT && !passed.contains("--allow-empty"))
		{
			throw refusal(command, "a \"git commit\" must pass \"--allow-empty\". Without it, Git lists the changed files " +
				"when nothing is staged, which runs the programs that a submodule names.");
		}
		if (this == WORKTREE && !operands.isEmpty() && operands.getFirst().equals("remove") && !passed.contains("--force"))
		{
			throw refusal(command, "a \"git worktree remove\" must pass \"--force\". Without it, Git runs \"status\" in " +
				"the work tree and its submodules, which runs the programs that a submodule names.");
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
		return "CAT does not pass \"" + option + "\" to \"git " + word + "\". The options that it passes, each written " +
			"in full, are: " + names + ".";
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
