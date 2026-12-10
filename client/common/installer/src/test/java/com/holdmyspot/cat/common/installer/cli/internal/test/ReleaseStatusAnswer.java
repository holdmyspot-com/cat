package com.holdmyspot.cat.common.installer.cli.internal.test;

import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.fakes.test.ExitedProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Answers the check that an install runs on the release that it installed: the release's installer launcher run with
 * the read-only {@code status} operation. A test whose installed release has no installer that can start answers the
 * check with the result that a healthy installer prints, naming the release by its version folder.
 */
final class ReleaseStatusAnswer
{
	/**
	 * Prevents instantiation.
	 */
	private ReleaseStatusAnswer()
	{
	}

	/**
	 * Returns the answer of a healthy installer when the command is the check of a release.
	 *
	 * @param command the command line that the process builder describes
	 * @return the exited process whose output is the installer's result, or empty when the command is not a check
	 */
	static Optional<Process> answer(List<String> command)
	{
		if (command.isEmpty() || !command.getLast().equals("status"))
			return Optional.empty();
		for (String argument : command)
		{
			Path path = Path.of(argument);
			if (path.isAbsolute() && path.getParent() != null && path.getParent().getFileName() != null &&
				path.getParent().getFileName().toString().equals("bin") &&
				path.getFileName().toString().startsWith("installer"))
			{
				String version = path.getParent().getParent().getFileName().toString();
				return Optional.of(new ExitedProgram(new CommandResult(0, "{\"result\":\"installed\",\"version\":\"" +
					version + "\",\"consistent\":true}\n")));
			}
		}
		return Optional.empty();
	}
}
