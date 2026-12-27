package com.holdmyspot.cat.codex.secrets;

import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.util.Map;

/**
 * Exposes the choice of a hook's sandbox that {@link CodexHookProcess} makes for the owner session.
 */
@FunctionalInterface
public interface CodexHookProcessAccess
{
	/**
	 * Returns the sandbox that the owner's Codex launches for a hook. On native Windows it starts from the program of
	 * the owner session's process, and elsewhere from the {@code codex} on the owner's {@code PATH}.
	 *
	 * @param platform         the platform that the hook runs on
	 * @param ownerEnvironment the environment whose {@code PATH} names the owner's Codex
	 * @param policy           the owner's command policy
	 * @param selection        the owner's settings that select the Windows sandbox implementation
	 * @param owner            the owner session's harness process
	 * @return the sandbox
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the executable cannot be found
	 * @throws PolicyRefusal        if the owner could replace the executable that the {@code PATH} names
	 */
	CodexHookProcess.Sandbox ownerSandbox(Platform platform, Map<String, String> ownerEnvironment,
		ParentPolicy policy, Map<String, String> selection, ProcessIdentity owner) throws IOException, PolicyRefusal;
}
