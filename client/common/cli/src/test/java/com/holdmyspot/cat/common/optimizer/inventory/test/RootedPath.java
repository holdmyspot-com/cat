package com.holdmyspot.cat.common.optimizer.inventory.test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;

/**
 * A path that has a root and is not absolute, as {@code \external\x} is on Windows, where a path needs a drive to be
 * absolute. The JDK builds such a path only on Windows, so this wraps a path of the running platform and reports it as
 * not absolute. Its parents are rooted and not absolute too.
 * <p>
 * Only the answers to {@link #isAbsolute()}, {@link #getRoot()} and {@link #getParent()} match Windows. The
 * comparisons follow the host platform and do not: {@link #startsWith(Path)}, {@link #endsWith(Path)},
 * {@link #compareTo(Path)} and {@link #equals(Object)} compare the wrapped path, so {@code \proj\x} here starts with
 * {@code /proj} where on Windows it does not start with {@code C:\proj}, and sorting it with a path of the host's
 * own type throws where on Windows the paths of one file system sort together. A test that uses it must hold no
 * other path in the same sorted collection and must not depend on these comparisons.
 */
final class RootedPath implements Path
{
	private final Path delegate;

	/**
	 * Creates a rooted path that is not absolute.
	 *
	 * @param text the text of an absolute path of the running platform, such as {@code /external/x}
	 * @return the path
	 * @throws IllegalArgumentException if {@code text} is not an absolute path of the running platform
	 */
	static RootedPath of(String text)
	{
		Path path = Path.of(text);
		if (path.getRoot() == null)
			throw new IllegalArgumentException(text + " has no root");
		return new RootedPath(path);
	}

	/**
	 * Creates a rooted path.
	 *
	 * @param delegate a path with a root
	 */
	private RootedPath(Path delegate)
	{
		this.delegate = delegate;
	}

	/**
	 * Returns the path that this one wraps, for a method that takes a path of the running platform.
	 *
	 * @param other a path
	 * @return {@code other}, or the path that {@code other} wraps
	 */
	private static Path unwrap(Path other)
	{
		if (other instanceof RootedPath rooted)
			return rooted.delegate;
		return other;
	}

	@Override
	public FileSystem getFileSystem()
	{
		return delegate.getFileSystem();
	}

	@Override
	public boolean isAbsolute()
	{
		return false;
	}

	@Override
	public Path getRoot()
	{
		return delegate.getRoot();
	}

	@Override
	public Path getFileName()
	{
		return delegate.getFileName();
	}

	@Override
	public Path getParent()
	{
		Path parent = delegate.getParent();
		if (parent == null)
			return null;
		return new RootedPath(parent);
	}

	@Override
	public int getNameCount()
	{
		return delegate.getNameCount();
	}

	@Override
	public Path getName(int index)
	{
		return delegate.getName(index);
	}

	@Override
	public Path subpath(int beginIndex, int endIndex)
	{
		return delegate.subpath(beginIndex, endIndex);
	}

	@Override
	public boolean startsWith(Path other)
	{
		return delegate.startsWith(unwrap(other));
	}

	@Override
	public boolean endsWith(Path other)
	{
		return delegate.endsWith(unwrap(other));
	}

	@Override
	public Path normalize()
	{
		Path normalized = delegate.normalize();
		if (normalized.equals(delegate))
			return this;
		return new RootedPath(normalized);
	}

	@Override
	public Path resolve(Path other)
	{
		return new RootedPath(delegate.resolve(unwrap(other)));
	}

	@Override
	public Path relativize(Path other)
	{
		return delegate.relativize(unwrap(other));
	}

	@Override
	public URI toUri()
	{
		return delegate.toUri();
	}

	@Override
	public Path toAbsolutePath()
	{
		return delegate;
	}

	@Override
	public Path toRealPath(LinkOption... options) throws IOException
	{
		return delegate.toRealPath(options);
	}

	@Override
	public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers)
		throws IOException
	{
		return delegate.register(watcher, events, modifiers);
	}

	@Override
	public int compareTo(Path other)
	{
		return delegate.compareTo(unwrap(other));
	}

	@Override
	public boolean equals(Object other)
	{
		return other instanceof RootedPath rooted && rooted.delegate.equals(delegate);
	}

	@Override
	public int hashCode()
	{
		return delegate.hashCode();
	}

	@Override
	public String toString()
	{
		return delegate.toString();
	}
}
