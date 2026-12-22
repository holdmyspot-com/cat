package com.holdmyspot.cat.common.installer.engine.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.StartupCache;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.constant.ModuleDesc;
import java.lang.reflect.AccessFlag;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds the parts of a plugin directory that a startup cache training runs.
 * <p>
 * A plugin's {@code bin/java} wrapper runs the {@code java} of the runtime that the plugin's
 * {@code bin/runtime-binding} names. The fixture wrapper does the same with a modular jar of one test program on the
 * module path, as a plugin's launchers run its modules, so a test controls which runtime a training runs by the
 * binding, as an installation does.
 */
public final class StartupCacheFixtures
{
	/**
	 * The variable that a fixture plugin's start-up program reads its plugin directory from.
	 */
	public static final String ROOT_VARIABLE = "FIXTURE_PLUGIN_ROOT";
	/**
	 * The input that a fixture plugin's start-up program receives.
	 */
	public static final String INPUT = "{\"event\":\"start\"}";
	/**
	 * The name of the fixture jar's module.
	 */
	public static final String MODULE = "fixture";
	/**
	 * The fixture jar's path relative to the plugin directory.
	 */
	public static final String JAR = "bin/modules/fixture.jar";
	/**
	 * The startup cache's path relative to the plugin's {@code bin} folder, with {@code /} separators.
	 */
	private static final String CACHE_FROM_BIN =
		PluginDirectory.BIN.relativize(StartupCache.FILE).toString().replace('\\', '/');

	/**
	 * Prevents instantiation.
	 */
	private StartupCacheFixtures()
	{
	}

	/**
	 * Returns a jar of the module {@link #MODULE}, which holds one already-compiled program.
	 *
	 * @param program the program, a class without nested classes
	 * @return the jar's bytes
	 * @throws IOException if the program's class cannot be read
	 */
	public static byte[] jar(Class<?> program) throws IOException
	{
		String entry = program.getName().replace('.', '/') + ".class";
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (InputStream in = program.getResourceAsStream(program.getSimpleName() + ".class");
			JarOutputStream jar = new JarOutputStream(bytes))
		{
			requireThat(in, "programClass").isNotNull();
			jar.putNextEntry(new JarEntry("module-info.class"));
			jar.write(ClassFile.of().buildModule(ModuleAttribute.of(ModuleDesc.of(MODULE),
				module -> module.requires(ModuleDesc.of("java.base"), AccessFlag.MANDATED.mask(), null))));
			jar.closeEntry();
			jar.putNextEntry(new JarEntry(entry));
			in.transferTo(jar);
			jar.closeEntry();
		}
		return bytes.toByteArray();
	}

	/**
	 * Returns the POSIX {@code bin/java} wrapper of a fixture plugin: it runs the bound runtime's
	 * {@code bin/java} with the plugin's modules on the module path. As the plugin's launchers do, it passes the
	 * startup cache when the file exists and switches the cache's logging off on standard error.
	 *
	 * @param jvmOptions further options of the JVM, which follow those that switch the logging off, each quoted for the
	 *                   shell; empty for none
	 * @return the wrapper's text
	 * @throws NullPointerException if {@code jvmOptions} is null
	 */
	public static String posixWrapper(String jvmOptions)
	{
		requireThat(jvmOptions, "jvmOptions").isNotNull();
		return "#!/bin/sh\n" +
			"bin=$(CDPATH= cd -P -- \"$(dirname -- \"$0\")\" && pwd -P)\n" +
			"IFS= read -r runtime < \"$bin/runtime-binding\"\n" +
			"cache=\n" +
			"if [ -f \"$bin/" + CACHE_FROM_BIN + "\" ]; then cache=-XX:AOTCache=$bin/" + CACHE_FROM_BIN + "; fi\n" +
			"exec \"$runtime/bin/java\" ${cache:+\"$cache\"} \"-Xlog:aot*=off:stderr\" \"-Xlog:cds*=off:stderr\"" +
			" " + jvmOptions + " -XX:+PerfDisableSharedMem --module-path \"$bin/modules\" \"$@\"\n";
	}

	/**
	 * Returns the Windows {@code bin\java.cmd} wrapper of a fixture plugin: it runs the bound runtime's
	 * {@code java.exe} with the plugin's modules on the module path, the startup cache when the file exists and the
	 * cache's logging switched off on standard error, as the plugin's launchers do.
	 *
	 * @param jvmOptions further options of the JVM, which follow those that switch the logging off, each quoted for
	 *                   {@code cmd.exe}; empty for none
	 * @return the wrapper's text
	 * @throws NullPointerException if {@code jvmOptions} is null
	 */
	public static String windowsWrapper(String jvmOptions)
	{
		requireThat(jvmOptions, "jvmOptions").isNotNull();
		return "@echo off\r\n" +
			"for %%I in (\"%~dp0.\") do set \"BIN=%%~fI\"\r\n" +
			"set /p RUNTIME=<\"%BIN%\\runtime-binding\"\r\n" +
			"set \"CACHE=\"\r\n" +
			"if exist \"%BIN%\\aot\\session-start.aot\" set CACHE=\"-XX:AOTCache=%BIN%\\aot\\session-start.aot\"\r\n" +
			"call \"%RUNTIME%\\bin\\java.exe\" %CACHE% \"-Xlog:aot*=off:stderr\" \"-Xlog:cds*=off:stderr\"" +
			" " + jvmOptions + " -XX:+PerfDisableSharedMem --module-path \"%BIN%\\modules\" %*\r\n";
	}

	/**
	 * Returns a training description.
	 *
	 * @param arguments the arguments that the description gives the wrapper after the startup cache options
	 * @return the description's JSON text
	 */
	public static String description(List<String> arguments)
	{
		return JsonMapper.builder().build().writeValueAsString(Map.of("format", 1, "arguments", arguments,
			"plugin_root_variable", ROOT_VARIABLE, "input", INPUT));
	}
}
