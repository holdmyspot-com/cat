package com.holdmyspot.cat.common.installer.engine.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.installer.engine.StartupCacheReport;
import com.holdmyspot.cat.common.installer.engine.StartupCacheReport.Launch;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests deciding what the output of a startup cache training's launches says is wrong with the cache.
 * <p>
 * The lines are those that Java 27 wrote for CAT's plugin and for a small test program, with the launches' paths
 * shortened.
 */
public final class StartupCacheReportTest
{
	/**
	 * The log that the warning names.
	 */
	private static final Path LOG = Path.of("plugin/bin/aot/training.log");
	/**
	 * The line that the check run writes when it opened the cache.
	 */
	private static final String OPENED = "[0.008s][info][aot] Opened AOT cache /plugin/bin/aot/session-start.aot.\n";
	/**
	 * The lines of a healthy recording launch that read like a problem.
	 */
	private static final String HEALTHY_RECORD = """
		[0.162s][info][aot       ] Skipping jdk/internal/misc/CDS$UnregisteredClassLoader: used only when dumping CDS \
		archive
		[0.162s][info][aot       ] Skipping java/lang/invoke/BoundMethodHandle$Species_J: dynamically generated
		[0.309s][info][aot,lambda] regenerate_class excluding klass java/lang/invoke/Invokers$Holder \
		java/lang/invoke/Invokers$Holder
		[0.318s][info][aot           ] Full module graph = disabled
		""";
	/**
	 * The lines of a healthy cache-writing launch that read like a problem.
	 */
	private static final String HEALTHY_CREATE = """
		[0.010s][info][aot] Disabled all JVMTI agents during -XX:AOTMode=create
		[0.012s][info][aot] full module graph: disabled
		[0.013s][info][aot] initial full module graph: disabled
		[0.020s][info][aot     ] Using AOT-linked classes: false (static archive: no aot-linked classes)
		[0.200s][info][aot     ] JVM_StartThread() ignored: java.lang.ref.Reference$ReferenceHandler
		""";
	/**
	 * The lines of a healthy check run that hold a word which also names a problem, but in a class's name or a value.
	 */
	private static final String HEALTHY_CHECK = OPENED + """
		[0.010s][info][aot               ] Using AOT-linked classes: true (static archive: has aot-linked classes)
		[0.011s][info][aot] - AOTCompatibleOopCompression = false
		[0.012s][info][aot,training,data ]  271: 0x1 M jdk/internal/classfile/impl/BufWriterImpl[L].invalidIndex(I)V
		[0.013s][info][aot,module        ] Restored from archive: module 0x2 location jrt:/jdk.unsupported.desktop
		""";

	/**
	 * Creates the test.
	 */
	public StartupCacheReportTest()
	{
	}

	/**
	 * An incompatible option that Java reports only at information level while it records is reported with the log.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void reportsIncompatibleOption() throws IOException
	{
		String warning = warning(Launch.RECORD, "[0.005s][info][cds] optimized module handling: disabled due to " +
			"incompatible property: jdk.module.illegal.native.access=deny\n").orElse("");

		requireThat(warning, "warning").contains("optimized module handling: disabled due to incompatible property: " +
			"jdk.module.illegal.native.access=deny").contains(LOG.toString());
	}

	/**
	 * The parts of a cache that Java says it does not use when it starts from it are reported, whether Java says so as
	 * an error or only at information level.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void reportsUnusedParts() throws IOException
	{
		String warning = warning(Launch.CHECK, OPENED + """
			[0.010s][info][aot] full module graph: disabled
			[0.011s][error][aot] CDS heap data is disabled because archived full module graph is not used.
			[0.012s][info ][aot,codecache,init] AOT Code Cache is not used: AOT Class Linking is not used.
			[0.013s][info][aot               ] Using AOT-linked classes: false (static archive: no aot-linked classes)
			""").orElse("");

		requireThat(warning, "warning").contains("full module graph: disabled").
			contains("CDS heap data is disabled because archived full module graph is not used").
			contains("AOT Code Cache is not used").contains("Using AOT-linked classes: false");
	}

	/**
	 * A class that Java leaves out of the cache for a reason that a healthy training does not have is reported.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void reportsLeftOutClass() throws IOException
	{
		String warning = warning(Launch.RECORD, "[0.162s][info][aot] Skipping com/example/Main: Unlinked class not " +
			"supported by AOTConfiguration\n").orElse("");

		requireThat(warning, "warning").contains("Skipping com/example/Main");
	}

	/**
	 * A training whose launches write only the lines that a healthy cache produces reports nothing.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void healthyTrainingReportsNothing() throws IOException
	{
		StartupCacheReport report = new StartupCacheReport();

		report.addOutput(Launch.RECORD, new StringReader(HEALTHY_RECORD));
		report.addOutput(Launch.CREATE, new StringReader(HEALTHY_CREATE));
		report.addOutput(Launch.CHECK, new StringReader(HEALTHY_CHECK));

		requireThat(report.warning(LOG), "warning").isEqualTo(Optional.empty());
	}

	/**
	 * A line that is healthy in one launch is reported when another launch writes it: a check run without the full
	 * module graph, and a cache written without it.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void healthyLineIsSpecificToLaunch() throws IOException
	{
		String checked = warning(Launch.CHECK, OPENED + "[0.012s][info][aot] full module graph: disabled\n").
			orElse("");
		String written = warning(Launch.CREATE, "[0.318s][info][aot] Full module graph = disabled\n").orElse("");

		requireThat(checked, "checked").contains("full module graph: disabled");
		requireThat(written, "written").contains("Full module graph = disabled");
	}

	/**
	 * A check run that never says that it opened the cache, as when Java was not given the cache, leaves the cache
	 * unchecked, although Java logs about the runtime's own shared archive.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void checkWithoutOpenedCacheIsUnchecked() throws IOException
	{
		String warning = warning(Launch.CHECK, "[0.008s][info][cds] Opened shared archive file " +
			"/runtime/lib/server/classes.jsa.\n").orElse("");

		requireThat(warning, "warning").contains("unchecked").contains(LOG.toString());
	}

	/**
	 * Warnings and errors are reported when they are about the cache, and neither the warnings of other parts of Java
	 * nor the output of the program that the launch runs are.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void reportsOnlyCacheWarnings() throws IOException
	{
		String warning = warning(Launch.CHECK, OPENED + """
			[0.009s][warning][aot] The AOT cache has a bad magic number: 0xd20fdc9b
			[0.009s][warning][os,container] Cannot read the container limits
			OpenJDK 64-Bit Server VM warning: -XX:AOTCache is ignored
			OpenJDK 64-Bit Server VM warning: Ignoring the option Foo
			CAT SessionStart: CAT found no record of the session; the cache is disabled
			""").orElse("");

		requireThat(warning, "warning").contains("bad magic number").contains("-XX:AOTCache is ignored").
			doesNotContain("container").doesNotContain("Foo").doesNotContain("SessionStart");
	}

	/**
	 * A warning names a bounded number of lines of bounded length, and says that the log holds more.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test
	public void warningIsBounded() throws IOException
	{
		StringBuilder output = new StringBuilder(110_000).append(OPENED).append("[0.009s][error][aot] long ").
			append("x".repeat(100_000)).append('\n');
		for (int index = 0; index < 100; ++index)
			output.append("[0.010s][info][aot] Skipping example/Class").append(index).append(": Old class\n");

		String warning = warning(Launch.CHECK, output.toString()).orElse("");

		requireThat(warning, "warning").contains("Skipping example/Class0:").doesNotContain("example/Class99:").
			contains("more such lines");
		requireThat(warning.length(), "warning.length()").isLessThan(10_000);
	}

	/**
	 * A failure of the training is reported with the log.
	 */
	@Test
	public void reportsFailure()
	{
		StartupCacheReport report = new StartupCacheReport();

		report.addFailure("The check run ended with status 1.");

		requireThat(report.warning(LOG).orElse(""), "warning").contains("The check run ended with status 1.").
			contains(LOG.toString());
	}

	/**
	 * Returns the warning about one launch's output.
	 *
	 * @param launch the launch
	 * @param output the output
	 * @return the warning
	 * @throws IOException if the output cannot be read
	 */
	private static Optional<String> warning(Launch launch, String output) throws IOException
	{
		StartupCacheReport report = new StartupCacheReport();
		report.addOutput(launch, new StringReader(output));
		return report.warning(LOG);
	}
}
