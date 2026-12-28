package com.holdmyspot.cat.common.optimizer.cli;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.secrets.HookPipeFactory;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Creates the pipes of {@link HookOutputPipes} through the C library: anonymous pipes on Linux and named pipes on
 * macOS.
 */
final class CLibraryPipes
{
	/**
	 * The flag of Linux's {@code pipe2} that keeps a descriptor out of the programs that this process starts, so that
	 * only the process whose output is redirected into a pipe writes into it.
	 */
	private static final int LINUX_CLOSE_ON_EXEC = 0x8_0000;
	/**
	 * The permissions of a named pipe: only its owner reads and writes it.
	 */
	private static final short OWNER_READ_WRITE = 0600;
	/**
	 * The most bytes that are read of the C library's description of an error.
	 */
	private static final int ERROR_TEXT_BYTES = 1024;

	/**
	 * Creates an anonymous pipe on Linux, which has no file name. A process reaches the pipe through the names under
	 * {@code /proc/self/fd}.
	 *
	 * @param directory the folder for a pipe that has a file name, which this pipe does not use
	 * @return the pipe
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the pipe cannot be created
	 */
	static HookPipeFactory.Pipe createAnonymous(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		int[] descriptors = createAnonymousPipe();
		Path descriptorFolder = Path.of("/proc/self/fd");
		Path readEnd = descriptorFolder.resolve(Integer.toString(descriptors[0]));
		Path writeEnd = descriptorFolder.resolve(Integer.toString(descriptors[1]));
		return new HookPipeFactory.Pipe(readEnd, writeEnd, () -> closeDescriptor(descriptors[1]),
			() -> closeDescriptor(descriptors[0]));
	}

	/**
	 * Creates a named pipe on macOS. Closing its writing end also deletes its name.
	 *
	 * @param directory the folder for the pipe's name
	 * @return the pipe
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the pipe cannot be created, in which case no name remains
	 */
	static HookPipeFactory.Pipe createNamed(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		Path name = directory.resolve("hook-output-" + UUID.randomUUID());
		createNamedPipe(name);
		return new HookPipeFactory.Pipe(name, name, openWritingEnd(name), () ->
		{
		});
	}

	/**
	 * Opens a named pipe for reading and writing. Such an open does not wait for another process, and lets the pipe's
	 * reader be opened without waiting either.
	 *
	 * @param name the pipe's path
	 * @return the writing end; closing it also deletes the pipe's name
	 * @throws IOException if the pipe cannot be opened, in which case its name is deleted
	 */
	private static Closeable openWritingEnd(Path name) throws IOException
	{
		try
		{
			return new NamedWritingEnd(name, new RandomAccessFile(name.toFile(), "rw"));
		}
		catch (IOException e)
		{
			try
			{
				Files.delete(name);
			}
			catch (IOException deleteFailure)
			{
				e.addSuppressed(deleteFailure);
			}
			throw e;
		}
	}

	/**
	 * Creates the descriptors of an anonymous pipe on Linux.
	 *
	 * @return the descriptors of the reading end and of the writing end
	 * @throws IOException if the pipe cannot be created
	 */
	// Creating a pipe whose descriptors other programs do not inherit needs the C library
	@SuppressWarnings("restricted")
	private static int[] createAnonymousPipe() throws IOException
	{
		StructLayout callState = Linker.Option.captureStateLayout();
		MethodHandle pipe2 = function("pipe2", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT),
			Linker.Option.captureCallState("errno"));
		try (Arena arena = Arena.ofConfined())
		{
			MemorySegment state = arena.allocate(callState);
			MemorySegment descriptors = arena.allocate(JAVA_INT, 2);
			int result;
			try
			{
				result = (int) pipe2.invokeExact(state, descriptors, LINUX_CLOSE_ON_EXEC);
			}
			catch (Error e)
			{
				throw e;
			}
			catch (Throwable e)
			{
				throw new IOException("pipe2 could not be called", e);
			}
			if (result != 0)
				throw failure("pipe2", state);
			return descriptors.toArray(JAVA_INT);
		}
	}

	/**
	 * Closes a descriptor of this process.
	 *
	 * @param descriptor the descriptor
	 * @throws IOException if it cannot be closed
	 */
	// The descriptor was created through the C library, so no Java object owns it
	@SuppressWarnings("restricted")
	private static void closeDescriptor(int descriptor) throws IOException
	{
		StructLayout callState = Linker.Option.captureStateLayout();
		MethodHandle close = function("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT),
			Linker.Option.captureCallState("errno"));
		try (Arena arena = Arena.ofConfined())
		{
			MemorySegment state = arena.allocate(callState);
			int result;
			try
			{
				result = (int) close.invokeExact(state, descriptor);
			}
			catch (Error e)
			{
				throw e;
			}
			catch (Throwable e)
			{
				throw new IOException("close could not be called", e);
			}
			if (result != 0)
				throw failure("close", state);
		}
	}

	/**
	 * Creates a named pipe that only its owner can use.
	 *
	 * @param name the pipe's path
	 * @throws IOException if the pipe cannot be created
	 */
	// Java has no operation that creates a named pipe
	@SuppressWarnings("restricted")
	private static void createNamedPipe(Path name) throws IOException
	{
		StructLayout callState = Linker.Option.captureStateLayout();
		MethodHandle mkfifo = function("mkfifo", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_SHORT),
			Linker.Option.captureCallState("errno"));
		try (Arena arena = Arena.ofConfined())
		{
			MemorySegment state = arena.allocate(callState);
			MemorySegment path = arena.allocateFrom(name.toString());
			int result;
			try
			{
				result = (int) mkfifo.invokeExact(state, path, OWNER_READ_WRITE);
			}
			catch (Error e)
			{
				throw e;
			}
			catch (Throwable e)
			{
				throw new IOException("mkfifo could not be called", e);
			}
			if (result != 0)
				throw failure("mkfifo " + name, state);
		}
	}

	/**
	 * Returns a handle that calls a function of the C library.
	 *
	 * @param name       the function's name
	 * @param descriptor the function's signature
	 * @param options    how the function is called
	 * @return the handle
	 */
	// A call of the C library is a restricted method
	@SuppressWarnings("restricted")
	private static MethodHandle function(String name, FunctionDescriptor descriptor, Linker.Option... options)
	{
		Linker linker = Linker.nativeLinker();
		return linker.downcallHandle(linker.defaultLookup().findOrThrow(name), descriptor, options);
	}

	/**
	 * Describes why a call of the C library failed.
	 *
	 * @param call  the failed call
	 * @param state the state that the call captured
	 * @return the failure to throw
	 * @throws IOException if the C library's description of the error cannot be read
	 */
	// The C library's description of an error is a string of unknown length
	@SuppressWarnings("restricted")
	private static IOException failure(String call, MemorySegment state) throws IOException
	{
		int error = state.get(JAVA_INT, Linker.Option.captureStateLayout().
			byteOffset(MemoryLayout.PathElement.groupElement("errno")));
		MethodHandle strerror = function("strerror", FunctionDescriptor.of(ADDRESS, JAVA_INT));
		MemorySegment text;
		try
		{
			text = (MemorySegment) strerror.invokeExact(error);
		}
		catch (Error e)
		{
			throw e;
		}
		catch (Throwable e)
		{
			throw new IOException(call + " failed with error " + error, e);
		}
		return new IOException(call + " failed: " + text.reinterpret(ERROR_TEXT_BYTES).getString(0));
	}

	/**
	 * Prevents instantiation.
	 */
	private CLibraryPipes()
	{
	}

	/**
	 * CAT's writing end of a named pipe.
	 *
	 * @param name      the pipe's path
	 * @param readWrite the pipe, open for reading and writing
	 */
	private record NamedWritingEnd(Path name, RandomAccessFile readWrite) implements Closeable
	{
		@Override
		public void close() throws IOException
		{
			try (Closeable _ = () -> Files.delete(name))
			{
				readWrite.close();
			}
		}
	}
}
