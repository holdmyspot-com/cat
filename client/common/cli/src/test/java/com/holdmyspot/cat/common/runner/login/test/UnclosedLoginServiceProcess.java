package com.holdmyspot.cat.common.runner.login.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Plays, in a separate JVM for {@link CodexLoginServiceTest}, a request server whose process ends without closing its
 * login service: it starts the service, prints the service's folder, and then either exits or waits to be stopped.
 */
public final class UnclosedLoginServiceProcess
{
	/**
	 * The argument that makes the process exit by itself once it has printed the folder.
	 */
	public static final String EXIT = "exit";

	/**
	 * Prevents instantiation.
	 */
	private UnclosedLoginServiceProcess()
	{
	}

	/**
	 * Starts a login service below a folder, prints the service's folder, and never closes the service.
	 *
	 * @param args the absolute server folder and {@code exit} if the process ends by itself, otherwise {@code wait}
	 * @throws IOException          if the service cannot start
	 * @throws InterruptedException if the process is interrupted while it waits to be stopped
	 */
	@SuppressWarnings("PMD.CloseResource")
	public static void main(String[] args) throws IOException, InterruptedException
	{
		CodexLoginService service = CodexLoginService.start(Path.of(args[0]), () -> ParentPolicy.UNSANDBOXED,
			CodexLoginSource.system(Platform.current(), Map.of()), Platform.current(), Map.of(), Instant::now);
		System.out.println(service.folder());
		System.out.flush();
		if (args[1].equals(EXIT))
			System.exit(0);
		new CountDownLatch(1).await();
	}
}
