package com.holdmyspot.cat.common.fakes.test;

/**
 * The names that an earlier release used for the class of a login. Production no longer declares, records or reports
 * a class, so these literals appear only to show that old input is refused or that an old record still loads.
 */
public final class RetiredNames
{
	/**
	 * The retired command-line option that declared the class of a login, which every command now refuses as unknown.
	 */
	public static final String OPTION = "--gateway-login-class";
	/**
	 * The retired field that an earlier release stored in a record with the class of a login, which reading ignores.
	 */
	public static final String RECORD_FIELD = "login_class";
	/**
	 * The retired field that a session request carried with the class of a login.
	 */
	public static final String REQUEST_FIELD = "gateway_login_class";
	/**
	 * The retired environment variable that carried the class of a login to a hook.
	 */
	public static final String HOST_VARIABLE = "CAT_HOST_LOGIN";

	/**
	 * Prevents construction.
	 */
	private RetiredNames()
	{
	}
}
