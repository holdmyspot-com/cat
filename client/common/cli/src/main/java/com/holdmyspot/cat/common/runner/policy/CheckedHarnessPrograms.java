package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The harness programs that CAT checked against the sandbox of the session that asked for a session. A CAT program that
 * starts another one passes it the files that it checked, so that the other one can start those files instead of
 * searching its search path, on which a program of the same name can be created after the check.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CheckedHarnessPrograms
{
	/**
	 * The start of the name of each environment variable through which {@link #passTo(Map)} gives a CAT program that this
	 * process starts the absolute path of a checked harness program. The name ends with the harness's command name in
	 * upper case. {@link #passTo(Map)} removes every variable whose name starts this way, so that a started program reads
	 * only what the starting thread holds.
	 */
	private static final String VARIABLE_PREFIX = "CAT_HARNESS_PROGRAM_";
	/**
	 * The calling thread's choices: the checked program of each chosen harness, keyed by the name of the environment
	 * variable that passes it on. Each map is immutable. A new thread holds the choices that its creating thread held
	 * when it created it.
	 */
	private static final InheritableThreadLocal<Map<String, Path>> CHOSEN = new InheritableThreadLocal<>()
	{
		@Override
		protected Map<String, Path> initialValue()
		{
			return Map.of();
		}
	};

	/**
	 * Chooses the program by which the calling thread, and each thread that it creates while the choice is open, passes a
	 * harness on to the CAT programs that it starts.
	 *
	 * @param harness the harness's command name
	 * @param program the absolute path of the checked program
	 * @return the choice, whose closing restores the choices that the thread held before
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is blank or {@code program} is not an absolute path
	 */
	public static Choice use(String harness, Path program)
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(program, "program").isAbsolute();
		return choose(Map.of(variable(harness), program));
	}

	/**
	 * Prepares the environment of a CAT program that this process starts, so that the program can read the calling
	 * thread's choices with {@link #passed(String, Map)} or take them over with {@link #usePassed(Map)}. Choices that the
	 * environment already passes and the thread does not hold are removed.
	 *
	 * @param environment the environment that the started program receives, which this method changes
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static void passTo(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		environment.keySet().removeIf(name -> name.startsWith(VARIABLE_PREFIX));
		CHOSEN.get().forEach((name, program) -> environment.put(name, program.toString()));
	}

	/**
	 * Chooses, as {@link #use(String, Path)} does, the programs that the process that started this one passed to it with
	 * {@link #passTo(Map)}.
	 *
	 * @param environment this process's environment
	 * @return the choice, whose closing changes nothing if the environment passes no program
	 * @throws NullPointerException     if {@code environment} is null
	 * @throws IllegalArgumentException if a passed program is not an absolute path
	 */
	public static Choice usePassed(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		Map<String, Path> passed = new HashMap<>();
		environment.forEach((name, program) ->
		{
			if (name.startsWith(VARIABLE_PREFIX))
				passed.put(name, absolute(program));
		});
		return choose(passed);
	}

	/**
	 * Returns the program that the process that started this one passed to it for a harness with {@link #passTo(Map)}.
	 *
	 * @param harness     the harness's command name
	 * @param environment this process's environment
	 * @return the program's absolute path, or empty if the environment passes none for the harness
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is blank or the passed program is not an absolute path
	 */
	public static Optional<Path> passed(String harness, Map<String, String> environment)
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(environment, "environment").isNotNull();
		return Optional.ofNullable(environment.get(variable(harness))).map(CheckedHarnessPrograms::absolute);
	}

	/**
	 * Prevents construction.
	 */
	private CheckedHarnessPrograms()
	{
	}

	/**
	 * Adds programs to the calling thread's choices.
	 *
	 * @param programs the programs, keyed as {@link #CHOSEN} is
	 * @return the choice, whose closing restores the choices that the thread held before
	 */
	private static Choice choose(Map<String, Path> programs)
	{
		Map<String, Path> previous = CHOSEN.get();
		Map<String, Path> chosen = new HashMap<>(previous);
		chosen.putAll(programs);
		CHOSEN.set(Map.copyOf(chosen));
		return () -> CHOSEN.set(previous);
	}

	/**
	 * Names the environment variable that passes a harness's program.
	 *
	 * @param harness the harness's command name
	 * @return the variable's name
	 */
	private static String variable(String harness)
	{
		return VARIABLE_PREFIX + harness.toUpperCase(Locale.ROOT);
	}

	/**
	 * Converts a passed program to its path.
	 *
	 * @param program the passed text
	 * @return the path
	 * @throws IllegalArgumentException if the text is not an absolute path
	 */
	private static Path absolute(String program)
	{
		Path path = Path.of(program);
		requireThat(path, "program").isAbsolute();
		return path;
	}

	/**
	 * A thread's choice of checked programs, which lasts until it is closed.
	 */
	@FunctionalInterface
	public interface Choice extends AutoCloseable
	{
		@Override
		void close();
	}
}
