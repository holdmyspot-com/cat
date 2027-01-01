package com.holdmyspot.cat.common.git;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A subcommand that CAT runs on a repository that it did not create. Every other subcommand is refused before Git
 * starts, such as {@code merge}, which starts merge drivers, or an alias that the repository defines, which starts any
 * command.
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
	 * that it adds: each submodule that the index records is excluded. With {@code -p} or {@code -i}, which CAT does not
	 * pass, it would start the program of {@code interactive.diffFilter}.
	 */
	ADD("add"),
	/**
	 * Starts no further program in the form that CAT runs it, which prints the names and types of objects. With
	 * {@code --filters} or {@code --textconv}, which CAT does not pass, it would start filters or text converters.
	 */
	CAT_FILE("cat-file"),
	/**
	 * Starts no further program.
	 */
	CHECK_IGNORE("check-ignore"),
	/**
	 * Starts filters, which are replaced, and a submodule's programs, because Git lists the changed files after a
	 * checkout: {@code --quiet} leaves out the list, and {@code submodule.recurse=false} keeps the checkout out of
	 * submodules. With {@code --merge}, which CAT does not pass, it would start merge drivers.
	 */
	CHECKOUT("checkout", "--quiet"),
	/**
	 * Starts no program that the source repository names, because only a repository in a local folder is read: the
	 * {@code file} protocol is the only one allowed, and Git takes {@code uploadpack.packObjectsHook} only from
	 * configuration outside the repository.
	 */
	CLONE("clone"),
	/**
	 * Starts a signing program: {@code --no-gpg-sign}. Starts merge drivers when it replays the recorded resolution of a
	 * conflict: {@code rerere.enabled=false}. Starts filters, which are replaced, and a submodule's programs when Git
	 * lists the changed files, either for the text that an editor receives, which {@code --no-status} leaves out, or to
	 * explain that nothing is staged: {@code --allow-empty} has Git record such a commit instead. With
	 * {@code --trailer} it would start trailer commands, and with {@code --dry-run}, {@code --short} or a like option it
	 * would list the changed files; CAT passes none of these.
	 */
	COMMIT("commit", "--no-gpg-sign", "--no-status", "--allow-empty"),
	/**
	 * Starts no further program.
	 */
	CONFIG("config"),
	/**
	 * Starts external diff programs ({@code --no-ext-diff}), text converters ({@code --no-textconv}), filters, which are
	 * replaced, and a submodule's programs: {@code --ignore-submodules=dirty} and {@code diff.submodule=short}. "dirty",
	 * unlike "all", still reports a changed submodule commit.
	 */
	DIFF("diff", "--ignore-submodules=dirty", "--no-ext-diff", "--no-textconv"),
	/**
	 * Starts filters, which are replaced. CAT passes {@code --no-filters}, with which it starts none.
	 */
	HASH_OBJECT("hash-object"),
	/**
	 * Starts no program besides the hook that Git 2.46 and later runs during it, which is switched off as every hook is.
	 */
	INIT("init"),
	/**
	 * Starts no further program in the forms that CAT runs it, which read no file content.
	 */
	LS_FILES("ls-files"),
	/**
	 * Starts no further program.
	 */
	LS_TREE("ls-tree"),
	/**
	 * With {@code -u}, starts filters, which are replaced, and would change the files of submodules, which
	 * {@code submodule.recurse=false} switches off.
	 */
	READ_TREE("read-tree"),
	/**
	 * Starts filters, which are replaced, and would change the files of submodules, which
	 * {@code submodule.recurse=false} switches off.
	 */
	RESET("reset"),
	/**
	 * Starts no further program in the form that CAT runs it, which prints nothing. With {@code --alternate-refs}, or a
	 * format that shows a signature, neither of which CAT passes, it would start the program that the configuration
	 * names for that.
	 */
	REV_LIST("rev-list"),
	/**
	 * Starts no further program.
	 */
	REV_PARSE("rev-parse"),
	/**
	 * Starts text converters ({@code --no-textconv}) and the program that checks a signature
	 * ({@code --no-show-signature}). A format that the repository configures can also start that program, through a
	 * placeholder such as {@code %GG}: {@code --format=medium}. With {@code --ext-diff}, which CAT does not pass, it
	 * would start external diff programs.
	 */
	SHOW("show", "--no-textconv", "--no-show-signature", "--format=medium"),
	/**
	 * Starts filters, which are replaced, and a submodule's programs: {@code --ignore-submodules=dirty} and
	 * {@code status.submoduleSummary=false}.
	 */
	STATUS("status", "--ignore-submodules=dirty"),
	/**
	 * Starts filters, which are replaced.
	 */
	UPDATE_INDEX("update-index"),
	/**
	 * Its {@code add} starts filters, which are replaced, when it checks files out. Its {@code remove} without
	 * {@code --force} runs {@code status} in the work tree, also inside submodules; CAT passes {@code --force}.
	 */
	WORKTREE("worktree"),
	/**
	 * Starts no further program.
	 */
	WRITE_TREE("write-tree");

	/**
	 * The subcommand as Git's command line names it, which is compared with the command's own word.
	 */
	private final String word;
	/**
	 * The options that the command line receives directly after the subcommand, to switch off programs that this
	 * subcommand can start.
	 */
	private final List<String> switchOffOptions;

	/**
	 * Creates a constant.
	 *
	 * @param word             the subcommand as Git's command line names it
	 * @param switchOffOptions the options that switch off programs of this subcommand
	 */
	AllowedSubcommand(String word, String... switchOffOptions)
	{
		this.word = word;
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
	 * Finds the constant of a command's subcommand.
	 *
	 * @param command         the Git program followed by its arguments
	 * @param subcommandIndex the index of the subcommand in {@code command}, or the size of {@code command} if it has
	 *                        none
	 * @return the subcommand's constant
	 * @throws UnsupportedOperationException if the command has no subcommand, or one that CAT does not run on a
	 *                                       repository that it did not create
	 */
	static AllowedSubcommand resolve(List<String> command, int subcommandIndex)
	{
		for (AllowedSubcommand subcommand : values())
		{
			if (subcommandIndex < command.size() && command.get(subcommandIndex).equals(subcommand.word))
				return subcommand;
		}
		String allowed = Arrays.stream(values()).map(subcommand -> subcommand.word).collect(Collectors.joining(", "));
		throw new UnsupportedOperationException("Refusing to run " + String.join(" ", command) + ": on a repository " +
			"that it did not create, CAT runs only these Git subcommands: " + allowed + ". Before the subcommand, it " +
			"passes only the options \"-c\", \"--literal-pathspecs\", \"--git-dir=\", \"--work-tree=.\" and " +
			"\"--no-replace-objects\".");
	}
}
