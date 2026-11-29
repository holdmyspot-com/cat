package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the launcher that {@code npm install --global @openai/codex} puts on {@code PATH}: a symbolic link named
 * {@code codex} in the folder of global commands, to the package's {@code bin/codex.js}, a script that starts with
 * {@code #!/usr/bin/env node} and that starts the native Codex executable of the package.
 */
public final class NpmCodexLauncher
{
	/**
	 * The first line of the package's script.
	 */
	public static final String SHEBANG = "#!/usr/bin/env node";

	/**
	 * Prevents instantiation.
	 */
	private NpmCodexLauncher()
	{
	}

	/**
	 * Writes the package and the link to its script.
	 *
	 * @param commands the folder of global commands, which holds the link and is created if it does not exist
	 * @param packages the folder that holds the installed packages, which is created if it does not exist
	 * @return the link, named {@code codex}, that {@code PATH} finds
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be written
	 */
	public static Path install(Path commands, Path packages) throws IOException
	{
		requireThat(commands, "commands").isNotNull();
		requireThat(packages, "packages").isNotNull();
		Path script = Files.createDirectories(packages.resolve("@openai/codex/bin")).resolve("codex.js");
		Files.writeString(script, SHEBANG + "\nimport \"../vendor/codex.js\";\n");
		requireThat(script.toFile().setExecutable(true), "setExecutable").isTrue();
		Files.createDirectories(commands);
		Path link = commands.resolve("codex");
		Files.deleteIfExists(link);
		return Files.createSymbolicLink(link, commands.relativize(script));
	}
}
