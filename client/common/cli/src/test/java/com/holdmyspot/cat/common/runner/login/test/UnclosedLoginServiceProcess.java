package com.holdmyspot.cat.common.runner.login.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Plays, in a separate JVM for {@link CodexLoginServiceTest}, a request server whose process ends without closing its
 * login service: it starts the service, prints the service's folder, and then either exits once its standard input
 * closes or waits to be stopped.
 */
public final class UnclosedLoginServiceProcess
{
	/**
	 * The argument that makes the process exit by itself once it has printed the folder and its standard input has
	 * closed. Waiting for the close lets the caller examine the folder before the process's shutdown hook removes it.
	 */
	public static final String EXIT = "exit";

	/**
	 * Prevents instantiation.
	 */
	private UnclosedLoginServiceProcess()
	{
	}

	/**
	 * Starts the process in a separate JVM.
	 *
	 * @param server the absolute server folder
	 * @param ending {@value #EXIT} if the process ends by itself once the caller closes its standard input, otherwise
	 *               {@code wait}
	 * @return the process, whose first output line is the service's folder
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the process cannot start
	 */
	public static Process launch(Path server, String ending) throws IOException
	{
		String executable = "java";
		if (Platform.current().isWindows())
			executable = "java.exe";
		Path java = Path.of(System.getProperty("java.home"), "bin", executable);
		String classes = System.getProperty("jdk.module.path", System.getProperty("java.class.path"));
		return new ProcessBuilder(java.toString(), "-XX:+PerfDisableSharedMem", "-cp", classes,
			UnclosedLoginServiceProcess.class.getName(), server.toString(), ending).
			redirectError(ProcessBuilder.Redirect.INHERIT).start();
	}

	/**
	 * Starts a login service below a folder, prints the service's folder, and never closes the service.
	 *
	 * @param args the absolute server folder and {@code exit} if the process ends by itself once its standard input
	 *             closes, otherwise {@code wait}
	 * @throws IOException          if the service cannot start or the standard input cannot be read
	 * @throws InterruptedException if the process is interrupted while it waits to be stopped
	 */
	@SuppressWarnings("PMD.CloseResource")
	public static void main(String[] args) throws IOException, InterruptedException
	{
		CodexLoginService service = CodexLoginService.start(List.of(Path.of(args[0])), () -> ParentPolicy.UNSANDBOXED,
			CodexLoginSource.system(Platform.current(), Map.of()), Platform.current(), Map.of(), Instant::now);
		System.out.println(service.folder());
		System.out.flush();
		if (args[1].equals(EXIT))
		{
			// Read until the caller closes the input
			while (System.in.read() != -1)
			{
			}
			System.exit(0);
		}
		new CountDownLatch(1).await();
	}
}
