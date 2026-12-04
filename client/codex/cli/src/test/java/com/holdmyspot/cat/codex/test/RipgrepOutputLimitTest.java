package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.RipgrepOutputLimit;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Verifies that {@code run-part} cuts the lines of an {@code rg} search that runs in PowerShell.
 */
public final class RipgrepOutputLimitTest
{
	/**
	 * Creates a test instance.
	 */
	public RipgrepOutputLimitTest()
	{
	}

	/**
	 * Verifies that a command that is one search runs with each line cut to its first 500 bytes.
	 */
	@Test
	public void searchCutsLongLines()
	{
		requireThat(RipgrepOutputLimit.limitedCommand("\n  rg -n 'a b' src\n"), "limitedCommand").
			isEqualTo(Optional.of("rg --max-columns=500 --max-columns-preview -n 'a b' src"));
		requireThat(RipgrepOutputLimit.limitedCommand("rg -- --help"), "pattern").
			isEqualTo(Optional.of("rg --max-columns=500 --max-columns-preview -- --help"));
	}

	/**
	 * Verifies that a command that does more than one search, asks for help, or runs another program runs unchanged.
	 */
	@Test
	public void otherCommandsRunUnchanged()
	{
		for (String command : List.of("rg needle | Select-Object -First 5", "rg needle > found.txt", "rg --help",
			"rg -V", "rga needle", "Get-ChildItem", "Get-Date; rg needle"))
		{
			requireThat(RipgrepOutputLimit.limitedCommand(command), "limitedCommand").withContext(command, "command").
				isEqualTo(Optional.empty());
		}
	}
}
