package com.holdmyspot.cat.common.runner.launcher;

/**
 * The runner options that a launch from a session may not pass.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class RunnerArguments
{
	/**
	 * The runner option with which CAT starts the runner of a requested conversation, so that a turn that fails while
	 * the harness keeps running does not end the session.
	 */
	public static final String CONTINUE_AFTER_FAILED_TURN_OPTION = "--continue-after-failed-turn";
	/**
	 * The runner option that gives the nested session the identifier, and so the directory, of a reusable slot.
	 */
	public static final String SLOT_ID_OPTION = "--slot-id";
	/**
	 * The runner option with which a server starts the runner of a launch that resumes a harness session, in the
	 * retained nested session that records the session, which the runner continues rather than start a new one.
	 */
	public static final String RESUME_SLOT_OPTION = "--resume-slot";
	/**
	 * The broker-only per-spawn startup permit presented before a runner mutates a managed slot.
	 */
	public static final String STARTUP_PERMIT_OPTION = "--startup-permit";
	/**
	 * The broker-only option that adds a current parent read restriction when continuing a retained session.
	 */
	public static final String INHERITED_DENY_READ_OPTION = "--inherited-deny-read";
	/**
	 * The launch option that denies the session reading a file or directory that CAT hides for its own purposes, such as
	 * the host project of a prompt optimizer's trial. The session still reads what the launch gives it from inside such a
	 * path, such as its evidence. A session request can name such a path, so it only adds a restriction: it never opens
	 * anything that {@code --deny-read} or the asking session's sandbox denies.
	 */
	public static final String CAT_DENY_READ_OPTION = "--cat-deny-read";
	/**
	 * The launch option that denies the session reading a folder that CAT's request server or broker chose, such as a
	 * results folder, except for what CAT gives the session from inside it, such as its evidence, even where another
	 * denial covers the folder. The server and broker alone name it: no session request and no harness session may.
	 */
	public static final String CAT_FOLDER_DENY_READ_OPTION = "--cat-folder-deny-read";
	/**
	 * The broker-only option that denies the session reading a login or key file that CAT denied the session that
	 * requested it, and that no {@code --deny-read} named there. The session's copies leave the file out. By itself, it
	 * makes those copies leave Git data out only if the file lies inside a folder that they are made from, whereas
	 * {@code --deny-read} does so wherever its path is. The broker alone names it.
	 */
	public static final String CAT_LOGIN_DENY_READ_OPTION = "--cat-login-deny-read";
	/**
	 * The launch option that resumes a harness session that an interrupted nested session of the launch's server
	 * recorded.
	 */
	public static final String RESUME_OPTION = "--resume";
	/**
	 * The launch option that states that the session belongs to the held-out part, so that a request server or run
	 * runs it in a slot of the held-out part.
	 */
	public static final String HELD_OUT_OPTION = "--held-out";
	/**
	 * The launch option that states that a prompt optimizer requests the session as a trial, evaluator or other session
	 * of a campaign, which a request server or a nested session's runner refuses while the requesting session has no
	 * sandbox.
	 */
	public static final String OPTIMIZER_SESSION_OPTION = "--optimizer-session";
	/**
	 * The launch option that holds the file or directory that each link of the session's project leads to outside the
	 * project read-only for the session, whatever its caller's permissions are. Without it, the session reaches such a
	 * target as its caller does.
	 */
	public static final String READ_ONLY_LINKS_OPTION = "--read-only-links";
	/**
	 * The launch option that leaves out of the session's copy of the project every file and folder that the project's Git
	 * ignore rules ignore. Without it, the copy keeps them, because a project's trial may need an ignored fixture. A
	 * project without a {@code .git} entry at its root has no ignore rules, so the copy keeps all of it. A session that
	 * continues an earlier session does not copy its project again, so it cannot name the option.
	 */
	public static final String SKIP_GITIGNORED_OPTION = "--skip-gitignored";
	/**
	 * The launch option that names an existing folder, by its absolute path, which the session uses as its harness home
	 * in place of the isolated home's harness folder. The runner writes nothing into the folder and never removes it.
	 */
	public static final String HARNESS_HOME_OPTION = "--harness-home";
	/**
	 * The launch option that names a directory of the {@code --workspace} copy, by its path relative to the workspace
	 * written with {@code /}, whose programs the session puts first on its agent's command search path. Without it,
	 * the agent keeps the command search path that the session would give it.
	 */
	public static final String STUB_DIRECTORY_OPTION = "--stub-directory";
	/**
	 * The launch option that names a file holding one JSON object, a JSON schema that the session's harness holds each
	 * answer of the session to, so that the model cannot end a turn with an answer that the schema refuses. Without it,
	 * the answers are free.
	 */
	public static final String ANSWER_SCHEMA_OPTION = "--answer-schema";
	/**
	 * The launch option with which a request server, or a nested session's runner, names the project folder of a
	 * requesting session whose commands run in a sandbox, by its absolute path. A runner that restricts the project
	 * files of such a requester's sessions then refuses a session whose project files that can make its harness run
	 * programs differ from those of that folder.
	 */
	public static final String SANDBOXED_REQUESTER_PROJECT_OPTION = "--sandboxed-requester-project";
	/**
	 * The launch option with which a request server, or a nested session's runner, names by its real path the folder that
	 * the request's {@code --project} folder is a copy of. The session then reads no copy of a key file that lies in that
	 * folder.
	 */
	public static final String ORIGINAL_PROJECT_OPTION = "--original-project";
	/**
	 * The launch option that does for the {@code --workspace} folder what {@value #ORIGINAL_PROJECT_OPTION} does for the
	 * {@code --project} folder.
	 */
	public static final String ORIGINAL_WORKSPACE_OPTION = "--original-workspace";
	/**
	 * The launch option that selects one project directory whose link declarations are returned as result data.
	 */
	public static final String RESULT_PROJECT_LINKS_OPTION = "--result-project-links";
	/**
	 * The runner option that a nested session's runner passes to the runner of each session that its session requests,
	 * beside its own launch's source home. The requested session's runner then takes the source home from
	 * its parent runner rather than from a requester, so it does not check it against its bound: that bound is the
	 * nested session's policy, which denies the nested session's commands the source home's secret files by design.
	 */
	public static final String INHERITED_SOURCE_HOME_OPTION = "--inherited-source-home";

	/**
	 * Prevents construction.
	 */
	private RunnerArguments()
	{
	}
}
