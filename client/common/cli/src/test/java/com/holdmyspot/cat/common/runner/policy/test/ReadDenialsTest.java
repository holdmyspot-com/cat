package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ReadDenials;
import com.holdmyspot.cat.common.runner.policy.ReadDenials.Denial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.testng.annotations.Test;

/**
 * Tests the read denials that the Bubblewrap view masks.
 */
public final class ReadDenialsTest
{
	/**
	 * Creates the test.
	 */
	public ReadDenialsTest()
	{
	}

	/**
	 * Verifies that the denials are the ones that the Bubblewrap view masks: the owner's denied reads and the required
	 * masks, a path inside another denial or inside a re-allowance of the owner left out, and a required mask kept even
	 * when the owner re-allows it.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void readDenialsAreWhatTheBubblewrapViewMasks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-read-denials-")).toRealPath();
			Path outer = Files.createDirectory(root.resolve("outer"));
			Path inner = Files.createDirectory(outer.resolve("inner"));
			Path reallowed = Files.createDirectory(root.resolve("denied-but-reallowed"));
			Path heldOut = Files.createDirectory(root.resolve("held-out"));
			Path single = Files.writeString(root.resolve("single.txt"), "x");
			ParentPolicy owner = new ParentPolicy(true, List.of(root), List.of(), List.of(outer, inner, reallowed,
				heldOut, single), List.of(reallowed, heldOut), HostAccess.ALL, true, List.of());

			List<Denial> denials = ReadDenials.of(owner, List.of(heldOut), "CAT", "hook inspection");

			requireThat(denials.stream().map(Denial::path).toList(), "paths").
				isEqualTo(List.of(heldOut, outer, single));
			requireThat(denials.stream().filter(Denial::mandatory).map(Denial::path).toList(), "mandatory").
				isEqualTo(List.of(heldOut));
		}
	}

	/**
	 * Verifies that an unsandboxed owner with no required mask has nothing to deny.
	 *
	 * @throws IOException if a path cannot be resolved
	 */
	@Test
	public void unsandboxedOwnerDeniesNothing() throws IOException
	{
		requireThat(ReadDenials.of(ParentPolicy.UNSANDBOXED, List.of(), "CAT", "hook inspection"), "denials").
			isEmpty();
	}

	/**
	 * Verifies that a denial of the file system root, which no view can represent, is refused and named.
	 */
	@Test
	public void refusesDenialOfFileSystemRoot()
	{
		Path root = Path.of("/").toAbsolutePath();
		ParentPolicy owner = new ParentPolicy(true, List.of(), List.of(), List.of(root), List.of(),
			HostAccess.ALL, true, List.of());

		IOException failure = expectThrows(IOException.class, () ->
			ReadDenials.of(owner, List.of(), "CAT", "hook inspection"));

		requireThat(failure.getMessage(), "message").contains("CAT cannot represent the owner's read restriction");
	}
}
