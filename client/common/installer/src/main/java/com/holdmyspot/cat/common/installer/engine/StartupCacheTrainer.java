package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.RuntimeRequirement;
import com.holdmyspot.cat.common.runner.StartupCache;
import com.holdmyspot.cat.common.installer.engine.StartupCacheReport.Launch;
import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import com.holdmyspot.cat.common.installer.secrets.StartupCacheTrainerAccess;
import com.holdmyspot.cat.common.installer.secrets.StartupCacheTrainerSecrets;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Writes the {@link StartupCache startup cache} of each plugin directory that an operation activated, so that the
 * plugin's programs start faster, and then the directory's {@link LauncherArgumentFile argument file}, which its
 * launchers pass Java.
 * <p>
 * Java accepts a cache only for the module path that it was trained with, so each plugin directory is trained where
 * it was placed: one launch of its session-start program through the plugin's {@code bin/java} wrapper, which
 * passes the same Java options and module path as the plugin's launchers, records what the program loads, and a
 * second launch writes the cache from that record. Java also accepts a cache only for the runtime image that trained
 * it, and the wrapper runs the plugin's own {@code bin/runtime}, which is the runtime that is to run the plugin. Only
 * the wrapper of an older release reads a runtime binding, which the installer writes for it to name that same
 * folder. The program runs against a scratch home, temporary folder and project that are removed afterwards, with an
 * environment that holds nothing of the caller's except its program search path. A plugin directory that cannot be
 * trained keeps no cache and no partial file, and its launchers start without one. Ordinary training misses do not
 * fail the operation; an invalid training description or a cache or training scratch folder that cannot be removed is
 * reported. A process with administrative rights trains nothing, so that the plugin's program never runs with those
 * rights.
 * <p>
 * Java can leave part of a cache out, or reject it, and still run the program, only slower. So the training keeps its
 * launches' output, with Java's log of what it does with the cache, in {@link StartupCache#LOG}, and after it wrote the
 * cache it runs the program once more from it, against scratch folders of its own. The result carries a warning when
 * that output says that something is wrong with the cache, as {@link StartupCacheReport} decides, or when the cache
 * could not be written or checked. A log or a check run that fails does not fail the operation. The trainer also gives
 * each warning to the operation's {@link StartupCacheWarnings}, including the warning of a training that throws.
 * <p>
 * Each launch passes {@link StartupCache#LOGGING_OPTION}, which follows the wrapper's options that switch that logging
 * off. Java logs some messages while it reads an option, before it reads this one, so the plugin's {@code java} wrapper
 * also turns the logging on before its other options. Only these launches log the cache: the plugin's launchers keep
 * that logging off.
 */
public final class StartupCacheTrainer
{
	/**
	 * The members of the training description.
	 */
	private static final Set<String> MEMBERS = Set.of("format", "arguments", "plugin_root_variable", "input");
	/**
	 * The form of an environment variable's name.
	 */
	private static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
	/**
	 * The variables that a Windows program needs to start, which the training copies from the caller.
	 */
	private static final List<String> WINDOWS_VARIABLES = List.of("SystemRoot", "SystemDrive", "ComSpec", "PATHEXT",
		"windir");
	/**
	 * The permissions of an argument file, where the file system records them: those of the plugin's other data files.
	 */
	private static final Set<PosixFilePermission> ARGUMENT_FILE_MODE = PosixFilePermissions.fromString("rw-r--r--");
	private final Path scratch;
	private final Duration timeout;
	private final BooleanSupplier elevated;
	private final TreeDeleter deleteTree;
	private final Waiting waiting;
	private final StartupCacheWarnings warnings;

	static
	{
		StartupCacheTrainerSecrets.setStartupCacheTrainerAccess(new StartupCacheTrainerAccess()
		{
			@Override
			public StartupCacheTrainer create(Path scratch, Duration timeout, BooleanSupplier elevated,
				TreeDeleter deleteTree, Waiting waiting, StartupCacheWarnings warnings)
			{
				return new StartupCacheTrainer(scratch, timeout, elevated, deleteTree, waiting, warnings);
			}

			@Override
			public void cleanUp(boolean written, Path cacheDirectory, Path work, TreeDeleter deleteTree,
				Waiting waiting) throws IOException
			{
				StartupCacheTrainer.cleanUp(written, cacheDirectory, work, deleteTree, waiting);
			}

			@Override
			public OptionalInt awaitLaunch(Process process, Duration timeout) throws IOException, InterruptedException
			{
				return StartupCacheTrainer.awaitLaunch(process, timeout);
			}
		});
	}

	/**
	 * Creates a trainer.
	 *
	 * @param scratch  the directory below which each training launch gets its scratch folders, which is created when
	 *                 absent
	 * @param timeout  the longest time that each of a training's three Java launches may take before it is stopped
	 * @param elevated tells whether this process runs with administrative rights, such as
	 *                 {@link ProcessElevation#isElevated()}
	 * @param waiting  creates pauses between required final cleanup attempts and between the attempts to start the
	 *                 plugin's {@code java} wrapper
	 * @param warnings keeps the warning of each training for the operation that trains
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code timeout} is not positive
	 */
	public StartupCacheTrainer(Path scratch, Duration timeout, BooleanSupplier elevated, Waiting waiting,
		StartupCacheWarnings warnings)
	{
		this(scratch, timeout, elevated, StateFiles::delete, waiting, warnings);
	}

	/**
	 * Creates a trainer with the file-removal operation that it uses to retire its cache and scratch trees.
	 *
	 * @param scratch    the directory below which each training launch gets its scratch folders, which is created when
	 *                   absent
	 * @param timeout    the longest time that each of a training's three Java launches may take before it is stopped
	 * @param elevated   tells whether this process runs with administrative rights
	 * @param deleteTree removes a cache or scratch tree
	 * @param waiting    creates pauses between required final cleanup attempts and between the attempts to start the
	 *                   plugin's {@code java} wrapper
	 * @param warnings   keeps the warning of each training for the operation that trains
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code timeout} is not positive
	 */
	private StartupCacheTrainer(Path scratch, Duration timeout, BooleanSupplier elevated, TreeDeleter deleteTree,
		Waiting waiting, StartupCacheWarnings warnings)
	{
		requireThat(scratch, "scratch").isNotNull();
		requireThat(timeout, "timeout").isGreaterThan(Duration.ZERO);
		requireThat(elevated, "elevated").isNotNull();
		requireThat(deleteTree, "deleteTree").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(warnings, "warnings").isNotNull();
		this.scratch = scratch.toAbsolutePath().normalize();
		this.timeout = timeout;
		this.elevated = elevated;
		this.deleteTree = deleteTree;
		this.waiting = waiting;
		this.warnings = warnings;
	}

	/**
	 * Replaces a plugin directory's startup cache with one trained at the directory's location, and checks it by running
	 * the program from it. When this process runs with administrative rights, the plugin has no training description, or
	 * a launch that records or writes the cache fails or takes too long, the directory is left without a cache. An
	 * invalid description or a failed cache or training scratch removal is reported. An earlier log is removed with the
	 * earlier cache, and the directory has a log only when a launch was to run.
	 * <p>
	 * The directory's argument file of an earlier training is removed first. Once the cache is in place or given up, a
	 * new one is written for the directory's real location, when the directory holds its template and the location can
	 * be written in it, even by a process with administrative rights. A training that throws writes none.
	 *
	 * @param plugin the plugin directory
	 * @return whether the cache was written and what the installer reports about it
	 * @throws NullPointerException if {@code plugin} is null
	 * @throws IOException          if the training description is invalid, a cache or training scratch folder cannot be
	 *                              removed, or the argument file cannot be removed or written
	 */
	public TrainingResult train(Path plugin) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		StartupCacheReport report = new StartupCacheReport();
		Path log = plugin.resolve(StartupCache.LOG);
		try
		{
			// The file of an earlier training passes Java the cache that this training replaces
			Files.deleteIfExists(plugin.resolve(LauncherArgumentFile.PATH));
			boolean written = replaceCache(plugin, report);
			writeArgumentFile(plugin);
			return new TrainingResult(written, report.warning(log));
		}
		finally
		{
			// A training that throws returns no result, and a step after this one can fail
			warnings.add(report, log);
		}
	}

	/**
	 * Writes a plugin directory's argument file, as {@link #train(Path)} describes.
	 *
	 * @param plugin the plugin directory, which holds no argument file
	 * @throws IOException if the template cannot be read, or the file cannot be written
	 */
	private void writeArgumentFile(Path plugin) throws IOException
	{
		Path template = plugin.resolve(LauncherArgumentFile.TEMPLATE);
		if (Files.notExists(template, NOFOLLOW_LINKS))
			return;
		Path bin = plugin.resolve(PluginDirectory.BIN).toRealPath();
		boolean hasStartupCache = Files.isRegularFile(plugin.resolve(StartupCache.FILE), NOFOLLOW_LINKS);
		Optional<String> content = LauncherArgumentFile.content(Files.readString(template, UTF_8), bin, hasStartupCache,
			Platform.current());
		if (content.isPresent())
		{
			StateFiles.replace(bin.resolve(LauncherArgumentFile.PATH.getFileName()), content.get().getBytes(UTF_8),
				ARGUMENT_FILE_MODE, FileReplacer.retrying(waiting));
		}
	}

	/**
	 * Replaces a plugin directory's startup cache, as {@link #train(Path)} describes.
	 *
	 * @param plugin the plugin directory
	 * @param report receives what is wrong with the cache
	 * @return {@code true} if the cache was written
	 * @throws IOException if the training description is invalid or a cache or training scratch folder cannot be
	 *                     removed
	 */
	private boolean replaceCache(Path plugin, StartupCacheReport report) throws IOException
	{
		Path cacheDirectory = plugin.resolve(StartupCache.DIRECTORY);
		deleteTree.delete(cacheDirectory);
		boolean written = false;
		IOException descriptionFailure = null;
		RuntimeException programmingFailure = null;
		Path work = null;
		try
		{
			boolean elevatedProcess = elevated.getAsBoolean();
			Path description = plugin.resolve(StartupCache.TRAINING);
			if (!elevatedProcess)
			{
				boolean descriptionExists = Files.exists(description, NOFOLLOW_LINKS);
				if (descriptionExists)
				{
					try
					{
						Training training = Training.read(description);
						try
						{
							TrainingLog log = new TrainingLog(plugin.resolve(StartupCache.LOG), report);
							log.create();
							work = StateFiles.createTemporaryDirectory(scratch, "training-");
							written = writeCache(plugin, training, work, log);
							if (written)
								check(plugin, training, log);
						}
						catch (IOException e)
						{
							// The cache only makes the programs start faster, so the operation goes on without it
							report.addFailure("CAT could not write the cache: " + FailureText.describe(e) + ".");
						}
						catch (InterruptedException _)
						{
							Thread.currentThread().interrupt();
						}
					}
					catch (IOException failure)
					{
						descriptionFailure = failure;
					}
				}
			}
		}
		catch (RuntimeException failure)
		{
			programmingFailure = failure;
		}

		IOException cleanupFailure = null;
		try
		{
			cleanUp(written, cacheDirectory, work, deleteTree, waiting);
		}
		catch (IOException failure)
		{
			cleanupFailure = failure;
		}
		if (descriptionFailure != null)
		{
			if (cleanupFailure != null)
				descriptionFailure.addSuppressed(cleanupFailure);
			throw descriptionFailure;
		}
		if (programmingFailure != null)
		{
			if (cleanupFailure != null)
				programmingFailure.addSuppressed(cleanupFailure);
			throw programmingFailure;
		}
		if (cleanupFailure != null)
			throw cleanupFailure;
		return written;
	}

	/**
	 * Records what the program loads and writes the cache from that record.
	 *
	 * @param plugin   the plugin directory, which holds no cache
	 * @param training the plugin's training description
	 * @param work     the training's scratch folder
	 * @param log      runs the launches and keeps their output
	 * @return {@code true} if the cache was written; otherwise the log's report says why
	 * @throws IOException          if a launch cannot be prepared or started, or the cache cannot be moved into place
	 * @throws InterruptedException if the thread is interrupted while a launch runs
	 */
	private boolean writeCache(Path plugin, Training training, Path work, TrainingLog log)
		throws IOException, InterruptedException
	{
		Path configuration = work.resolve("tmp").resolve("session-start.aotconf");
		TrainingLaunch recording = plan(plugin, training, work, List.of(StartupCache.LOGGING_OPTION,
			"-XX:AOTMode=record", "-XX:AOTConfiguration=" + configuration), System.getenv(), Platform.current());
		prepare(recording, training);
		OptionalInt recorded = log.run(Launch.RECORD, recording);
		if (!succeeded(recorded, Files.isRegularFile(configuration, NOFOLLOW_LINKS)))
		{
			log.report.addFailure("CAT could not write the cache: the launch that records what the program loads " +
				ending(recorded) + ".");
			return false;
		}

		Path cacheDirectory = plugin.resolve(StartupCache.DIRECTORY);
		Files.createDirectories(cacheDirectory);
		Path partial = partialCache(cacheDirectory);
		TrainingLaunch writing = plan(plugin, training, work, List.of(StartupCache.LOGGING_OPTION,
			"-XX:AOTMode=create", "-XX:AOTConfiguration=" + configuration, "-XX:AOTCache=" + partial), System.getenv(),
			Platform.current());
		OptionalInt created = log.run(Launch.CREATE, writing);
		if (!succeeded(created, Files.isRegularFile(partial, NOFOLLOW_LINKS)))
		{
			log.report.addFailure("CAT could not write the cache: the launch that writes it " + ending(created) + ".");
			return false;
		}
		Files.move(partial, plugin.resolve(StartupCache.FILE), StandardCopyOption.ATOMIC_MOVE);
		return true;
	}

	/**
	 * Runs the program once from the finished cache, against scratch folders that nothing else has used, so that the log
	 * holds what Java says about the cache when it uses it. A training without a log runs no check, because only the
	 * log shows what Java says. Every failure goes into the log's report.
	 *
	 * @param plugin   the plugin directory, which holds the cache
	 * @param training the plugin's training description
	 * @param log      runs the launch and keeps its output
	 * @throws InterruptedException if the thread is interrupted while the program runs
	 */
	private void check(Path plugin, Training training, TrainingLog log) throws InterruptedException
	{
		if (!log.created)
			return;
		Path work = null;
		try
		{
			work = StateFiles.createTemporaryDirectory(scratch, "check-");
			TrainingLaunch checking = plan(plugin, training, work, List.of(StartupCache.LOGGING_OPTION),
				System.getenv(), Platform.current());
			prepare(checking, training);
			OptionalInt status = log.run(Launch.CHECK, checking);
			// The check run has no file to write
			if (!succeeded(status, true))
				log.report.addFailure("The check run " + ending(status) + ".");
		}
		catch (IOException e)
		{
			log.report.addFailure("CAT could not run the check of the cache: " + FailureText.describe(e) + ".");
		}
		finally
		{
			if (work != null)
			{
				try
				{
					cleanUp(true, plugin.resolve(StartupCache.DIRECTORY), work, deleteTree, waiting);
				}
				catch (IOException e)
				{
					log.report.addFailure("The check run's scratch folder " + work + " could not be removed: " +
						FailureText.describe(e) + ".");
				}
			}
		}
	}

	/**
	 * Creates the scratch folders and the standard input that a launch needs.
	 *
	 * @param launch   the launch
	 * @param training the plugin's training description
	 * @throws IOException if they cannot be created
	 */
	private static void prepare(TrainingLaunch launch, Training training) throws IOException
	{
		for (Path directory : launch.directories())
			Files.createDirectory(directory);
		Files.writeString(launch.input(), training.input(), UTF_8);
	}

	/**
	 * Says how a launch that did not do what it was to do ended.
	 *
	 * @param status the status that the launch ended with, or empty if it did not end within the time limit
	 * @return the words that follow the launch's name in a sentence
	 */
	private String ending(OptionalInt status)
	{
		if (status.isEmpty())
			return "did not end within " + timeout.toSeconds() + " seconds";
		if (status.getAsInt() != 0)
			return "ended with status " + status.getAsInt();
		return "wrote no file";
	}

	/**
	 * Returns the file that the cache is written to before it is moved into place.
	 *
	 * @param cacheDirectory the plugin's cache folder
	 * @return the file
	 */
	private static Path partialCache(Path cacheDirectory)
	{
		return cacheDirectory.resolve(StartupCache.FILE.getFileName() + ".partial");
	}

	/**
	 * Plans one Java launch of a training: the plugin's {@code java} wrapper with the launch's options and the training's
	 * arguments, in an environment that holds the caller's program search path, the variables that Windows programs need
	 * to start, a scratch home and temporary folder, a Git ceiling at the scratch folder, and the plugin directory in the
	 * plugin's variable.
	 * <p>
	 * The scratch folders lie below {@code work}: {@code home}, {@code tmp} and {@code project}, which is the launch's
	 * working directory, and the file {@code input}, which the launch reads its standard input from.
	 *
	 * @param plugin   the plugin directory
	 * @param training the plugin's training description
	 * @param work     the training's scratch folder
	 * @param options  the Java options of this launch
	 * @param caller   the caller's environment
	 * @param platform the platform that the launch is on
	 * @return the launch
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static TrainingLaunch plan(Path plugin, Training training, Path work, List<String> options,
		Map<String, String> caller, Platform platform)
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(training, "training").isNotNull();
		requireThat(work, "work").isNotNull();
		requireThat(options, "options").isNotNull();
		requireThat(caller, "caller").isNotNull();
		requireThat(platform, "platform").isNotNull();

		Path home = work.resolve("home");
		Path temporary = work.resolve("tmp");
		Path project = work.resolve("project");
		Map<String, String> environment = new HashMap<>();
		List<String> copied = new ArrayList<>(List.of("PATH"));
		if (platform.isWindows())
			copied.addAll(WINDOWS_VARIABLES);
		for (Map.Entry<String, String> entry : caller.entrySet())
		{
			for (String name : copied)
			{
				if (entry.getKey().equalsIgnoreCase(name))
					environment.put(entry.getKey(), entry.getValue());
			}
		}
		environment.putAll(HarnessEnvironment.homeVariables(home, platform));
		for (String name : List.of("TMPDIR", "TMP", "TEMP"))
			environment.put(name, temporary.toString());
		HarnessEnvironment.preventGitDiscoveryAbove(environment, work);
		environment.put(training.rootVariable(), plugin.toString());

		String wrapper = "java";
		if (platform.isWindows())
			wrapper = "java.cmd";
		List<String> command = new ArrayList<>();
		command.add(plugin.resolve(PluginDirectory.BIN).resolve(wrapper).toString());
		command.addAll(options);
		command.addAll(training.arguments());
		return new TrainingLaunch(List.copyOf(command), Map.copyOf(environment), project, work.resolve("input"),
			List.of(home, temporary, project));
	}

	/**
	 * Decides whether a Java launch of a training did what the training needs.
	 *
	 * @param status        the status that the launch ended with, or empty if it did not end within the time limit
	 * @param outputWritten {@code true} if the launch wrote the file that it is to write
	 * @return {@code true} if the launch ended in time with status 0 and wrote its file
	 * @throws NullPointerException if {@code status} is null
	 */
	public static boolean succeeded(OptionalInt status, boolean outputWritten)
	{
		requireThat(status, "status").isNotNull();
		return status.isPresent() && status.getAsInt() == 0 && outputWritten;
	}

	/**
	 * Starts a planned launch once, stopping it, with every process that it started, when it takes too long.
	 *
	 * @param launch the launch
	 * @param output receives the launch's standard output and standard error
	 * @return the status that the program ended with, or empty if it did not end within the time limit
	 * @throws IOException          if the program cannot be started, or a process does not exit after it is stopped
	 * @throws InterruptedException if the thread is interrupted while waiting
	 */
	private OptionalInt launch(TrainingLaunch launch, ProcessBuilder.Redirect output)
		throws IOException, InterruptedException
	{
		ProcessBuilder builder = new ProcessBuilder(launch.command()).
			directory(launch.directory().toFile()).
			redirectInput(launch.input().toFile()).
			redirectOutput(output).
			redirectErrorStream(true);
		builder.environment().clear();
		builder.environment().putAll(launch.environment());
		// Not closed, because closing a process waits for it without a time limit, so a process that cannot be stopped
		// would hang the operation. It has no streams to close, because all of them are redirected.
		return awaitLaunch(ExecutableFiles.retrying(waiting).run(builder), timeout);
	}

	/**
	 * Waits for a launch to end. A launch that takes longer than {@code timeout}, or whose wait is interrupted, is
	 * stopped with every process that it started, and the method returns once they have ended, so that the training's
	 * scratch files can be removed.
	 *
	 * @param process the launch's process
	 * @param timeout the longest time that the launch may take
	 * @return the status that the program ended with, or empty if it did not end within {@code timeout}
	 * @throws IOException          if a process does not exit after it is stopped
	 * @throws InterruptedException if the thread is interrupted while waiting for the launch. If a process then does not
	 *                              exit after it is stopped, that failure is suppressed by this one.
	 */
	private static OptionalInt awaitLaunch(Process process, Duration timeout) throws IOException, InterruptedException
	{
		try
		{
			if (process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS))
				return OptionalInt.of(process.exitValue());
		}
		catch (InterruptedException e)
		{
			try
			{
				HarnessProcessTermination.terminateForcibly(process, "The training launch");
			}
			catch (IOException failure)
			{
				e.addSuppressed(failure);
			}
			throw e;
		}
		HarnessProcessTermination.terminateForcibly(process, "The training launch");
		return OptionalInt.empty();
	}

	/**
	 * Ends a training: removes its scratch folder and, unless it wrote the cache, the cache and the partial file that
	 * the plugin's cache folder may hold. A cache folder that holds the training's log keeps only the log, which says why
	 * there is no cache; one without a log is removed. It attempts every removal and reports any failures.
	 *
	 * @param written        {@code true} if the training wrote the cache
	 * @param cacheDirectory the plugin's cache folder, which may be absent
	 * @param work           the training's scratch folder, or {@code null} if the training made none
	 * @param waiting        creates pauses between required cleanup attempts
	 * @throws NullPointerException if {@code cacheDirectory} and/or {@code waiting} are null
	 * @throws IOException          if a required file or folder cannot be removed or a cleanup pause fails
	 */
	public static void cleanUp(boolean written, Path cacheDirectory, Path work, Waiting waiting) throws IOException
	{
		cleanUp(written, cacheDirectory, work, StateFiles::delete, waiting);
	}

	/**
	 * Ends a training with the supplied file-removal operation.
	 *
	 * @param written        {@code true} if the training wrote the cache
	 * @param cacheDirectory the plugin's cache folder, which may be absent
	 * @param work           the training's scratch folder, or {@code null} if the training made none
	 * @param deleteTree     removes a cache or scratch tree
	 * @param waiting        creates pauses between required cleanup attempts
	 * @throws NullPointerException if {@code cacheDirectory}, {@code deleteTree} or {@code waiting} is null
	 * @throws IOException          if a required file or folder cannot be removed or a cleanup pause fails
	 */
	private static void cleanUp(boolean written, Path cacheDirectory, Path work, TreeDeleter deleteTree,
		Waiting waiting) throws IOException
	{
		requireThat(cacheDirectory, "cacheDirectory").isNotNull();
		requireThat(deleteTree, "deleteTree").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		boolean interrupted = Thread.interrupted();
		try
		{
			List<Path> doomed = new ArrayList<>();
			if (!written)
			{
				Path log = cacheDirectory.resolve(StartupCache.LOG.getFileName());
				if (Files.isRegularFile(log, NOFOLLOW_LINKS))
				{
					doomed.add(cacheDirectory.resolve(StartupCache.FILE.getFileName()));
					doomed.add(partialCache(cacheDirectory));
				}
				else
					doomed.add(cacheDirectory);
			}
			if (work != null)
				doomed.add(work);

			IOException failure = null;
			for (Path path : doomed)
			{
				try
				{
					deleteWithRetry(path, deleteTree, waiting);
				}
				catch (IOException removalFailure)
				{
					if (failure == null)
						failure = removalFailure;
					else
						failure.addSuppressed(removalFailure);
				}
			}
			if (failure != null)
				throw failure;
		}
		finally
		{
			if (interrupted)
				Thread.currentThread().interrupt();
		}
	}

	/**
	 * Deletes one required final cleanup tree using a fresh bounded retry schedule.
	 *
	 * @param path      the tree to remove
	 * @param deleteTree removes a cache or scratch tree
	 * @param waiting   creates pauses between attempts
	 * @throws IOException if deletion or a non-interrupt pause fails
	 */
	private static void deleteWithRetry(Path path, TreeDeleter deleteTree, Waiting waiting) throws IOException
	{
		DeletionRetry retry = new DeletionRetry(waiting);
		while (true)
		{
			try
			{
				deleteTree.delete(path);
				return;
			}
			catch (IOException failure)
			{
				boolean canRetry = retry.pause(failure);
				if (!canRetry)
					throw failure;
			}
		}
	}

	/**
	 * Runs the launches of one training, appends their output to the training's log and reads what that output says
	 * about the cache.
	 */
	private final class TrainingLog
	{
		private final Path file;
		private final StartupCacheReport report;
		private boolean created;

		/**
		 * Creates the log of one training, which writes nothing yet.
		 *
		 * @param file   the log
		 * @param report collects what the launches' output says
		 */
		private TrainingLog(Path file, StartupCacheReport report)
		{
			this.file = file;
			this.report = report;
		}

		/**
		 * Creates the empty log. When it cannot be created, the report says so, and the launches' output is discarded.
		 */
		private void create()
		{
			try
			{
				Files.createDirectories(file.getParent());
				Files.write(file, new byte[0]);
				created = true;
			}
			catch (IOException e)
			{
				report.addMissingLog("CAT could not write the log of the training to " + file +
					", so the cache is unchecked: " + FailureText.describe(e) + ".");
			}
		}

		/**
		 * Runs one launch, appends its command and output to the log and adds the output to the report.
		 *
		 * @param kind   the launch's part in the training
		 * @param launch the launch
		 * @return the status that the program ended with, or empty if it did not end within the time limit
		 * @throws IOException          if the program cannot be started or the launch cannot be added to the log
		 * @throws InterruptedException if the thread is interrupted while waiting
		 */
		private OptionalInt run(Launch kind, TrainingLaunch launch) throws IOException, InterruptedException
		{
			if (!created)
				return launch(launch, ProcessBuilder.Redirect.DISCARD);
			Files.writeString(file, "=== " + kind + ": " + String.join(" ", launch.command()) + " ===\n", UTF_8,
				StandardOpenOption.APPEND);
			long start = Files.size(file);
			try
			{
				return launch(launch, ProcessBuilder.Redirect.appendTo(file.toFile()));
			}
			finally
			{
				read(kind, start);
			}
		}

		/**
		 * Adds what a launch appended to the log to the report. When the log cannot be read, the report says so.
		 *
		 * @param kind  the launch's part in the training
		 * @param start the position in the log at which the launch's output starts
		 */
		private void read(Launch kind, long start)
		{
			try (InputStream input = Files.newInputStream(file))
			{
				input.skipNBytes(start);
				// A byte that is not UTF-8 becomes a replacement character instead of failing the read
				report.addOutput(kind, new InputStreamReader(input, UTF_8));
			}
			catch (IOException e)
			{
				report.addFailure("CAT could not read the log of the training, so the cache is unchecked: " +
					FailureText.describe(e) + ".");
			}
		}
	}

	/**
	 * Removes one cache or scratch tree.
	 */
	@FunctionalInterface
	public interface TreeDeleter
	{
		/**
		 * Removes a tree.
		 *
		 * @param path the tree to remove
		 * @throws IOException if the tree cannot be removed
		 */
		void delete(Path path) throws IOException;
	}

	/**
	 * What a training did.
	 *
	 * @param written indicates whether the plugin directory has its startup cache
	 * @param warning the sentences that tell the user that something is wrong with the cache or that it could not be
	 *                checked, or empty when the training found nothing wrong or ran nothing
	 */
	public record TrainingResult(boolean written, Optional<String> warning)
	{
		/**
		 * Creates the result.
		 *
		 * @param written indicates whether the plugin directory has its startup cache
		 * @param warning the sentences about the cache, or empty
		 * @throws NullPointerException if {@code warning} is null
		 */
		public TrainingResult
		{
			requireThat(warning, "warning").isNotNull();
		}
	}

	/**
	 * A plugin's description of how to train its startup cache.
	 *
	 * @param arguments    the arguments that the {@code java} wrapper runs the session-start program with
	 * @param rootVariable the environment variable that names the plugin directory to the program
	 * @param input        the program's standard input
	 */
	public record Training(List<String> arguments, String rootVariable, String input)
	{
		/**
		 * Reads a training description.
		 *
		 * @param file the description
		 * @return the description
		 * @throws IOException if the description is missing, a link, too large or malformed
		 */
		static Training read(Path file) throws IOException
		{
			JsonNode root = RuntimeRequirement.readObject(file, MEMBERS, "startup cache training description");
			JsonNode argumentsNode = root.get("arguments");
			if (!argumentsNode.isArray() || argumentsNode.isEmpty())
				throw new IOException("The member arguments must be a non-empty array of strings: " + file);
			List<String> arguments = new ArrayList<>();
			for (JsonNode argument : argumentsNode)
			{
				if (!argument.isString() || argument.stringValue().isEmpty())
					throw new IOException("The member arguments must be a non-empty array of strings: " + file);
				arguments.add(argument.stringValue());
			}
			JsonNode variable = root.get("plugin_root_variable");
			if (!variable.isString() || !VARIABLE.matcher(variable.stringValue()).matches())
				throw new IOException("The member plugin_root_variable must name an environment variable: " + file);
			JsonNode input = root.get("input");
			if (!input.isString())
				throw new IOException("The member input must be a string: " + file);
			return new Training(List.copyOf(arguments), variable.stringValue(), input.stringValue());
		}
	}

	/**
	 * One Java launch of a training, as it is started.
	 *
	 * @param command     the program and its arguments
	 * @param environment the whole environment of the launch
	 * @param directory   the launch's working directory
	 * @param input       the file that the launch reads its standard input from
	 * @param directories the scratch folders that the launch needs, which are created before it starts
	 */
	public record TrainingLaunch(List<String> command, Map<String, String> environment, Path directory, Path input,
		List<Path> directories)
	{
	}
}
