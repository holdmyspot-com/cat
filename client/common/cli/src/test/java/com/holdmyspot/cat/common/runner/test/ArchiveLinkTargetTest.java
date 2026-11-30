package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.ArchiveLinkTarget;
import com.holdmyspot.cat.common.runner.ArchiveLinkTarget.Kind;
import java.io.IOException;
import java.nio.file.Path;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests how a receiver reads the text of a symbolic link's target in a request archive, for each host platform.
 */
public final class ArchiveLinkTargetTest
{
	/**
	 * Supplies a target text, the host that reads it and the kind of target that the host reads it as.
	 *
	 * @return the text, the host platform and the expected kind
	 */
	@DataProvider
	public Object[][] targets()
	{
		Platform linux = Platform.LINUX_X64;
		Platform windows = Platform.WINDOWS_X64;
		return new Object[][]
			{
				// A target inside the project reads the same on every host
				{"../shared/guide.md", linux, Kind.RELATIVE},
				{"../shared/guide.md", windows, Kind.RELATIVE},
				{"shared", windows, Kind.RELATIVE},
				// The real target of a link on a POSIX host
				{"/home/user/shared/notes.md", linux, Kind.ABSOLUTE},
				// A Windows host reads a drive-letter path or a UNC path as the real target, whatever the drive's case
				{"C:/Users/runneradmin/AppData/Local/Temp/shared/notes.md", windows, Kind.ABSOLUTE},
				{"c:/Users/RUNNER~1/absent", windows, Kind.ABSOLUTE},
				{"//server/share/notes.md", windows, Kind.ABSOLUTE},
				// A target that is wrong for the host is refused rather than read as a relative target
				{"C:/Users/runneradmin/notes.md", linux, Kind.REFUSED},
				{"/home/user/shared/notes.md", windows, Kind.REFUSED},
				{"C:notes.md", windows, Kind.REFUSED},
				{"C:notes.md", linux, Kind.REFUSED},
				{"///server/share", windows, Kind.REFUSED},
				// The archive spells every separator as a slash, so a backslash is never the separator that it holds
				{"C:\\Users\\runneradmin\\notes.md", windows, Kind.REFUSED},
				{"C:\\Users\\runneradmin\\notes.md", linux, Kind.REFUSED},
				{"..\\shared\\guide.md", windows, Kind.REFUSED},
				{"\\\\server\\share\\notes.md", windows, Kind.REFUSED},
				{"", linux, Kind.REFUSED},
				{"  ", windows, Kind.REFUSED}
			};
	}

	/**
	 * Verifies that each host reads a target's text as its own absolute target, as a relative target or not at all.
	 *
	 * @param text     the text of the link's target
	 * @param platform the host that reads it
	 * @param expected the kind of target that the host reads
	 */
	@Test(dataProvider = "targets")
	public void readsTargetForHost(String text, Platform platform, Kind expected)
	{
		requireThat(ArchiveLinkTarget.classify(text, platform), "kind").isEqualTo(expected);
	}

	/**
	 * Verifies that the text that the sender writes for a path uses a slash for every separator and names the path
	 * that the receiver reads on the same host.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void writesSlashes() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			Path target = jvm.temporaryDirectory().resolve("shared").resolve("notes.md").toAbsolutePath().normalize();
			String text = ArchiveLinkTarget.text(target);
			requireThat(text.contains("\\"), "containsBackslash").isFalse();
			requireThat(ArchiveLinkTarget.classify(text, Platform.current()), "kind").isEqualTo(Kind.ABSOLUTE);
			requireThat(Path.of(text), "parsed").isEqualTo(target);
		}
	}
}
