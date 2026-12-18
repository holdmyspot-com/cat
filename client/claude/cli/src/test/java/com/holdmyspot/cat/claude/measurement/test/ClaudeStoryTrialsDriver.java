package com.holdmyspot.cat.claude.measurement.test;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.measurement.test.AuthorTrialsDriver;
import com.holdmyspot.cat.common.optimizer.measurement.test.TrialFormat;
import com.holdmyspot.cat.common.optimizer.port.SessionStoryExpander;
import java.util.Arrays;
import java.util.Map;

/**
 * Runs Claude Code evaluator trials author sessions of the story format, from a tree whose protocol asks for it. The
 * protocol expands stories through the session port, as selection's Claude Code harness does.
 *
 * @see AuthorTrialsDriver
 */
public final class ClaudeStoryTrialsDriver
{
	/**
	 * Prevents instantiation.
	 */
	private ClaudeStoryTrialsDriver()
	{
	}

	/**
	 * Runs the driver.
	 *
	 * @param args the driver's options
	 */
	public static void main(String[] args)
	{
		ClaudeDriverHarness harness = new ClaudeDriverHarness(Pause::sleeping);
		System.exit(AuthorTrialsDriver.run(Arrays.asList(args),
			Platform.current().environment(System.getenv()), harness, TrialFormat.STORY,
			(json, port) -> new EvaluatorTrialsProtocol(json, Map.of(harness.name(), new SessionStoryExpander(port))),
			System.out, System.err));
	}
}
