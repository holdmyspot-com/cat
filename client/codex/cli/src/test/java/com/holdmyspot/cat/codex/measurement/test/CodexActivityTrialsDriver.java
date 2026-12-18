package com.holdmyspot.cat.codex.measurement.test;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.measurement.test.AuthorTrialsDriver;
import com.holdmyspot.cat.common.optimizer.measurement.test.TrialFormat;
import java.util.Arrays;

/**
 * Runs Codex evaluator trials author sessions of the activity format, from a tree whose protocol asks for it.
 *
 * @see AuthorTrialsDriver
 */
public final class CodexActivityTrialsDriver
{
	/**
	 * Prevents instantiation.
	 */
	private CodexActivityTrialsDriver()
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
		System.exit(AuthorTrialsDriver.run(Arrays.asList(args), Platform.current().environment(System.getenv()),
			harness, TrialFormat.ACTIVITY, (json, _) -> new EvaluatorTrialsProtocol(json),
			System.out, System.err));
	}
}
