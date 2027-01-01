package com.holdmyspot.cat.common;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The production implementation of {@link ToolScope}.
 */
public final class MainToolScope extends AbstractToolScope
{
	/**
	 * Creates a tool scope with explicit process and session values.
	 *
	 * @param parent the owned process scope
	 * @param environment the session environment
	 * @param harnesses the supported harnesses in consultation order
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @throws NullPointerException if any argument is null
	 */
	public MainToolScope(JvmScope parent, Map<String, String> environment, List<SessionHarness> harnesses,
		Consumer<String> linkNotices)
	{
		this(parent, environment, harnesses, SessionIgnore.GIT_PROCESS, linkNotices);
	}

	/**
	 * Creates a tool scope whose session directory decides what to add to the project's {@code .gitignore} from the
	 * answers that a given Git gives.
	 *
	 * @param parent           the owned process scope
	 * @param environment      the session environment
	 * @param harnesses        the supported harnesses in consultation order
	 * @param git              answers what Git ignores in the project
	 * @param linkNotices      receives what opening the session directory says about the links that it removed there
	 * @throws NullPointerException if any argument is null
	 */
	MainToolScope(JvmScope parent, Map<String, String> environment, List<SessionHarness> harnesses,
		SessionIgnore.GitQueries git, Consumer<String> linkNotices)
	{
		super(parent, environment, harnesses, git, linkNotices);
	}
}
