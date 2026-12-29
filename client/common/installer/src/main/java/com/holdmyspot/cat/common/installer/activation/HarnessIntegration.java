package com.holdmyspot.cat.common.installer.activation;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Integrates the installer with one harness's installation layout, command-line program, agent permissions and
 * sandbox settings.
 */
public interface HarnessIntegration
{
	/**
	 * Returns the identifier of the harness that this provider integrates.
	 *
	 * @return the harness identifier, equal to the matching {@link PluginActivation#harness()}
	 */
	String harness();

	/**
	 * Returns the name by which the harness's users know the harness, which the installer's report to a person uses.
	 *
	 * @return the product name
	 */
	String productName();

	/**
	 * Returns where the harness keeps CAT's installation below a harness home.
	 *
	 * @param home the absolute, normalized harness home
	 * @return the installation
	 * @throws NullPointerException     if {@code home} is null
	 * @throws IllegalArgumentException if {@code home} is relative
	 */
	HarnessInstallation installation(Path home);

	/**
	 * Returns where the harness keeps CAT's installation for a user, at the harness home that the user's environment
	 * selects.
	 *
	 * @param environment the user's environment variables
	 * @param userHome    the user's absolute home directory
	 * @return the installation
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code userHome} is relative, or the environment names a relative harness
	 *                                  home
	 */
	HarnessInstallation installation(Map<String, String> environment, Path userHome);

	/**
	 * Returns the environment variable with which a user moves the harness's home away from its default folder in the
	 * user's home. A command that runs the installer from another environment names the harness's home in this
	 * variable.
	 *
	 * @return the variable's name
	 */
	String homeVariable();

	/**
	 * Returns the folder into which the installer writes a plugin version before {@link #register} asks the harness to
	 * install it: a folder of the harness's marketplace, which is the version folder itself when the harness runs the
	 * plugin from its marketplace.
	 *
	 * @param home    the absolute, normalized harness home
	 * @param version the plugin version
	 * @return the folder
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} is relative
	 */
	Path marketplaceFolder(Path home, PluginVersion version);

	/**
	 * Returns the files that installing a plugin version may create, replace or delete outside the installation's
	 * {@link HarnessInstallation#marketplaceRoot() marketplace folder}, its
	 * {@link HarnessInstallation#versionCopyFolders() version copy folders} and its
	 * {@link HarnessInstallation#dataDirectory() data directory}: the harness's records of its plugins and
	 * marketplaces, the files that hold CAT's permission, sandbox and hook entries, and the companion files that the
	 * activation provider installs. An update that fails restores each of them as it was before the update began.
	 *
	 * @param home    the absolute, normalized harness home
	 * @param plugin  the plugin tree that the install delivers
	 * @param version the plugin version that the tree holds
	 * @return the files, each absolute and normalized, whether or not it exists
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} is relative or not normalized
	 * @throws IOException              if a folder that lists such files cannot be read
	 */
	List<Path> updatedFiles(Path home, Path plugin, PluginVersion version) throws IOException;

	/**
	 * Returns whether the harness would run the plugin from the version folder of one version instead of the folder
	 * of the version that it registered, if both folders existed. A harness that runs the version that its
	 * registration names never does; a harness that selects a version folder by its name may.
	 *
	 * @param candidate the version of a folder that could be left beside the registered version's folder
	 * @param active    the version that the harness registered
	 * @return true if the harness would run {@code candidate}
	 * @throws NullPointerException if any of the arguments are null
	 */
	default boolean runsInstead(PluginVersion candidate, PluginVersion active)
	{
		requireThat(candidate, "candidate").isNotNull();
		requireThat(active, "active").isNotNull();
		return false;
	}

	/**
	 * Returns the name of the harness's command-line program, which install looks up on the user's search path, adding
	 * a Windows program extension.
	 *
	 * @return the program's name, such as {@code harness-a}
	 */
	String programName();

	/**
	 * Returns the harness's own variables that the recorded program environment holds for one home, such as the
	 * variable that moves the harness's configuration directory. Install adds the search path and the variables that
	 * the platform needs. Only install calls this.
	 *
	 * @param home        the absolute, normalized harness home that install records
	 * @param environment the install process's environment variables, looked up case-insensitively on Windows
	 * @return the variables
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the environment lacks a variable that the harness needs
	 */
	Map<String, String> programEnvironment(Path home, Map<String, String> environment) throws IOException;

	/**
	 * Fails unless the program that install found answered {@code --version} as this harness's program does. Only
	 * install calls this.
	 *
	 * @param version the exit status and output of {@code <program> --version}
	 * @throws NullPointerException if {@code version} is null
	 * @throws IOException          if the answer does not identify the harness's program; the message names what the
	 *                              user must install
	 */
	void requireIdentity(CommandResult version) throws IOException;

	/**
	 * Indicates whether install warns the user when the recorded program that install runs is another file than the
	 * program of the session that runs the installer, or, when no session of the harness runs it, than the first
	 * program of this harness on the installer's search path. The warning never stops the install.
	 *
	 * @return true if install warns
	 */
	default boolean warnsOfOtherProgram()
	{
		return false;
	}

	/**
	 * Returns the program of the harness's session whose command runs the installer, which install compares with the
	 * recorded program instead of the program on the search path. Only a harness that
	 * {@link #warnsOfOtherProgram() warns of another program} is asked.
	 *
	 * @param ancestors   the processes that run the installer, from its parent up
	 * @param environment the install process's environment variables
	 * @return the session's program; empty if no session of the harness runs the installer, as when the user runs it in
	 *   a terminal
	 * @throws NullPointerException if any of the arguments are null
	 */
	default Optional<SessionProgram> sessionProgram(List<ProcessDescription> ancestors, Map<String, String> environment)
	{
		requireThat(ancestors, "ancestors").isNotNull();
		requireThat(environment, "environment").isNotNull();
		return Optional.empty();
	}

	/**
	 * Fails, changing nothing, when a configuration file that {@link #installPermissions},
	 * {@link #installSandboxEntries} or {@link #installReadOnlyEntries} would change is malformed, is a symbolic link
	 * or cannot be changed safely.
	 *
	 * @param home the absolute, normalized harness home from the trust policy
	 * @throws NullPointerException if {@code home} is null
	 * @throws IOException          if the configuration cannot be read or changed safely
	 */
	void validateConfiguration(Path home) throws IOException;

	/**
	 * Returns where the harness's sandbox lets its commands write, or may let them write, as the harness's settings
	 * that exist without a session give it: the user-level settings of a harness home, the managed settings of the
	 * machine, and the settings of the project that holds {@code workingDirectory}. A run of the installer has no
	 * command line, so it reads none. The installer uses the result to warn that a command of the sandbox may have
	 * written a folder that it takes a harness program from. The reading overestimates: a grant that it cannot
	 * interpret for certain is included as possible, a denial is included only when it is certain, and what it cannot
	 * read is listed in the result's problems.
	 *
	 * @param home             the absolute, normalized harness home
	 * @param userHome         the user's absolute home directory
	 * @param workingDirectory the absolute folder that the installer ran from, or null if it is not known; the
	 *                         project is the folder that holds it
	 * @param program          runs the harness's installed program, whose release decides which facts the reading
	 *                         applies, or empty if the installer knows no program to run
	 * @return the folders that the sandbox lets commands write, each with the setting that grants it; none when the
	 *   harness has no such setting
	 * @throws NullPointerException     if {@code home}, {@code userHome} or {@code program} are null
	 * @throws IllegalArgumentException if {@code home}, {@code userHome} or {@code workingDirectory} are relative
	 */
	default SandboxWrites sandboxWrites(Path home, Path userHome, Path workingDirectory, Optional<HarnessCli> program)
	{
		return SandboxWrites.NONE;
	}

	/**
	 * Returns the harness's recommendation on the sandbox that its settings select on a platform, which the install's
	 * message carries, such as a sandbox implementation with fewer known weaknesses than the selected one. The install
	 * continues whatever it returns.
	 *
	 * @param platform the platform that the harness runs on
	 * @param home     the absolute, normalized harness home
	 * @return the recommendation, or empty if the harness has none for its settings on the platform
	 * @throws NullPointerException if any of the arguments are null
	 */
	default Optional<String> sandboxRecommendation(Platform platform, Path home)
	{
		return Optional.empty();
	}

	/**
	 * Asks the harness to install one plugin version that the installer wrote into the
	 * {@link #marketplaceFolder marketplace folder}, which places it in that version's folder, or registers that
	 * version's plugin files already activated under {@code home}. Registration chooses the version folder by
	 * {@code version} alone, whatever other version folders are present. A failure does not undo what this call
	 * registered before it failed, and the installer never calls {@link #unregister} after it: the harness keeps
	 * whichever version it then reports, and running install again repeats the registration.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param version  the plugin version to register
	 * @param cli      runs the recorded harness program
	 * @param replacer replaces each file that registration writes, retrying while Windows refuses the replacement
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if registration fails, or the harness does not run {@code version} afterward
	 */
	void register(Path home, PluginVersion version, HarnessCli cli, FileReplacer replacer) throws IOException;

	/**
	 * Unregisters CAT from the harness. An answer that CAT is not registered is success.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param cli      runs the recorded harness program
	 * @param keepData true to ask the harness to keep CAT's plugin data directory, false to let it delete the directory
	 *                 as it does when it uninstalls a plugin
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if unregistration fails
	 */
	void unregister(Path home, HarnessCli cli, boolean keepData) throws IOException;

	/**
	 * Explains which registration and settings changes may remain when uninstall runs without an installer policy,
	 * and how the user can remove them.
	 *
	 * @param home the absolute harness home identified by the installed version folder
	 * @param keepData true if the manual registration commands should preserve plugin data
	 * @return the reasons for the skipped steps and the manual cleanup instructions
	 */
	List<String> describeUninstallWithoutPolicy(Path home, boolean keepData);

	/**
	 * Removes the files in the user's home folder that hold a secret that the user saved for this harness's CAT sessions
	 * alone, because nothing uses the secret once CAT is uninstalled. Uninstall calls it whether or not it deletes CAT's
	 * plugin data, when the environment names the user's home folder; otherwise it calls
	 * {@link #describeUnsearchedUserSecrets()} instead. A file under a home folder other than {@code userHome} stays, and
	 * a file or folder that is already absent is no failure.
	 *
	 * @param userHome the uninstalling user's absolute home folder
	 * @return the files that this call removed; empty when the home folder held none
	 * @throws NullPointerException     if {@code userHome} is null
	 * @throws IllegalArgumentException if {@code userHome} is relative
	 * @throws IOException              if a file cannot be removed, or the path to it is a symbolic link or an entry of
	 *                                  the wrong kind; the message names the path
	 */
	List<Path> removeUserSecrets(Path userHome) throws IOException;

	/**
	 * Returns the sentences that an uninstall adds to its report when the environment names no home folder for the
	 * user, so that it cannot call {@link #removeUserSecrets(Path)}: for each file that {@code removeUserSecrets} would
	 * remove, a sentence that tells the user that the uninstall could not look for it and how to remove it.
	 *
	 * @return the sentences; empty when the harness's CAT sessions use no such file
	 */
	List<String> describeUnsearchedUserSecrets();

	/**
	 * Adds the entries that let an agent run the installer's routine operations without a permission prompt or sandbox,
	 * and that let the harness's sessions run the request server beside the installer outside the sandbox without a
	 * prompt, so that it can start the sessions that they request inside that harness's own sandbox. Idempotent.
	 *
	 * @param environment the harness environment recorded in the trust policy
	 * @param home        the absolute, normalized harness home from the trust policy
	 * @param installer   the absolute path of the installer launcher in the active version folder
	 * @param recorder    records calculated additions before each configuration replacement
	 * @param replacer    replaces each configuration file that this call writes, retrying while Windows refuses the
	 *                    replacement
	 * @return the entries that this call added, keyed by {@code <path relative to home>#<setting>}, with an empty
	 * 	setting for a whole CAT-owned file; entries that already existed are not returned
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the configuration cannot be changed
	 */
	Map<String, List<String>> installPermissions(Map<String, String> environment, Path home, Path installer,
		FileReplacer replacer, PermissionRecorder recorder)
		throws IOException;

	/**
	 * Prepares exact permissions for an incoming launcher before publishing its plugin. Keeps existing permissions
	 * usable until final installation succeeds, and records additions before each configuration replacement. Does not
	 * read files of the incoming plugin, whose version folder may not exist yet. Repeating preparation is harmless.
	 *
	 * @param environment the recorded harness environment
	 * @param home        the protected harness home
	 * @param installer   the incoming absolute installer path
	 * @param replacer    replaces configuration files
	 * @param recorder    records additions before replacement
	 * @return the prepared additions
	 * @throws IOException if preparation or recording fails
	 */
	Map<String, List<String>> preparePermissions(Map<String, String> environment, Path home, Path installer,
		FileReplacer replacer, PermissionRecorder recorder) throws IOException;

	/**
	 * Checks actual configuration against the final permissions of an installed launcher, without writes.
	 *
	 * @param environment the recorded harness environment
	 * @param home        the protected harness home
	 * @param installer   the installed launcher
	 * @return true if final permissions match, even while prepared permissions await retirement
	 * @throws IOException if configuration cannot be read
	 */
	boolean permissionsInstalled(Map<String, String> environment, Path home, Path installer) throws IOException;

	/**
	 * Checks whether actual configuration grants the exact routine update command for a launcher. Prepared
	 * permissions qualify. This checks configuration on disk, not whether a running harness has reloaded it.
	 *
	 * @param environment the recorded harness environment
	 * @param home        the protected harness home
	 * @param installer   the launcher to check
	 * @return true if the command has matching configured permissions
	 * @throws IOException if configuration cannot be read
	 */
	boolean updatePermitted(Map<String, String> environment, Path home, Path installer) throws IOException;

	/**
	 * Returns every entry that {@link #installPermissions} maintains for an installer launcher, whether or not the
	 * configuration already holds it. An entry that the installer recorded and that neither this set nor
	 * {@link #sandboxEntries} holds is obsolete, and install removes it.
	 *
	 * @param environment the harness environment recorded in the trust policy
	 * @param installer   the absolute path of the installer launcher in the active version folder
	 * @return the entries keyed as {@link #installPermissions} returns them
	 * @throws NullPointerException     if any required argument is null
	 * @throws IllegalArgumentException if {@code installer} is relative
	 * @throws IOException              if the launcher path cannot be named in an entry
	 */
	Map<String, List<String>> permissions(Map<String, String> environment, Path installer) throws IOException;

	/**
	 * Returns the complete shell command for updating this installation to the latest approved release.
	 * The caller executes the returned text unchanged, including its output wrapper when present.
	 *
	 * @param environment the harness environment recorded in the trust policy
	 * @param installer   the absolute, normalized installer launcher in the installed version folder
	 * @return the latest-update command, with JSON output requested
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the launcher or required recorded bindings are invalid
	 * @throws IOException              if the command cannot be represented for the harness
	 */
	String latestUpdateCommand(Map<String, String> environment, Path installer) throws IOException;

	/**
	 * Returns the installed launchers that must exist to execute {@link #latestUpdateCommand}.
	 *
	 * @param installer the installed installer launcher
	 * @return the installer and any output wrapper that its update command invokes
	 * @throws NullPointerException if {@code installer} is null
	 */
	default List<Path> updateLaunchers(Path installer)
	{
		return List.of(installer);
	}

	/**
	 * Returns the question that install must put to the user before it changes a setting that is not CAT's alone,
	 * because only that change lets sandboxed commands take the capacity locks or keeps them from writing the read-only
	 * files of the home folder. When the user agrees, install calls {@link #installConsentedEntries} before
	 * {@link #installSandboxEntries}. When the user withholds permission, install changes nothing if the request is
	 * {@link ConsentRequest#required() required}, and otherwise goes on without the change.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param catLocks the absolute directory of CAT's capacity locks
	 * @return the request; empty when install needs no permission
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} or {@code catLocks} are relative
	 * @throws IOException              if the configuration cannot be read, or holds a setting that the change would
	 *                                  need to copy in a form that CAT does not copy
	 */
	Optional<ConsentRequest> consentRequest(Path home, Path catLocks) throws IOException;

	/**
	 * Makes the change that {@link #consentRequest} asks the user to allow, once the user has allowed it. Does nothing
	 * when {@link #consentRequest} asks nothing.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param replacer replaces each configuration file that this call writes, retrying while Windows refuses the
	 *                 replacement
	 * @return the entries that this call added, keyed as {@link #installPermissions} keys them, which
	 * 	{@link #sandboxEntries} maintains afterwards and {@link #removePermissions} undoes
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} is relative
	 * @throws IOException              if the configuration cannot be changed
	 */
	Map<String, List<String>> installConsentedEntries(Path home, FileReplacer replacer) throws IOException;

	/**
	 * Adds the sandbox settings that keep sandboxed commands from writing the other harness's CAT installation and
	 * that let them take the capacity locks. Idempotent.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param other    where the other harness keeps CAT's installation
	 * @param catLocks the absolute directory of CAT's capacity locks
	 * @param replacer replaces each configuration file that this call writes, retrying while Windows refuses the
	 *                 replacement
	 * @return the entries that this call added, keyed as {@link #installPermissions} keys them; entries that already
	 * 	existed are not returned
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} or {@code catLocks} are relative
	 * @throws IOException              if the configuration cannot be changed
	 */
	Map<String, List<String>> installSandboxEntries(Path home, HarnessInstallation other, Path catLocks,
		FileReplacer replacer) throws IOException;

	/**
	 * Returns every entry that {@link #installSandboxEntries} maintains, whether or not the configuration already holds
	 * it.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param other    where the other harness keeps CAT's installation
	 * @param catLocks the absolute directory of CAT's capacity locks
	 * @return the entries keyed as {@link #installPermissions} keys them
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} or {@code catLocks} are relative
	 */
	Map<String, List<String>> sandboxEntries(Path home, HarnessInstallation other, Path catLocks);

	/**
	 * Adds the settings that keep the harness's sessions from changing the given files, both through sandboxed commands
	 * and through the harness's own file tools. Idempotent.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param files    the absolute files, which need not exist
	 * @param replacer replaces each configuration file that this call writes, retrying while Windows refuses the
	 *                 replacement
	 * @return the entries that this call added, keyed as {@link #installPermissions} keys them; entries that already
	 * 	existed are not returned
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} or a file is relative
	 * @throws IOException              if the configuration cannot be changed
	 */
	Map<String, List<String>> installReadOnlyEntries(Path home, List<Path> files, FileReplacer replacer)
		throws IOException;

	/**
	 * Returns every entry that {@link #installReadOnlyEntries} maintains for the given files, whether or not the
	 * configuration already holds it.
	 *
	 * @param home  the absolute, normalized harness home from the trust policy
	 * @param files the absolute files
	 * @return the entries keyed as {@link #installPermissions} keys them
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} or a file is relative
	 */
	Map<String, List<String>> readOnlyEntries(Path home, List<Path> files);

	/**
	 * Returns the entries that {@link #installSandboxEntries} and {@link #installReadOnlyEntries} maintain and that the
	 * configuration does not hold, without changing anything.
	 *
	 * @param home          the absolute, normalized harness home from the trust policy
	 * @param others        where each other harness keeps CAT's installation
	 * @param catLocks      the absolute directory of CAT's capacity locks
	 * @param readOnlyFiles the absolute files of the home folder that the harness's sessions may not change
	 * @return the missing entries keyed as {@link #installPermissions} keys them; empty when the configuration holds
	 * 	them all
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home}, {@code catLocks} or a file are relative
	 * @throws IOException              if the configuration cannot be read
	 */
	Map<String, List<String>> missingEntries(Path home, List<HarnessInstallation> others, Path catLocks,
		List<Path> readOnlyFiles) throws IOException;

	/**
	 * Returns the sentences that tell the user what entries that install added change beyond CAT, such as a setting
	 * that other projects share.
	 *
	 * @param home  the absolute, normalized harness home from the trust policy
	 * @param added the entries that this install added, as {@link #installPermissions},
	 *              {@link #installConsentedEntries}, {@link #installSandboxEntries} and
	 *              {@link #installReadOnlyEntries} returned them
	 * @return the sentences, which the installer reports as notices; empty when the entries need no explanation
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} is relative
	 * @throws IOException              if the configuration cannot be read
	 */
	List<String> describeAdded(Path home, Map<String, List<String>> added) throws IOException;

	/**
	 * Completes the harness's approval of CAT's hooks that the user gave, for a harness that asks the user to review a
	 * plugin's hooks before it runs them, and tells the user which hooks the harness will ask about. The harness's
	 * approval of a hook is the user's, so this adds none: a hook that the user has not approved stays for the harness
	 * to ask about. Install, update and repair call it after the permission and sandbox entries. A harness that is not
	 * reachable leaves the install successful and says nothing about the review that it may ask for.
	 *
	 * @param home      the absolute, normalized harness home from the trust policy
	 * @param installer the installer launcher in the version folder
	 * @param cli       runs the harness program
	 * @param replacer  replaces each configuration file that this call writes, retrying while Windows refuses the
	 *                  replacement
	 * @return the sentences that tell the user that the harness will ask for a review of hooks that hold no approval,
	 * 	which the installer reports as notices; no sentence for a harness that runs plugin hooks without a review, when
	 * 	every hook keeps the approval that the user gave, and when the harness could not be asked
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} or {@code installer} are relative
	 */
	List<String> refreshHookTrust(Path home, Path installer, HarnessCli cli, FileReplacer replacer);

	/**
	 * Groups the entries that install recorded by what they let the harness do, for the installer's report to a
	 * person. The items of a group of operations name the operations of {@code installer}, such as
	 * {@code installer install}, and the request server beside it, by its file name; an entry that names another
	 * program is in the group's entries only.
	 *
	 * @param recorded  the recorded entries, keyed as {@link #installPermissions} keys them
	 * @param installer the absolute path of the installer launcher that the entries name
	 * @return a group for each effect of each setting that holds a recorded entry, in no particular order
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code installer} is relative
	 * @throws IOException              if the launcher path cannot be named in an entry
	 */
	List<EntryGroup> describeEntries(Map<String, List<String>> recorded, Path installer) throws IOException;

	/**
	 * Returns the sentences that tell the user which recorded entries {@link #removePermissions} left in place
	 * because the user changed them after install added them. Called after {@link #removePermissions}.
	 *
	 * @param home  the absolute, normalized harness home from the trust policy
	 * @param added the entries that {@link #removePermissions} was asked to remove
	 * @return the sentences, empty when it removed every entry
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code home} is relative
	 * @throws IOException              if the configuration cannot be read
	 */
	List<String> describeRetained(Path home, Map<String, List<String>> added) throws IOException;

	/**
	 * Removes previously added entries that are still present, leaving everything else.
	 *
	 * @param home     the absolute, normalized harness home from the trust policy
	 * @param added    the entries that {@link #installPermissions}, {@link #installSandboxEntries} or
	 *                 {@link #installReadOnlyEntries} returned
	 * @param replacer replaces each configuration file that this call writes, retrying while Windows refuses the
	 *                 replacement
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the configuration cannot be changed
	 */
	void removePermissions(Path home, Map<String, List<String>> added, FileReplacer replacer) throws IOException;
}
