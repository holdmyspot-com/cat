package com.holdmyspot.cat.codex.installer;

/**
 * How the user adds to Codex's sandbox the read entries that keep sandboxed commands from writing folders, as
 * {@link CodexIntegration#denialRepair} tells it from the user's {@code config.toml}.
 */
public enum DenialRepair
{
	/**
	 * Installing CAT on top of the installed version adds the entries to the permission profile that
	 * {@code config.toml} selects and defines, whether the agent or the user in a terminal runs the install.
	 */
	INSTALL,
	/**
	 * Installing CAT adds the entries to the permission profile of CAT's that extends the built-in profile that
	 * {@code config.toml} selects, once the user allows install to create that profile. Install asks for that permission
	 * wherever it runs, and refuses without it.
	 */
	INSTALL_WITH_PROFILE,
	/**
	 * Installing CAT adds the entries to the permission profile of CAT's that it creates in place of the
	 * {@code sandbox_mode} that {@code config.toml} sets, once the user allows it. Only an install in a terminal asks for
	 * that permission; an install that cannot ask goes on without the profile.
	 */
	TERMINAL_INSTALL_WITH_PROFILE,
	/**
	 * Installing CAT does not add the entries, so the user adds them to the permission profile that the sessions use.
	 */
	PROFILE_CHANGE
}
