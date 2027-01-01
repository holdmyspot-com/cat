package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.test.NpmInstalls;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests that {@link ParentPolicy} trusts only the files that a parent session's commands cannot change, and that
 * combining two policies of one parent gives only the accesses that both give. Each test's policies name folders in a
 * temporary directory that stands for the user's file system.
 */
public final class ParentPolicyTest
{
	/**
	 * Creates the test.
	 */
	public ParentPolicyTest()
	{
	}

	/**
	 * Verifies that an unsandboxed parent may reach the operating system's local services, and that combining two
	 * policies keeps that access only where both give it, as for listening on local addresses.
	 *
	 * @throws IOException if a path cannot be resolved
	 */
	@Test
	public void keepsLocalServicesOnlyWhereBothAllow() throws IOException
	{
		// Requirement: R-I19
		ParentPolicy reaching = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.ALL,
			false, true, List.of());
		ParentPolicy closed = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.ALL,
			false, false, List.of());
		requireThat(ParentPolicy.UNSANDBOXED.allowLocalServices(), "unsandboxed").isTrue();
		requireThat(reaching.intersect(reaching).allowLocalServices(), "both").isTrue();
		requireThat(reaching.intersect(closed).allowLocalServices(), "first").isFalse();
		requireThat(closed.intersect(reaching).allowLocalServices(), "second").isFalse();
		requireThat(ParentPolicy.UNSANDBOXED.intersect(reaching).allowLocalServices(), "unsandboxedFirst").isTrue();
		requireThat(ParentPolicy.UNSANDBOXED.intersect(closed).allowLocalServices(), "unsandboxedClosed").isFalse();
	}

	/**
	 * Verifies that combining two policies of one parent keeps every way in which the writes of either one's commands
	 * may differ from its write roots.
	 *
	 * @throws IOException if a path cannot be resolved
	 */
	@Test
	public void keepsUncertaintiesOfBothPolicies() throws IOException
	{
		ParentPolicy less = policy(List.of()).withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_LESS));
		ParentPolicy more = policy(List.of()).withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

		requireThat(less.intersect(more).writeUncertainties(), "both").
			isEqualTo(Set.of(WriteUncertainty.MAY_WRITE_LESS, WriteUncertainty.MAY_WRITE_MORE));
		requireThat(ParentPolicy.UNSANDBOXED.intersect(less).writeUncertainties(), "unsandboxedFirst").
			isEqualTo(Set.of(WriteUncertainty.MAY_WRITE_LESS));
		requireThat(more.intersect(ParentPolicy.UNSANDBOXED).writeUncertainties(), "unsandboxedSecond").
			isEqualTo(Set.of(WriteUncertainty.MAY_WRITE_MORE));
	}

	/**
	 * Verifies that an unrestricted parent whose writes CAT cannot read counts as a sandboxed one that writes nothing,
	 * with every read and host.
	 */
	@Test
	public void confinesUncertainUnsandboxedWrites()
	{
		ParentPolicy policy = ParentPolicy.UNSANDBOXED.
			withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_LESS));

		requireThat(policy.sandboxed(), "sandboxed").isTrue();
		requireThat(policy.writeRoots(), "writeRoots").isEmpty();
		requireThat(policy.readDenials(), "readDenials").isEmpty();
		requireThat(policy.hosts(), "hosts").isEqualTo(HostAccess.ALL);
		requireThat(policy.writeUncertainties(), "writeUncertainties").
			isEqualTo(Set.of(WriteUncertainty.MAY_WRITE_LESS));
	}

	/**
	 * Verifies that a file that the parent's commands may write is refused as a source of the parent's policy.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*settings\\.json.*")
	public void refusesSourceInsideWrites() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path settings = Files.writeString(project.resolve("settings.json"), "{}");
			ParentPolicy parent = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			parent.requireTrusted(settings);
		}
	}

	/**
	 * Verifies that a file inside the parent's writes is trusted when the harness protects it, or when the parent may
	 * not write the path that holds it, and that a file outside the parent's writes is trusted.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a source is refused
	 */
	@Test
	public void trustsProtectedOrUnwritableSources() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path harnessConfig = Files.createDirectory(project.resolve(".harness"));
			Path denied = Files.createDirectory(project.resolve("denied"));
			Path link = Files.createSymbolicLink(root.resolve("link"), project);
			ParentPolicy parent = new ParentPolicy(true, List.of(link), List.of(denied), List.of(), List.of(),
				HostAccess.NONE, false, List.of(harnessConfig));

			parent.requireTrusted(project.resolve(".harness/settings.json"));
			parent.requireTrusted(denied.resolve("settings.json"));
			parent.requireTrusted(root.resolve("user/settings.json"));
		}
	}

	/**
	 * Verifies that a reader that cannot tell all that the parent's commands may write refuses a file that the harness
	 * does not protect, although it lies outside every write root that the reader could read.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot read all of what.*settings\\.json.*")
	public void refusesSourceThatUnreadWritesMayReach() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			ParentPolicy parent = policy(List.of(root.resolve("project"))).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			parent.requireTrustedDespiteUnreadWrites(root.resolve("managed/settings.json"));
		}
	}

	/**
	 * Verifies that such a reader trusts a file that the harness protects, and a file outside the write roots where
	 * the parent is unsandboxed, or where its commands can at most write less than the reader could read.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a source is refused
	 */
	@Test
	public void trustsSourcesUnreadWritesCannotReach() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path harnessConfig = root.resolve("project/.harness");
			Path outside = root.resolve("managed/settings.json");
			ParentPolicy protecting = new ParentPolicy(true, List.of(root.resolve("project")), List.of(), List.of(),
				List.of(), HostAccess.NONE, false, List.of(harnessConfig)).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));
			ParentPolicy writingLess = policy(List.of()).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_LESS));

			protecting.requireTrustedDespiteUnreadWrites(harnessConfig.resolve("settings.json"));
			writingLess.requireTrustedDespiteUnreadWrites(outside);
			ParentPolicy.UNSANDBOXED.requireTrustedDespiteUnreadWrites(outside);
		}
	}

	/**
	 * Verifies that combining the policy that the launcher read when the parent started with the one that it reads
	 * for a request keeps only the writes, reads and hosts that both give.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void combinesSnapshotAndReread() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path build = Files.createDirectory(project.resolve("build"));
			Path cache = Files.createDirectory(root.resolve("cache"));
			Path added = Files.createDirectory(root.resolve("added"));
			Path home = Files.createDirectory(root.resolve("home"));
			Path docs = Files.createDirectory(home.resolve("docs"));
			Path notes = Files.createDirectory(home.resolve("notes"));
			ParentPolicy snapshot = new ParentPolicy(true, List.of(project, cache), List.of(), List.of(home),
				List.of(docs, notes), HostAccess.listed(Set.of("*.example.com", "model.test")), true, List.of());
			ParentPolicy reread = new ParentPolicy(true, List.of(build, added), List.of(), List.of(home),
				List.of(docs), HostAccess.listed(Set.of("api.example.com", "other.test")), false, List.of());

			ParentPolicy combined = snapshot.intersect(reread);

			requireThat(combined.sandboxed(), "sandboxed").isTrue();
			requireThat(combined.writeRoots(), "writeRoots").isEqualTo(List.of(build));
			requireThat(combined.readDenials(), "readDenials").isEqualTo(List.of(home));
			requireThat(combined.readReallowances(), "readReallowances").isEqualTo(List.of(docs));
			requireThat(combined.hosts().allows("api.example.com"), "allowsApi").isTrue();
			requireThat(combined.hosts().allows("www.example.com"), "allowsWww").isFalse();
			requireThat(combined.hosts().allows("model.test"), "allowsModel").isFalse();
			requireThat(combined.hosts().allows("other.test"), "allowsOther").isFalse();
			requireThat(combined.allowLocalBinding(), "allowLocalBinding").isFalse();
		}
	}

	/**
	 * Verifies that a settings source whose effect on the parent is uncertain contributes the read and write denials
	 * that it adds, and none of the writes or hosts that it adds, when a reader combines the policy without the source
	 * with the policy that includes it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsOnlyNarrowingOfUncertainSource() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path secrets = Files.createDirectory(project.resolve("secrets"));
			Path generated = Files.createDirectory(project.resolve("generated"));
			Path extra = Files.createDirectory(root.resolve("extra"));
			ParentPolicy without = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("model.test")), false, List.of());
			ParentPolicy with = new ParentPolicy(true, List.of(project, extra), List.of(generated), List.of(secrets),
				List.of(), HostAccess.listed(Set.of("model.test", "packages.test")), false, List.of());

			ParentPolicy combined = without.intersect(with);

			requireThat(combined.writeRoots(), "writeRoots").isEqualTo(List.of(project));
			requireThat(combined.writeDenials(), "writeDenials").isEqualTo(List.of(generated));
			requireThat(combined.readDenials(), "readDenials").isEqualTo(List.of(secrets));
			requireThat(combined.hosts().allows("model.test"), "allowsModel").isTrue();
			requireThat(combined.hosts().allows("packages.test"), "allowsPackages").isFalse();
		}
	}

	/**
	 * Verifies that the parent's commands may read a file outside its read denials or inside a re-allowance, and not a
	 * file inside a denial, also through a link, and that an unsandboxed parent may read every file.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void readsOutsideDenials() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Path reallowed = Files.createDirectory(home.resolve("reallowed"));
			Path login = Files.writeString(home.resolve("login.json"), "{}");
			Path link = Files.createSymbolicLink(root.resolve("link.json"), login);
			ParentPolicy parent = new ParentPolicy(true, List.of(), List.of(), List.of(home), List.of(reallowed),
				HostAccess.NONE, false, List.of());

			requireThat(parent.mayRead(root.resolve("other.json")), "readsOutside").isTrue();
			requireThat(parent.mayRead(reallowed.resolve("login.json")), "readsReallowed").isTrue();
			requireThat(parent.mayRead(login), "readsDenied").isFalse();
			requireThat(parent.mayRead(link), "readsDeniedThroughLink").isFalse();
			requireThat(ParentPolicy.UNSANDBOXED.mayRead(login), "unsandboxedReadsDenied").isTrue();
		}
	}

	/**
	 * Verifies that the parent's commands may write a path inside a write root, also one that does not exist yet, and
	 * not a path inside a write denial or outside every root, also through a link, and that an unsandboxed parent may
	 * write every path.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void writesInsideRootsOutsideDenials() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path denied = Files.createDirectory(project.resolve("denied"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path link = Files.createSymbolicLink(project.resolve("link"), outside);
			ParentPolicy parent = new ParentPolicy(true, List.of(project), List.of(denied), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			requireThat(parent.mayWrite(project.resolve("new/output.jsonl")), "writesNewInsideRoot").isTrue();
			requireThat(parent.mayWrite(denied.resolve("output.jsonl")), "writesDenied").isFalse();
			requireThat(parent.mayWrite(outside), "writesOutside").isFalse();
			requireThat(parent.mayWrite(link.resolve("output.jsonl")), "writesOutsideThroughLink").isFalse();
			requireThat(ParentPolicy.UNSANDBOXED.mayWrite(outside), "unsandboxedWritesOutside").isTrue();
		}
	}

	/**
	 * Verifies that a harness that npm installed is trusted only when the parent's commands can change neither its
	 * native program nor a file of the package that holds it, and that they may write the folder of the script that
	 * npm's command leads to, which CAT does not start.
	 *
	 * @throws IOException   if a path cannot be resolved
	 * @throws PolicyRefusal if the policy refuses a program that it trusts
	 */
	@Test
	public void trustsHarnessProgramAndItsPackage() throws IOException, PolicyRefusal
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("parent-policy-npm-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				Platform.LINUX_X64);
			HarnessExecutable program = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, Map.of());
			Path helpers = codex.platform().resolve("vendor/x86_64-unknown-linux-musl/path");
			Files.createDirectories(helpers);

			ParentPolicy launcherWritable = policy(List.of(codex.root().resolve("bin")));
			launcherWritable.requireTrustedProgram(program);

			ParentPolicy helpersWritable = policy(List.of(helpers));
			PolicyRefusal refused = expectThrows(PolicyRefusal.class,
				() -> helpersWritable.requireTrustedProgram(program));
			requireThat(refused.getMessage(), "refused").contains(helpers.toString());

			ParentPolicy nativeWritable = policy(List.of(codex.program()));
			expectThrows(PolicyRefusal.class, () -> nativeWritable.requireTrustedProgram(program));
		}
	}

	/**
	 * Verifies that a harness that npm installed is refused when the parent's commands may write the folder of npm's
	 * command, a link through which CAT finds the native program.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*bin, which holds a symbolic link .*")
	public void refusesWritableNpmCommandLink() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("parent-policy-npm-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				Platform.LINUX_X64);
			HarnessExecutable program = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, Map.of());

			policy(List.of(root.resolve("bin"))).requireTrustedProgram(program);
		}
	}

	/**
	 * Verifies that a harness that a shim starts is refused when the way from the shim to the script that it names passes
	 * a link in a folder that the parent's commands may write.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*node_modules[/\\\\]@openai, which holds a symbolic link .*")
	public void refusesWritableLinkOfShimScript() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("parent-policy-npm-")).toRealPath();
			Path commands = root.resolve("npm");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, commands.resolve("node_modules"),
				Platform.WINDOWS_X64);
			replaceWithLink(codex.root(), root.resolve("store"));
			HarnessExecutable program = HarnessExecutable.resolve(codex.command(), Platform.WINDOWS_X64, Map.of());

			policy(List.of(codex.root().getParent())).requireTrustedProgram(program);
		}
	}

	/**
	 * Verifies that a harness that npm installed is refused when Codex's platform package is a link in a folder that the
	 * parent's commands may write.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*node_modules[/\\\\]@openai, which holds a symbolic link .*")
	public void refusesWritableLinkOfPlatformPackage() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("parent-policy-npm-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				Platform.LINUX_X64);
			replaceWithLink(codex.platform(), root.resolve("store"));
			HarnessExecutable program = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, Map.of());

			policy(List.of(codex.platform().getParent())).requireTrustedProgram(program);
		}
	}

	/**
	 * Verifies that a reader that cannot tell all that the parent's commands may write refuses a harness that npm
	 * installed when the folder of npm's command is not protected, although the harness protects the packages.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot read all of what.*change what CAT reads in \\S*bin\\..*")
	public void refusesNpmCommandOfUnreadWrites() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path packages = root.resolve("lib/node_modules");
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), packages, Platform.LINUX_X64);
			HarnessExecutable program = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, Map.of());
			ParentPolicy parent = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.NONE,
				false, List.of(packages)).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			parent.requireTrustedProgramDespiteUnreadWrites(program);
		}
	}

	/**
	 * Verifies that a file reached through a link in a folder that the parent's commands may write is refused, although
	 * the file that the link leads to lies outside every write root, and that the refusal says to remove that folder
	 * from the writable paths.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp =
		".*write \\S*project, which holds a symbolic link .*Remove \\S*project from the paths.*")
	public void refusesLinkInWritableFolder() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path link = Files.createSymbolicLink(project.resolve("settings.json"), root.resolve("settings.json"));

			policy(List.of(project)).requireTrusted(link);
		}
	}

	/**
	 * Verifies that the refusal of a link in a writable folder keeps the fix that the caller chose.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp =
		".*write \\S*project, which holds a symbolic link .*Move the settings file.*")
	public void refusesWritableLinkWithCallerFix() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path link = Files.createSymbolicLink(project.resolve("settings.json"), root.resolve("settings.json"));

			policy(List.of(project)).requireTrusted(link, "Move the settings file");
		}
	}

	/**
	 * Verifies that every link on the way to a file counts, also one that another link's target names, when the first
	 * link lies in a folder that the parent's commands cannot write.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*project, which holds a symbolic link .*")
	public void refusesSecondLinkInWritableFolder() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path stable = Files.createDirectory(root.resolve("stable"));
			Path second = Files.createSymbolicLink(project.resolve("second.json"), root.resolve("settings.json"));
			Path first = Files.createSymbolicLink(stable.resolve("first.json"), second);

			policy(List.of(project)).requireTrusted(first);
		}
	}

	/**
	 * Verifies that a link that names a folder in the middle of a path counts as one that names the file does.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*project, which holds a symbolic link .*")
	public void refusesLinkInMiddleOfPath() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path trusted = Files.createDirectory(root.resolve("trusted"));
			Path link = Files.createSymbolicLink(project.resolve("config"), trusted);

			policy(List.of(project)).requireTrusted(link.resolve("settings.json"));
		}
	}

	/**
	 * Verifies that a link in a writable folder is refused although it leads to a file that the harness protects.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*project, which holds a symbolic link .*")
	public void refusesWritableLinkToProtectedFile() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path harnessConfig = Files.createDirectory(project.resolve(".harness"));
			Path link = Files.createSymbolicLink(project.resolve("settings.json"),
				harnessConfig.resolve("settings.json"));
			ParentPolicy parent = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of(harnessConfig));

			parent.requireTrusted(link);
		}
	}

	/**
	 * Verifies that a link is trusted where the parent's commands cannot write the folder that holds it: a folder
	 * outside the write roots, inside a write denial, or inside a protected source, the last also for a reader that
	 * cannot tell all that the commands may write.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a source is refused
	 */
	@Test
	public void trustsLinksInUnwritableFolders() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path denied = Files.createDirectory(project.resolve("denied"));
			Path harnessConfig = Files.createDirectory(project.resolve(".harness"));
			Path stable = Files.createDirectory(root.resolve("stable"));
			Path target = Files.writeString(root.resolve("settings.json"), "{}");
			Path outsideLink = Files.createSymbolicLink(stable.resolve("settings.json"), target);
			Path deniedLink = Files.createSymbolicLink(denied.resolve("settings.json"), target);
			Path protectedLink = Files.createSymbolicLink(harnessConfig.resolve("settings.json"),
				harnessConfig.resolve("real.json"));
			ParentPolicy parent = new ParentPolicy(true, List.of(project), List.of(denied), List.of(), List.of(),
				HostAccess.NONE, false, List.of(harnessConfig));

			parent.requireTrusted(outsideLink);
			parent.requireTrusted(deniedLink);
			parent.withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE)).
				requireTrustedDespiteUnreadWrites(protectedLink);
		}
	}

	/**
	 * Verifies that every link is trusted when the parent is not sandboxed.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a source is refused
	 */
	@Test
	public void trustsLinksOfUnsandboxedParent() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path link = Files.createSymbolicLink(project.resolve("config"), root.resolve("config"));

			ParentPolicy.UNSANDBOXED.requireTrustedDespiteUnreadWrites(link);
			ParentPolicy.UNSANDBOXED.requireTrustedTree(link);
		}
	}

	/**
	 * Verifies that a reader that cannot tell all that the parent's commands may write refuses a link in a folder that
	 * the harness does not protect, although the folder lies outside every write root that the reader could read and
	 * the harness protects the file that the link leads to.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot read all of what.*change what CAT reads in \\S*stable\\..*")
	public void refusesLinkThatUnreadWritesMayReach() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path harnessConfig = Files.createDirectory(root.resolve(".harness"));
			Path stable = Files.createDirectory(root.resolve("stable"));
			Path link = Files.createSymbolicLink(stable.resolve("settings.json"),
				harnessConfig.resolve("settings.json"));
			ParentPolicy parent = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.NONE,
				false, List.of(harnessConfig)).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			parent.requireTrustedDespiteUnreadWrites(link);
		}
	}

	/**
	 * Verifies that a trusted folder reached through a link in a writable folder is refused.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the folder is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*project, which holds a symbolic link .*")
	public void refusesLinkedTree() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path trusted = Files.createDirectory(root.resolve("trusted"));
			Path link = Files.createSymbolicLink(project.resolve("plugin"), trusted);

			policy(List.of(project)).requireTrustedTree(link);
		}
	}

	/**
	 * Verifies that a trusted folder that holds a link is refused when the way from that link to its file passes a link
	 * in a writable folder, although the file lies outside every write root.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the folder is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*project, which holds a symbolic link .*")
	public void refusesTreeWithLinkThroughWritableFolder() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path trusted = Files.createDirectory(root.resolve("trusted"));
			Path file = Files.writeString(root.resolve("helper"), "");
			Path second = Files.createSymbolicLink(project.resolve("helper"), file);
			Files.createSymbolicLink(trusted.resolve("helper"), second);

			policy(List.of(project)).requireTrustedTree(trusted);
		}
	}

	/**
	 * Verifies that the links of a folder that a link in a trusted folder leads to count as the trusted folder's own.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the folder is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*modules[/\\\\]tool, so they could change what CAT reads there.*")
	public void refusesLinkBelowLinkedFolderOfTree() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path trusted = Files.createDirectory(root.resolve("trusted"));
			Path modules = Files.createDirectory(root.resolve("modules"));
			Path file = Files.writeString(project.resolve("tool"), "");
			Files.createSymbolicLink(modules.resolve("tool"), file);
			Files.createSymbolicLink(trusted.resolve("modules"), modules);

			policy(List.of(project)).requireTrustedTree(trusted);
		}
	}

	/**
	 * Verifies that a trusted folder is accepted when its links stay inside it, or lead through folders that the
	 * parent's commands cannot write to files that they cannot write, including a link that leads back to the folder.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy refuses a folder that it trusts
	 */
	@Test
	public void trustsTreeWithUnwritableLinks() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path trusted = Files.createDirectory(root.resolve("trusted"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.writeString(trusted.resolve("file"), "");
			Files.createSymbolicLink(trusted.resolve("inside"), Path.of("file"));
			Files.createSymbolicLink(trusted.resolve("outward"), outside);
			Files.createSymbolicLink(outside.resolve("back"), trusted);
			Files.createSymbolicLink(trusted.resolve("missing"), root.resolve("absent"));

			policy(List.of(project)).requireTrustedTree(trusted);
		}
	}

	/**
	 * Verifies that a reader that cannot tell all that the parent's commands may write refuses a harness program whose
	 * package holds a link to a file that the harness does not protect, although the harness protects the package.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot read all of what.*change what CAT reads in \\S*helper\\..*")
	public void refusesPackageLinkOfUnreadWrites() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path commands = root.resolve("bin");
			Path packages = root.resolve("lib/node_modules");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, packages, Platform.LINUX_X64);
			HarnessExecutable program = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, Map.of());
			Path helper = Files.writeString(root.resolve("helper"), "");
			Files.createSymbolicLink(codex.platform().resolve("helper"), helper);
			ParentPolicy parent = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.NONE,
				false, List.of(commands, packages)).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			parent.requireTrustedProgramDespiteUnreadWrites(program);
		}
	}

	/**
	 * Verifies that a harness program reached through a link in a writable folder is refused.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*write \\S*project, which holds a symbolic link .*")
	public void refusesLinkedProgram() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			// A file with a zero byte counts as a native program, which CAT starts as it is found
			Path target = Files.writeString(root.resolve("harness"), "\0");
			Path link = Files.createSymbolicLink(project.resolve("harness"), target);
			HarnessExecutable program = HarnessExecutable.resolve(link, Platform.LINUX_X64, Map.of());

			policy(List.of(project)).requireTrustedProgram(program);
		}
	}

	/**
	 * Verifies that a reader that cannot tell all that the parent's commands may write refuses a harness program reached
	 * through a link in a folder that the harness does not protect, although the harness protects the program's file.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the program is refused, as expected
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot read all of what.*change what CAT reads in \\S*stable\\..*")
	public void refusesLinkedProgramOfUnreadWrites() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path harnessFiles = Files.createDirectory(root.resolve(".harness"));
			Path stable = Files.createDirectory(root.resolve("stable"));
			// A file with a zero byte counts as a native program, which CAT starts as it is found
			Path target = Files.writeString(harnessFiles.resolve("harness"), "\0");
			Path link = Files.createSymbolicLink(stable.resolve("harness"), target);
			HarnessExecutable program = HarnessExecutable.resolve(link, Platform.LINUX_X64, Map.of());
			ParentPolicy parent = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.NONE,
				false, List.of(harnessFiles)).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			parent.requireTrustedProgramDespiteUnreadWrites(program);
		}
	}

	/**
	 * Verifies that a file that another process reads is refused when the parent's commands may write a folder above
	 * it, although they may not write the folder that holds it: they could move that folder and put another in its
	 * place. The file is refused also through a symbolic link to its folder, before it exists.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesFileUnderWritableFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path home = Files.createDirectory(writable.resolve("home"));
			Path link = Files.createSymbolicLink(root.resolve("link"), home);
			ParentPolicy parent = new ParentPolicy(true, List.of(writable), List.of(home), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			for (Path file : List.of(home.resolve("settings.json"), link.resolve("settings.json")))
			{
				PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
					() -> parent.requireTrustedWithParents(file, "Move it"));
				requireThat(refusal.reason(), "reason").contains("write " + writable + ",").contains(file.toString());
			}
		}
	}

	/**
	 * Verifies that a file read through a link is refused when a folder above the link's own folder is writable,
	 * although the sandbox denies its commands writing the link's folder: the commands can move that folder away and put
	 * another link in its place. The file's real path, which no writable folder holds, is accepted.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the file's real path is refused, which fails the test
	 */
	@Test
	public void refusesLinkBelowWritableFolder() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path linkFolder = Files.createDirectory(writable.resolve("dir"));
			Path home = Files.createDirectory(root.resolve("home"));
			Path link = Files.createSymbolicLink(linkFolder.resolve("link"), home);
			ParentPolicy parent = new ParentPolicy(true, List.of(writable), List.of(linkFolder), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			parent.requireTrustedWithParents(home.resolve("settings.json"), "Move it");

			Path file = link.resolve("settings.json");
			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> parent.requireTrustedWithParents(file, "Move it"));
			requireThat(refusal.reason(), "reason").contains("write " + writable + ",").contains(file.toString());
		}
	}

	/**
	 * Verifies that a file that another process reads is refused when the policy says that the parent's commands may
	 * write more than CAT can read, and the harness does not protect the file.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesFileOfUnreadWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			ParentPolicy parent = policy(List.of()).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> parent.requireTrustedWithParents(root.resolve("home/settings.json"), "Move it"));
			requireThat(refusal.reason(), "reason").contains("cannot read all of what");
		}
	}

	/**
	 * Verifies that a file that another process reads is accepted when the parent's commands may write neither it nor
	 * a folder above it, and that every file is accepted from a parent that is not sandboxed.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a file is refused
	 */
	@Test
	public void acceptsFileThatCommandsCannotReplace() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));

			policy(List.of(writable)).requireTrustedWithParents(root.resolve("home/settings.json"), "Move it");
			ParentPolicy.UNSANDBOXED.requireTrustedWithParents(writable.resolve("home/settings.json"), "Move it");
		}
	}

	/**
	 * Verifies that a sandboxed parent's commands are taken to reach a file that is named on a share, whose files its
	 * write roots, which name paths on drives, do not cover.
	 */
	@Test
	public void refusesFileOnShare()
	{
		// Requirement: R-I300
		ParentPolicy parent = policy(List.of(Path.of("/written").toAbsolutePath()));
		// Every platform keeps the backslashes of this path, while a Unix platform reads two slashes as one
		Path file = Path.of("\\\\server\\share\\home");

		PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
			() -> parent.requireTrustedWithParents(file, "Move it"));

		requireThat(refusal.reason(), "reason").contains(file.toString()).contains("starts with two separators");
	}

	/**
	 * Verifies that on Windows, a sandboxed parent's commands are taken to reach a file that a symbolic link leads to on
	 * a share.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesLinkToShare() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path home = WindowsShares.adminShare(Files.createDirectory(root.resolve("home")));
			Path link = Files.createSymbolicLink(root.resolve("link"), home);
			ParentPolicy parent = policy(List.of(root.resolve("written")));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> parent.requireTrustedWithParents(link.resolve("settings.json"), "Move it"));

			requireThat(refusal.reason(), "reason").contains("starts with two separators");
		}
	}

	/**
	 * Verifies that a policy confined to a session's folder lets the commands read that folder and every path outside
	 * the folder of all requested sessions, and no other folder in it, also one that is created after the policy and
	 * one that a re-allowance names. A policy without a sandbox reads everything.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void confinesReadsToOwnFolder() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path root = NestedSessionFolders.root(home);
			Path own = Files.createDirectories(root.resolve("harness-a/session-1/slot-1"));
			Path sibling = root.resolve("harness-a/session-1/slot-2");
			ParentPolicy confined = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(sibling),
				HostAccess.ALL, false, List.of()).confinedTo(List.of(own));
			Files.createDirectories(sibling);

			requireThat(confined.readDenial(sibling.resolve("notes.md")), "sibling").isEqualTo(Optional.of(root));
			requireThat(confined.mayRead(root.resolve("harness-b")), "otherHarness").isFalse();
			requireThat(confined.mayRead(home.resolve(".cat")), "holder").isFalse();
			requireThat(confined.mayRead(own.resolve("notes.md")), "own").isTrue();
			requireThat(confined.mayRead(home.resolve("project/notes.md")), "outside").isTrue();
			requireThat(ParentPolicy.UNSANDBOXED.confinedTo(List.of(own)).mayRead(sibling), "unsandboxed").isTrue();
		}
	}

	/**
	 * Verifies that the coverage for a policy whose sandbox opens its session folder leaves out a read denial that holds
	 * that folder, inside the folder only, and keeps a denial inside it and the confinement from other sessions' folders.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void coverageOpensOwnSessionFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path root = NestedSessionFolders.root(home);
			Path own = Files.createDirectories(root.resolve("harness-a/session-1/slot-1"));
			Path key = own.resolve("key");
			ParentPolicy confined = new ParentPolicy(true, List.of(), List.of(), List.of(root, key), List.of(),
				HostAccess.ALL, false, List.of()).confinedTo(List.of(own));

			Predicate<Path> denied = confined.readCoverageWithSessionFoldersOpen();

			requireThat(denied.test(own.resolve("notes.md")), "own").isFalse();
			requireThat(denied.test(key), "keyInOwn").isTrue();
			requireThat(denied.test(root.resolve("harness-a/session-1/slot-2/notes.md")), "sibling").isTrue();
			requireThat(confined.readCoverage().test(own.resolve("notes.md")), "ownWithoutOpening").isTrue();
		}
	}

	/**
	 * Verifies that a confinement holds where the folder of all requested sessions is a symbolic link, also in a policy
	 * that is combined with another one.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void confinesThroughLinkedNestedRoot() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path store = Files.createDirectories(home.resolve("store"));
			Files.createDirectory(home.resolve(".cat"));
			Path root = Files.createSymbolicLink(NestedSessionFolders.root(home), store);
			Path own = Files.createDirectories(root.resolve("harness-a/session-1/slot-1"));
			ParentPolicy confined = policy(List.of()).confinedTo(List.of(own));
			Path sibling = store.resolve("harness-a/session-1/slot-2");

			for (ParentPolicy checked : List.of(confined, confined.intersect(policy(List.of())),
				policy(List.of()).intersect(confined), ParentPolicy.UNSANDBOXED.intersect(confined),
				confined.intersect(ParentPolicy.UNSANDBOXED)))
			{
				requireThat(checked.mayRead(sibling), "sibling").withContext(checked, "policy").isFalse();
				requireThat(checked.mayRead(store.resolve("harness-a/session-1/slot-1/notes.md")), "own").
					withContext(checked, "policy").isTrue();
			}
		}
	}

	/**
	 * Moves a folder into another one and leaves a symbolic link to it at its old path.
	 *
	 * @param folder the folder to move
	 * @param store  the folder that receives it, which is created if it does not exist
	 * @throws IOException if the folder cannot be moved or linked
	 */
	private static void replaceWithLink(Path folder, Path store) throws IOException
	{
		Path stored = Files.createDirectories(store).resolve(folder.getFileName());
		Files.move(folder, stored);
		Files.createSymbolicLink(folder, stored);
	}

	/**
	 * Returns the policy of a sandboxed parent whose commands may write the given paths.
	 *
	 * @param writeRoots the paths
	 * @return the policy
	 */
	private static ParentPolicy policy(List<Path> writeRoots)
	{
		return new ParentPolicy(true, writeRoots, List.of(), List.of(), List.of(), HostAccess.ALL, false, List.of());
	}
}
