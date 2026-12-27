package com.holdmyspot.cat.claude.runner;

import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.HookComparisonLaunch;
import com.holdmyspot.cat.common.runner.HookComparisonRequest;
import com.holdmyspot.cat.common.runner.RequestServer.ComparisonHost;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.RequestedRunner.Selection;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Binds the Claude Code server's Codex comparison to its authenticated owner and protected native installation.
 */
final class ClaudeCodexComparison
{
	/**
	 * Supplies the comparison service using the same host environment as the selected runner. The comparison's Codex
	 * is {@code codex} on the server's {@code PATH}, which the runner starts as its native program if npm installed it,
	 * since the confined launch searches only {@code /usr/bin:/bin}, where {@code node} is missing; on Linux
	 * bubblewrap on that {@code PATH} confines it, and on macOS Codex's own sandbox, started from the same executable.
	 *
	 * @param environment the request server's environment
	 * @param platform    the platform that runs the server, Linux or macOS
	 * @return the service factory for the authenticated Claude Code owner
	 */
	static ComparisonHost host(Map<String, String> environment, Platform platform)
	{
		return (owner, bound, runners) -> (request, probe, scratch) ->
		{
			Path nativeHome = CodexInstallation.resolveHome(environment);
			Path executable = executable("codex", environment);
			HarnessExecutable codex = HarnessExecutable.resolve(executable.toRealPath(), platform, environment);
			Path sandbox;
			if (platform.isLinux())
				sandbox = executable("bwrap", environment);
			else
				sandbox = executable;
			List<Path> sources = sources(request, new CodexInstallation(nativeHome), executable, sandbox);
			sources.addAll(program(codex));
			Selection selected = runners.select("codex");
			ParentPolicy policy = bound.parentPolicy(owner.askingThread(), probe, readings ->
			{
				selected.requireTrusted(readings);
				RequestedRunner.requireTrustedProgram(executable, environment, readings);
				for (Path source : sources)
					Selection.requireTrustedSource(source, readings);
				for (ParentPolicy reading : readings)
				{
					reading.requireTrustedTree(Path.of("/usr/bin"));
					reading.requireTrustedTree(Path.of("/bin"));
				}
			});
			HookComparisonLaunch launch = new HookComparisonLaunch(owner.project(), request.workspace().getParent(),
				nativeHome, executable.toRealPath(), sandbox.toRealPath(), policy);
			return selected.compareHooks(launch, scratch);
		};
	}

	/**
	 * Resolves the location selected from the authenticated host environment.
	 *
	 * @param name the native program's basename
	 * @param environment the serving launcher environment
	 * @return the absolute executable path
	 * @throws IOException if the native executable is unavailable
	 */
	private static Path executable(String name, Map<String, String> environment) throws IOException
	{
		Path found = Path.of(Platform.current().findProgram(name, environment));
		if (!found.isAbsolute())
			throw new IOException("Codex hook comparison could not find " + name + " on PATH");
		return found;
	}

	/**
	 * Returns the files of a Codex that npm installed that the runner starts: the native program and the package that
	 * holds it.
	 *
	 * @param codex the Codex program
	 * @return the files, or none for a native Codex
	 */
	private static List<Path> program(HarnessExecutable codex)
	{
		List<Path> files = new ArrayList<>();
		if (!codex.isNative())
		{
			files.add(codex.program());
			files.addAll(codex.packageFolder().stream().toList());
		}
		return files;
	}

	/**
	 * Names what the runner starts or reads besides the Codex program: a sandbox launcher that differs from Codex, and
	 * the original installations that the peer may use as approval sources, and no others.
	 *
	 * @param request the captured trial plugin inputs
	 * @param installation the native home resolved by the broker
	 * @param executable the native Codex executable
	 * @param sandbox the program that starts the sandbox, which is {@code executable} off Linux
	 * @return the files and folders to authenticate before the runner starts
	 */
	private static List<Path> sources(HookComparisonRequest request, CodexInstallation installation, Path executable,
		Path sandbox)
	{
		List<Path> result = new ArrayList<>();
		if (!sandbox.equals(executable))
			result.add(sandbox);
		for (TrialPluginInput plugin : request.plugins())
		{
			if (plugin.installedId().isEmpty())
				continue;
			String id = plugin.installedId().orElseThrow();
			int separator = id.indexOf('@');
			result.add(installation.cacheRoot().resolve(id.substring(separator + 1)).
				resolve(id.substring(0, separator)));
		}
		if (request.plugins().stream().anyMatch(plugin -> plugin.installedId().isPresent()))
			result.addAll(List.of(installation.configuration(), installation.home().resolve("installation_id")));
		return result;
	}

	/**
	 * Prevents construction.
	 */
	private ClaudeCodexComparison()
	{
	}
}
