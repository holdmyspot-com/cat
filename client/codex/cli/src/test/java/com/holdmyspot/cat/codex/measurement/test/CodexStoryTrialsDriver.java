package com.holdmyspot.cat.codex.measurement.test;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.measurement.test.AuthorTrialsDriver;
import com.holdmyspot.cat.common.optimizer.measurement.test.TrialFormat;
import com.holdmyspot.cat.common.optimizer.port.SessionStoryExpander;
import java.util.Arrays;
import java.util.Map;

/**
 * Runs Codex evaluator trials author sessions of the story format, from a tree whose protocol asks for it. The
 * protocol expands stories through the session port, as selection's Codex harness does.
 *
 * @see AuthorTrialsDriver
 */
public final class CodexStoryTrialsDriver
{
	/**
	 * Prevents instantiation.
	 */
	private CodexStoryTrialsDriver()
	{
	}

	/**
	 * Runs the driver.
	 *
	 * @param args the driver's options
	 */
	public static void main(String[] args)
	{
		CodexDriverHarness harness = new CodexDriverHarness(Pause::sleeping);
		System.exit(AuthorTrialsDriver.run(Arrays.asList(args),
			Platform.current().environment(System.getenv()), harness, TrialFormat.STORY,
			(json, port) -> new EvaluatorTrialsProtocol(json, Map.of(harness.name(), new SessionStoryExpander(port))),
			System.out, System.err));
	}
}
