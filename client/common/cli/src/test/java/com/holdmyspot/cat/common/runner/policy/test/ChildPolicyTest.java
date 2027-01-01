package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.MissingPermissionsException;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests that {@link ChildPolicy#intersect(ParentPolicy, ChildNeeds)} gives a child session its needs when its
 * parent's policy allows them, and refuses the child, naming every write and host that the parent's policy lacks,
 * when it does not. Each test's parent policy and child needs name folders in a temporary directory that stands for
 * the user's file system.
 */
public final class ChildPolicyTest
{
	/**
	 * Creates the test.
	 */
	public ChildPolicyTest()
	{
	}

	/**
	 * Returns a sandboxed parent policy with no network.
	 *
	 * @param writeRoots   the folders that the parent may write
	 * @param writeDenials the paths inside them that the parent may not write
	 * @param readDenials  the paths that the parent may not read
	 * @param reallowances the paths inside read denials that the parent may read
	 * @return the policy
	 */
	private static ParentPolicy sandboxed(List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> reallowances)
	{
		return new ParentPolicy(true, writeRoots, writeDenials, readDenials, reallowances, HostAccess.NONE, false,
			List.of());
	}

	/**
	 * Returns a sandboxed parent policy that writes nothing and denies no reads.
	 *
	 * @param hosts             the hosts that the parent may reach
	 * @param allowLocalBinding {@code true} if the parent may listen on local addresses
	 * @return the policy
	 */
	private static ParentPolicy network(HostAccess hosts, boolean allowLocalBinding)
	{
		return new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), hosts, allowLocalBinding, List.of());
	}

	/**
	 * Verifies that a child that needs a write outside every folder that its parent may write is refused, and the
	 * refusal names that write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWriteOutsideParentWrites() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path cache = Files.createDirectory(root.resolve("cache"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(project), List.of(), List.of(), List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(cache), List.of(), Set.of())));

			requireThat(refusal.getMessage(), "message").contains(cache.toString());
		}
	}

	/**
	 * Verifies that write roots that the parent's commands may be unable to write give a child no write outside its
	 * session folder, while write roots that they may write beyond still give one.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void grantsNoWriteOfUncertainRoots() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path cache = Files.createDirectory(root.resolve("cache"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(cache), List.of(), List.of(), List.of());
			ChildNeeds needs = new ChildNeeds(sessionFolder, List.of(cache), List.of(), Set.of());

			ParentPolicy more = parent.withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));
			requireThat(ChildPolicy.intersect(more, needs).writeRoots(), "writeRoots").
				isEqualTo(List.of(sessionFolder, cache));

			ParentPolicy less = parent.withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_LESS));
			MissingPermissionsException refusal = expectThrows(MissingPermissionsException.class,
				() -> ChildPolicy.intersect(less, needs));
			requireThat(refusal.writes(), "writes").isEqualTo(List.of(cache));
		}
	}

	/**
	 * Verifies that a child that needs several writes and hosts that its parent's policy lacks is refused once, and
	 * that the refusal names every one of them and none that the parent allows.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesEveryMissingWriteAndHost() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path allowed = Files.createDirectory(project.resolve("allowed"));
			Path firstCache = Files.createDirectory(root.resolve("first-cache"));
			Path secondCache = Files.createDirectory(root.resolve("second-cache"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("allowed.example")), false, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(firstCache, allowed, secondCache),
					List.of(), Set.of("allowed.example", "first.example", "second.example"))));

			requireThat(refusal.getMessage(), "message").contains(firstCache.toString()).
				contains(secondCache.toString()).contains("first.example").contains("second.example").
				doesNotContain(allowed.toString()).doesNotContain("allowed.example");
		}
	}

	/**
	 * Verifies that a write that a child needs inside a folder its parent may write is given to the child.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsWriteInsideParentWrites() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path build = Files.createDirectory(project.resolve("build"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(project), List.of(), List.of(), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(build), List.of(),
				Set.of()));

			requireThat(child.writeRoots(), "writeRoots").isEqualTo(List.of(sessionFolder, build));
		}
	}

	/**
	 * Verifies that a child that needs a write inside a path that its parent may not write is refused, and the
	 * refusal names the write and the path that its parent may not write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWriteInsideParentWriteDenial() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path git = Files.createDirectory(project.resolve(".git"));
			Path hooks = git.resolve("hooks");
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(project), List.of(git), List.of(), List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(hooks), List.of(), Set.of())));

			requireThat(refusal.getMessage(), "message").contains(hooks.toString()).contains(git.toString());
		}
	}

	/**
	 * Verifies that a write inside the child's own session folder is given to the child even though its parent may not
	 * write the session folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsWriteInsideSessionFolder() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			Path requests = Files.createDirectory(sessionFolder.resolve("requests"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(requests), List.of(),
				Set.of()));

			requireThat(child.writeRoots(), "writeRoots").isEqualTo(List.of(sessionFolder, requests));
		}
	}

	/**
	 * Verifies that a child's session folder is writable even though it lies outside every folder that its parent may
	 * write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsSessionFolderOutsideParentWrites() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path sessions = root.resolve("sessions");
			Path sessionFolder = Files.createDirectories(sessions.resolve("requests/id/session"));
			ParentPolicy parent = sandboxed(List.of(root), List.of(sessions), List.of(), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(), List.of(), Set.of()));

			requireThat(child.writeRoots(), "writeRoots").isEqualTo(List.of(sessionFolder));
			requireThat(child.writeDenials(), "writeDenials").isEmpty();
		}
	}

	/**
	 * Verifies that a child may not read any path that its parent may not read, in addition to the paths that the
	 * child itself must not read.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsEveryParentReadDenial() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path secrets = Files.createDirectory(root.resolve("secrets"));
			Path keys = root.resolve("keys");
			Path login = root.resolve("login.json");
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(secrets, keys), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(), List.of(login),
				Set.of()));

			requireThat(Set.copyOf(child.readDenials()), "readDenials").isEqualTo(Set.of(secrets, keys, login));
		}
	}

	/**
	 * Verifies that a path inside a parent's read denial that the parent may read again stays readable for the child
	 * unless the child must not read a path inside it or around it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void dropsReallowanceThatReopensChildDenial() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path config = Files.createDirectory(home.resolve("config"));
			Path plugins = Files.createDirectory(home.resolve("plugins"));
			Path docs = Files.createDirectory(home.resolve("docs"));
			Path pluginData = Files.createDirectory(plugins.resolve("data"));
			Path login = config.resolve("login.json");
			Path sessionFolder = Files.createDirectory(home.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(home), List.of(config, pluginData, docs));

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(), List.of(login,
				plugins), Set.of()));

			requireThat(child.readReallowances(), "readReallowances").isEqualTo(List.of(docs));
		}
	}

	/**
	 * Returns parent host access with the hosts that a child that needs {@code api.example.com},
	 * {@code mirror.other.org} and {@code model.test} lacks under it.
	 *
	 * @return each parent access and the child's hosts that it does not allow
	 */
	@DataProvider
	public Object[][] hostAccess()
	{
		return new Object[][]
			{
				{HostAccess.ALL, Set.of()},
				{HostAccess.listed(Set.of("API.example.com", "*.other.org", "unused.test", "*.model.test")),
					Set.of("model.test")},
				{HostAccess.listed(Set.of("*.model.test", "example.com")),
					Set.of("api.example.com", "mirror.other.org", "model.test")},
				{HostAccess.NONE, Set.of("api.example.com", "mirror.other.org", "model.test")}
			};
	}

	/**
	 * Verifies that a child reaches every host it needs when its parent may reach them, and is otherwise refused with
	 * a refusal that names each host that its parent may not reach and no other.
	 *
	 * @param parentHosts the hosts that the parent may reach
	 * @param missing     the hosts that the child needs and the parent may not reach
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "hostAccess")
	public void requiresParentToReachChildHosts(HostAccess parentHosts, Set<String> missing) throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path sessionFolder = cleanup.add(Files.createTempDirectory("cat-policy-"));
			Set<String> needed = Set.of("api.example.com", "mirror.other.org", "model.test");
			ChildNeeds needs = new ChildNeeds(sessionFolder, List.of(), List.of(), needed);

			if (missing.isEmpty())
			{
				ChildPolicy child = ChildPolicy.intersect(network(parentHosts, false), needs);
				requireThat(child.hosts(), "hosts").isEqualTo(needed);
				return;
			}
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(network(parentHosts, false), needs));

			String message = refusal.getMessage();
			for (String host : needed)
			{
				if (missing.contains(host))
					requireThat(message, "message").contains(host);
				else
					requireThat(message, "message").doesNotContain(host);
			}
		}
	}

	/**
	 * Returns whether a parent may listen on local addresses and the hosts that a child needs, with whether the child
	 * may then listen on local addresses.
	 *
	 * @return each case
	 * @throws UnknownHostException if an address cannot be formed
	 */
	@DataProvider
	public Object[][] localBinding() throws UnknownHostException
	{
		String privateAddress = address(10, 1, 2, 3);
		return new Object[][]
			{
				{true, Set.of("localhost"), true},
				{true, Set.of(InetAddress.getLoopbackAddress().getHostAddress()), true},
				{true, Set.of("[::1]"), true},
				{true, Set.of(privateAddress), true},
				{true, Set.of(address(192, 168, 1, 2)), true},
				{true, Set.of(address(169, 254, 1, 2)), true},
				{true, Set.of(address(0, 0, 0, 0)), true},
				{true, Set.of("[fd12:3456::1]"), true},
				{true, Set.of("[fe80::1]"), true},
				{true, Set.of("api.example.com", "[2001:db8::1]"), false},
				{false, Set.of("localhost"), false},
				{false, Set.of(privateAddress), false}
			};
	}

	/**
	 * Returns the literal form of an IPv4 address.
	 *
	 * @param octets the address's four octets
	 * @return the address in dotted-decimal form
	 * @throws UnknownHostException if the address cannot be formed
	 */
	private static String address(int... octets) throws UnknownHostException
	{
		byte[] bytes = new byte[octets.length];
		for (int i = 0; i < octets.length; ++i)
			bytes[i] = (byte) octets[i];
		return InetAddress.getByAddress(bytes).getHostAddress();
	}

	/**
	 * Verifies that a child may listen on local addresses only when its parent may and the child needs a host that
	 * Codex's network proxy blocks without that permission: {@code localhost}, or a literal loopback, private,
	 * link-local or unspecified address.
	 *
	 * @param parentAllows {@code true} if the parent may listen on local addresses
	 * @param hosts        the hosts that the child needs
	 * @param expected     {@code true} if the child may listen on local addresses
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "localBinding")
	public void bindsLocallyOnlyForParentAndLocalHost(boolean parentAllows, Set<String> hosts, boolean expected)
		throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path sessionFolder = cleanup.add(Files.createTempDirectory("cat-policy-"));

			ChildPolicy child = ChildPolicy.intersect(network(HostAccess.ALL, parentAllows), new ChildNeeds(sessionFolder,
				List.of(), List.of(), hosts));

			requireThat(child.allowLocalBinding(), "allowLocalBinding").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that the child of a parent whose commands are unrestricted gets exactly its needs.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void givesUnsandboxedParentsChildItsNeeds() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			Path cache = root.resolve("cache");
			Path login = root.resolve("login.json");

			ChildPolicy child = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(cache),
				List.of(login), Set.of("api.example.com", "localhost")));

			requireThat(child, "child").isEqualTo(new ChildPolicy(true, List.of(sessionFolder, cache), List.of(),
				List.of(login), List.of(), Set.of("api.example.com", "localhost"), true, Map.of(), List.of(), List.of()));
		}
	}

	/**
	 * Verifies that the child of a parent whose commands are unrestricted may listen on local addresses when it needs a
	 * private address, which Codex's network proxy blocks without that permission.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void bindsLocallyForUnsandboxedPrivateHost() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path sessionFolder = cleanup.add(Files.createTempDirectory("cat-policy-"));

			ChildPolicy child = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(),
				List.of(), Set.of(address(192, 168, 1, 2))));

			requireThat(child.allowLocalBinding(), "allowLocalBinding").isTrue();
		}
	}

	/**
	 * Verifies that a parent's write root named through a symbolic link, and child writes named with {@code ..}, are
	 * compared by the folders that they reach.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void comparesPathsByRealPath() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path link = Files.createSymbolicLink(root.resolve("link"), project);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			Path cache = project.resolve("cache");
			Path escapingCache = project.resolve("../outside/cache");
			Path returningCache = outside.resolve("../project/build");
			ParentPolicy parent = sandboxed(List.of(link), List.of(), List.of(), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(cache, returningCache),
				List.of(), Set.of()));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(escapingCache), List.of(),
					Set.of())));

			requireThat(child.writeRoots(), "writeRoots").isEqualTo(List.of(sessionFolder, cache, project.resolve("build")));
			requireThat(refusal.getMessage(), "message").contains(outside.resolve("cache").toString());
		}
	}

	/**
	 * Verifies that a child write named through a symbolic link whose target does not exist yet compares by that
	 * target, so that a link inside a parent's write root cannot give the child a write outside it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void comparesDanglingLinkByTarget() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path link = Files.createSymbolicLink(project.resolve("link"), root.resolve("outside/missing"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(project), List.of(), List.of(), List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(link.resolve("cache")), List.of(),
					Set.of())));

			requireThat(refusal.getMessage(), "message").contains(root.resolve("outside/missing/cache").toString());
		}
	}

	/**
	 * Verifies that a session that a bounded session requests gets the writes inside the bound's write roots, the
	 * bound's read denials and the hosts of the bound that it needs.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void boundGivesRequestedSessionWhatItAllows() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			Path work = Files.createDirectory(sessionFolder.resolve("work"));
			Path requested = Files.createDirectory(sessionFolder.resolve("requested"));
			Path secret = Files.createDirectory(root.resolve("secret"));
			ChildPolicy bound = new ChildPolicy(List.of(sessionFolder), List.of(), List.of(secret), List.of(),
				Set.of("model.example"), false);

			ChildPolicy child = ChildPolicy.intersect(bound.asParentPolicy(), new ChildNeeds(requested,
				List.of(work), List.of(), Set.of("model.example")));

			requireThat(child.writeRoots(), "writeRoots").isEqualTo(List.of(requested, work));
			requireThat(child.readDenials(), "readDenials").isEqualTo(List.of(secret));
			requireThat(child.hosts(), "hosts").isEqualTo(Set.of("model.example"));
		}
	}

	/**
	 * Verifies that a session that a bounded session requests is refused when it needs a write or a host beyond the
	 * bound, and the refusal names them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void boundRefusesRequestedSessionNeedingMore() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			Path requested = Files.createDirectory(sessionFolder.resolve("requested"));
			Path cache = Files.createDirectory(root.resolve("cache"));
			ChildPolicy bound = new ChildPolicy(List.of(sessionFolder), List.of(), List.of(), List.of(),
				Set.of("model.example"), false);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(bound.asParentPolicy(), new ChildNeeds(requested, List.of(cache),
					List.of(), Set.of("model.example", "other.example"))));

			requireThat(refusal.getMessage(), "message").contains(cache.toString()).contains("other.example").
				doesNotContain("model.example");
		}
	}

	/**
	 * Verifies that a session that a bounded session without hosts requests is refused when it needs a host.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void boundWithoutHostsRefusesHost() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ChildPolicy bound = new ChildPolicy(List.of(sessionFolder), List.of(), List.of(), List.of(), Set.of(), false);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ChildPolicy.intersect(bound.asParentPolicy(), new ChildNeeds(sessionFolder, List.of(), List.of(),
					Set.of("model.example"))));

			requireThat(refusal.getMessage(), "message").contains("model.example");
		}
	}

	/**
	 * Verifies that a policy made to leave paths readable replaces each read denial that holds one of them with the
	 * denial of everything else in it, except the policy's write roots, and keeps every other denial.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavingReadableCarvesDenialsAroundPaths() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path holder = Files.createDirectories(root.resolve("slots"));
			Path own = Files.createDirectories(holder.resolve("a/own"));
			Path home = Files.createDirectories(own.resolve("home"));
			Path responses = Files.createDirectories(own.resolve("responses"));
			Path record = Files.writeString(own.resolve("session.json"), "{}");
			Path sibling = Files.createDirectories(holder.resolve("a/sibling"));
			Path other = Files.createDirectories(holder.resolve("b"));
			Path secret = Files.createDirectories(root.resolve("secret"));
			ChildPolicy policy = new ChildPolicy(List.of(home), List.of(), List.of(holder, secret), List.of(),
				Set.of(), false);

			ChildPolicy carved = policy.leavingReadable(List.of(responses));

			requireThat(Set.copyOf(carved.readDenials()), "readDenials").
				isEqualTo(Set.of(record, sibling, other, secret));
			requireThat(carved.writeRoots(), "writeRoots").isEqualTo(List.of(home));
			requireThat(policy.leavingReadable(List.of(root.resolve("elsewhere"))).readDenials(), "unrelated").
				isEqualTo(List.of(holder, secret));
		}
	}

	/**
	 * Verifies that denying writes adds the paths inside the write roots to the write denials, once, and leaves out a
	 * path that no write root holds, which the commands cannot write anyway.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void deniesWritesInsideWriteRootsOnly() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-deny-writes-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home"));
			Path plugins = Files.createDirectories(home.resolve(".claude/plugins"));
			Path elsewhere = Files.createDirectories(root.resolve("elsewhere"));
			ChildPolicy policy = new ChildPolicy(List.of(home), List.of(), List.of(), List.of(), Set.of(), false);

			ChildPolicy denied = policy.denyingWrites(List.of(plugins, elsewhere));

			requireThat(denied.writeDenials(), "writeDenials").isEqualTo(List.of(plugins));
			requireThat(denied.writeRoots(), "writeRoots").isEqualTo(policy.writeRoots());
			requireThat(denied.denyingWrites(List.of(plugins)), "again").isEqualTo(denied);
			requireThat(policy.denyingWrites(List.of(elsewhere)), "outsideOnly").isEqualTo(policy);
		}
	}

	/**
	 * Verifies that denying reads adds the paths to the read denials and drops each read re-allowance that holds one of
	 * them or lies inside one, so that the policy reports them unreadable, and that the parent's read denials and
	 * re-allowances stay.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void deniesReadsDespiteReallowances() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-deny-reads-")).toRealPath();
			Path docs = Files.createDirectory(home.resolve("docs"));
			Path secret = docs.resolve("secret");
			Path cache = Files.createDirectory(home.resolve("cache"));
			Path cachedData = Files.createDirectory(cache.resolve("data"));
			Path plugins = Files.createDirectory(home.resolve("plugins"));
			Path session = Files.createDirectory(home.resolve("session"));
			ChildPolicy policy = new ChildPolicy(List.of(session), List.of(), List.of(home),
				List.of(docs, cachedData, plugins), Set.of(), false);

			ChildPolicy denied = policy.denyingReads(List.of(secret, cache));

			requireThat(denied.readDenials(), "readDenials").isEqualTo(List.of(home, secret, cache));
			requireThat(denied.readReallowances(), "readReallowances").isEqualTo(List.of(plugins));
			requireThat(denied.asParentPolicy().readDenial(secret), "secretDenial").isNotEqualTo(Optional.empty());
			requireThat(denied.parentReadDenials(), "parentReadDenials").isEqualTo(policy.parentReadDenials());
			requireThat(denied.parentReadReallowances(), "parentReadReallowances").
				isEqualTo(policy.parentReadReallowances());
		}
	}

	/**
	 * Verifies that a policy without a sandbox says so through every derived policy, and that a session it bounds
	 * in turn gets no sandbox either, while a sandboxed policy keeps its harness's sandbox selection.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsSandboxType() throws IOException
	{
		// Requirement: R-I42
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path session = Files.createDirectory(root.resolve("session"));
			Path denied = Files.createDirectory(root.resolve("denied"));
			Files.createDirectory(denied.resolve("inside"));
			ChildPolicy sandboxed = ChildPolicy.intersect(new ParentPolicy(true, List.of(root), List.of(),
				List.of(), List.of(), HostAccess.ALL, false, List.of()),
				new ChildNeeds(session, List.of(), List.of(denied), Set.of())).
				withSandboxSelection(Map.of("windows.sandbox", "unelevated"));
			ChildPolicy unsandboxed = sandboxed.unsandboxed();

			requireThat(sandboxed.sandboxed(), "sandboxed").isTrue();
			requireThat(unsandboxed.sandboxed(), "unsandboxed").isFalse();
			requireThat(unsandboxed.sandboxSelection(), "unsandboxed.sandboxSelection()").isEmpty();
			requireThat(unsandboxed.asParentPolicy(), "asParentPolicy").isEqualTo(ParentPolicy.UNSANDBOXED);
			List<Path> readable = List.of(denied.resolve("inside"));
			for (ChildPolicy policy : List.of(sandboxed, unsandboxed))
			{
				requireThat(policy.leavingReadable(readable).sandboxed(), "leavingReadable").
					isEqualTo(policy.sandboxed());
				requireThat(policy.leavingReadable(readable).sandboxSelection(), "leavingReadableSelection").
					isEqualTo(policy.sandboxSelection());
				requireThat(policy.denyingWrites(List.of(session.resolve("x"))).sandboxed(), "denyingWrites").
					isEqualTo(policy.sandboxed());
				requireThat(policy.denyingWrites(List.of(session.resolve("x"))).sandboxSelection(),
					"denyingWritesSelection").isEqualTo(policy.sandboxSelection());
			}
		}
	}

	/**
	 * Verifies that a policy without read denials lets the commands read every path that the policy denied, keeps
	 * every other component, and bounds a child that is denied no read either.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void dropsReadDenials() throws IOException
	{
		// Requirement: R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path session = Files.createDirectory(root.resolve("session"));
			Path denied = Files.createDirectory(root.resolve("denied"));
			Path inside = Files.createDirectory(denied.resolve("inside"));
			Path cache = Files.createDirectory(root.resolve("cache"));
			ChildPolicy policy = ChildPolicy.intersect(new ParentPolicy(true, List.of(root), List.of(),
				List.of(denied), List.of(inside), HostAccess.ALL, true, List.of()),
				new ChildNeeds(session, List.of(cache), List.of(), Set.of("example.com"))).
				denyingWrites(List.of(session.resolve("x"))).
				withSandboxSelection(Map.of("windows.sandbox", "unelevated"));
			requireThat(policy.readDenials(), "readDenials").isNotEmpty();
			requireThat(policy.readReallowances(), "readReallowances").isNotEmpty();

			ChildPolicy readable = policy.withoutReadDenials();

			requireThat(readable.readDenials(), "readable.readDenials()").isEmpty();
			requireThat(readable.readReallowances(), "readable.readReallowances()").isEmpty();
			requireThat(readable.asParentPolicy().readDenials(), "asParentPolicy.readDenials()").isEmpty();
			requireThat(readable.sandboxed(), "sandboxed").isEqualTo(policy.sandboxed());
			requireThat(readable.writeRoots(), "writeRoots").isEqualTo(policy.writeRoots());
			requireThat(readable.writeDenials(), "writeDenials").isEqualTo(policy.writeDenials());
			requireThat(readable.hosts(), "hosts").isEqualTo(policy.hosts());
			requireThat(readable.allowLocalBinding(), "allowLocalBinding").isEqualTo(policy.allowLocalBinding());
			requireThat(readable.sandboxSelection(), "sandboxSelection").isEqualTo(policy.sandboxSelection());
		}
	}

	/**
	 * Verifies that a child records the read denials of its parent apart from the ones that its launch sets, so that
	 * the denials of the requesting session can be told from the denials that the launch adds.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void recordsParentDenialsApartFromLaunch() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path secrets = Files.createDirectory(root.resolve("secrets"));
			Path keys = root.resolve("keys");
			Path login = root.resolve("login.json");
			Path project = Files.createDirectory(root.resolve("project"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(secrets, keys), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(),
				List.of(login, project), Set.of()));

			requireThat(Set.copyOf(child.parentReadDenials()), "parentReadDenials").isEqualTo(Set.of(secrets, keys));
			requireThat(Set.copyOf(child.readDenials()), "readDenials").isEqualTo(Set.of(secrets, keys, login, project));
		}
	}

	/**
	 * Verifies that a child of a parent whose commands are unrestricted has no parent read denial, because the parent
	 * denies nothing, and keeps the denials that its launch sets.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void recordsNoDenialsForUnsandboxedParent() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));

			ChildPolicy child = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(),
				List.of(project), Set.of()));

			requireThat(child.parentReadDenials(), "parentReadDenials").isEmpty();
			requireThat(child.readDenials(), "readDenials").isEqualTo(List.of(project));
		}
	}

	/**
	 * Verifies that a read denial that the child's launch sets keeps the child's commands from reading what it holds,
	 * although the parent does not deny it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsLaunchReadDenialInChildPolicy() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(), List.of());

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(),
				List.of(project), Set.of()));

			requireThat(child.asParentPolicy().mayRead(project.resolve("file")), "mayRead").isFalse();
		}
	}

	/**
	 * Verifies that the parent's read denial of a file is the one that the parent sets, whether it holds the file or the
	 * file holds it, and that a denial that only the child's launch sets, or that a re-allowance of the parent reopens,
	 * is not the parent's.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesOnlyParentReadDenialOfFile() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path secrets = Files.createDirectory(root.resolve("secrets"));
			Path open = Files.createDirectory(secrets.resolve("open"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(secrets), List.of(open));

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(),
				List.of(project), Set.of()));

			requireThat(child.parentReadDenial(secrets.resolve("key")), "heldByDenial").
				isEqualTo(Optional.of(secrets));
			requireThat(child.parentReadDenial(root), "holdingDenial").isEqualTo(Optional.of(secrets));
			requireThat(child.parentReadDenial(project.resolve("login.json")), "launchOnly").isEqualTo(Optional.empty());
			requireThat(child.parentReadDenial(open.resolve("key")), "reallowed").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a parent that denies a wide folder and re-allows the project inside it may read a file in the
	 * project although its child's launch also denies the project, which drops the re-allowance from the child's own
	 * policy, and that the parent still may not read what lies elsewhere in the wide folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void recordsReallowancesBeforeLaunchDenial() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path project = Files.createDirectory(home.resolve("project"));
			Path elsewhere = Files.createDirectory(home.resolve("elsewhere"));
			Path sessionFolder = Files.createDirectory(home.resolve("session"));
			ParentPolicy parent = sandboxed(List.of(), List.of(), List.of(home), List.of(project));

			ChildPolicy child = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(),
				List.of(project), Set.of()));

			requireThat(child.readReallowances(), "readReallowances").isEmpty();
			requireThat(child.parentReadReallowances(), "parentReadReallowances").isEqualTo(List.of(project));
			requireThat(child.parentReadDenial(project.resolve("source/login.json")), "inProject").
				isEqualTo(Optional.empty());
			requireThat(child.parentReadDenial(elsewhere.resolve("login.json")), "elsewhere").
				isEqualTo(Optional.of(home));
			requireThat(child.asParentPolicy().mayRead(project.resolve("source/login.json")), "childMayRead").isFalse();
		}
	}

	/**
	 * Verifies that a policy that is built without saying which of its denials are its parent's treats all of them as
	 * the parent's, so that a check of the parent's reach refuses at least what it did before the parent's denials
	 * were recorded.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void treatsEveryDenialOfPlainPolicyAsParents() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path secret = Files.createDirectory(root.resolve("secret"));
			ChildPolicy policy = new ChildPolicy(List.of(root), List.of(), List.of(secret), List.of(), Set.of(), false);

			requireThat(policy.parentReadDenial(secret.resolve("login.json")), "denial").
				isEqualTo(Optional.of(secret));
		}
	}

	/**
	 * Verifies that a policy refuses a parent read denial that its read denials do not hold, because the child's
	 * commands could then read what the parent denies.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesParentDenialThatIsNoReadDenial() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path secret = Files.createDirectory(root.resolve("secret"));
			Path other = Files.createDirectory(root.resolve("other"));

			IllegalArgumentException refusal = expectThrows(IllegalArgumentException.class,
				() -> new ChildPolicy(true, List.of(root), List.of(), List.of(secret), List.of(), Set.of(), false,
					Map.of(), List.of(other), List.of()));

			requireThat(refusal.getMessage(), "message").contains("parentReadDenials").contains(other.toString());
		}
	}

	/**
	 * Returns what a reading lets the commands of a session above the policy's session write.
	 *
	 * @param writeRoots    the folders that those commands may write
	 * @param uncertainties how their writes may differ from {@code writeRoots}
	 * @return the writes
	 */
	private static ParentWrites writes(List<Path> writeRoots, Set<WriteUncertainty> uncertainties)
	{
		return new ParentWrites(writeRoots, List.of(), List.of(), uncertainties);
	}

	/**
	 * Verifies that a program is refused, by name, when the commands of a session above the policy's session may write
	 * it, although another reading of that session's policy does not let them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesProgramThatParentMayWrite() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path program = Files.createFile(programs.resolve("bwrap"));
			ChildPolicy policy = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of(), false).withParentWrites(List.of(writes(List.of(), Set.of()), writes(List.of(programs),
					Set.of())));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> policy.requireParentCannotChange(program));

			requireThat(refusal.getMessage(), "message").contains("CAT will not run " + program + " outside the sandbox").
				contains("lets its commands write " + program + ",");
		}
	}

	/**
	 * Verifies that a program is refused when the commands above may write more than CAT read and nothing keeps the
	 * program from them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesProgramUnderUnreadWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path program = Files.createFile(root.resolve("bwrap"));
			ChildPolicy policy = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of(), false).withParentWrites(List.of(writes(List.of(), Set.of(WriteUncertainty.MAY_WRITE_MORE))));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> policy.requireParentCannotChange(program));

			requireThat(refusal.getMessage(), "message").contains(program.toString());
		}
	}

	/**
	 * Verifies that a relative program path is refused under a sandboxed session above, since the folder that it is run
	 * from decides which file it names.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesRelativeProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			ChildPolicy policy = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of(), false).withParentWrites(List.of(writes(List.of(), Set.of())));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> policy.requireParentCannotChange(Path.of("tools/bwrap")));

			requireThat(refusal.getMessage(), "message").
				contains("CAT will not run " + Path.of("tools/bwrap") + " outside the sandbox");
		}
	}

	/**
	 * Verifies that a program that the commands above cannot change passes, and that every program passes when no
	 * session above has a sandbox.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a program is refused, which fails the test
	 */
	@Test
	public void acceptsProgramParentCannotChange() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path program = Files.createFile(root.resolve("bwrap"));
			ChildPolicy unbounded = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of(), false);

			unbounded.withParentWrites(List.of(writes(List.of(root.resolve("project")), Set.of()))).
				requireParentCannotChange(program);
			unbounded.requireParentCannotChange(program);
			unbounded.requireParentCannotChange(Path.of("tools/bwrap"));
		}
	}

	/**
	 * Verifies that the policy that bounds a requested session records what the requesting session's commands may write,
	 * beside what the commands of the sessions above it may write, and records nothing for a session without a sandbox.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void boundsRequestedSessionByOwnWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path session = root.resolve("session");
			Path denied = session.resolve("plugins");
			ParentWrites above = writes(List.of(root.resolve("project")), Set.of());
			ChildPolicy policy = new ChildPolicy(List.of(session), List.of(denied), List.of(), List.of(), Set.of(), false).
				withParentWrites(List.of(above));

			requireThat(policy.boundForRequestedSession().parentWrites(), "parentWrites").isEqualTo(List.of(above,
				new ParentWrites(List.of(session), List.of(denied), List.of(), Set.of())));
			requireThat(policy.unsandboxed().boundForRequestedSession(), "unsandboxed").
				isEqualTo(policy.unsandboxed());
		}
	}

	/**
	 * Verifies that the session that a bounded launch starts keeps what the commands above it may write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void sessionKeepsBoundsParentWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path session = root.resolve("session");
			ParentWrites above = writes(List.of(root.resolve("project")), Set.of());
			ChildPolicy bound = new ChildPolicy(List.of(session), List.of(), List.of(), List.of(), Set.of(), false).
				withParentWrites(List.of(above));
			ChildPolicy policy = new ChildPolicy(List.of(session), List.of(), List.of(), List.of(), Set.of(), false);

			requireThat(policy.inheriting(bound).parentWrites(), "parentWrites").isEqualTo(List.of(above));
		}
	}

	/**
	 * Verifies that a session that a confined session requests reads its own folder and no other requested session's,
	 * its requester's and one created after its launch included.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void confinesGrandchildToItsOwnFolder() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path root = NestedSessionFolders.root(home);
			Path requester = Files.createDirectories(root.resolve("harness-a/session-1/slot-1"));
			Path own = Files.createDirectories(root.resolve("harness-a/session-2/slot-1"));

			ParentPolicy child = ChildPolicy.intersect(confinedParent(home, requester),
				new ChildNeeds(own, List.of(), List.of(), Set.of())).asParentPolicy();

			requireThat(child.mayRead(own.resolve("notes.md")), "own").isTrue();
			requireThat(child.mayRead(requester.resolve("notes.md")), "requester").isFalse();
			requireThat(child.mayRead(root.resolve("harness-a/session-2/slot-2")), "laterSibling").isFalse();
		}
	}

	/**
	 * Verifies that a child whose folder is not a requested session's keeps its requester's confinement, and that the
	 * child of an unconfined parent is not confined.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsRequesterConfinementElsewhere() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path root = NestedSessionFolders.root(home);
			Path requester = Files.createDirectories(root.resolve("harness-a/session-1/slot-1"));
			Path sibling = root.resolve("harness-a/session-1/slot-2");
			Path project = Files.createDirectory(home.resolve("project"));
			ChildNeeds needs = new ChildNeeds(project, List.of(), List.of(), Set.of());
			ParentPolicy unconfined = new ParentPolicy(true, List.of(home), List.of(), List.of(), List.of(), HostAccess.ALL,
				false, List.of());

			ParentPolicy child = ChildPolicy.intersect(confinedParent(home, requester), needs).asParentPolicy();
			ParentPolicy open = ChildPolicy.intersect(unconfined,
				new ChildNeeds(requester, List.of(), List.of(), Set.of())).asParentPolicy();

			requireThat(child.mayRead(requester.resolve("notes.md")), "requester").isTrue();
			requireThat(child.mayRead(sibling), "sibling").isFalse();
			requireThat(open.mayRead(sibling), "unconfinedSibling").isTrue();
		}
	}

	/**
	 * Returns the policy of a sandboxed parent that may write a home folder and whose reads are confined to a session's
	 * folder.
	 *
	 * @param home   the home folder
	 * @param folder the session's folder
	 * @return the policy
	 */
	private static ParentPolicy confinedParent(Path home, Path folder)
	{
		return new ParentPolicy(true, List.of(home), List.of(), List.of(), List.of(), HostAccess.ALL, false, List.of()).
			confinedTo(List.of(folder));
	}

	/**
	 * Verifies that a session whose folder lies in a requested session's folder is refused a write that holds the folder
	 * of all requested sessions, but not a write beside it, and that a session whose folder lies elsewhere is not
	 * limited.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWriteHoldingNestedRoot() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
			Path root = NestedSessionFolders.root(home);
			Path session = Files.createDirectories(root.resolve("harness-a/session-1/slot"));
			Path project = Files.createDirectory(home.resolve("project"));
			ChildPolicy holding = new ChildPolicy(List.of(session, home), List.of(), List.of(), List.of(), Set.of(), false);
			ChildPolicy beside = new ChildPolicy(List.of(session, project), List.of(), List.of(), List.of(), Set.of(),
				false);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> holding.requireNoWriteHoldingNestedRoot(session));

			requireThat(refusal.getMessage(), "message").contains("may write " + home + ",").contains("holds " + root);
			beside.requireNoWriteHoldingNestedRoot(session);
			holding.requireNoWriteHoldingNestedRoot(project);
		}
	}
}
