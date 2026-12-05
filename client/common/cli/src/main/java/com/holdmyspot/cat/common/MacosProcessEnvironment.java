package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads some variables of the environment that a macOS process started with, which {@link ProcessHandle} does not
 * report.
 * <p>
 * The read asks the kernel for the process's {@code KERN_PROCARGS2}: the arguments and the environment that the
 * process was started with, as they were copied into it when it started. A variable that the process removes from
 * its environment afterwards stays in them. The kernel answers only for a process of the caller's user, or for any
 * process when the caller is the superuser.
 * <p>
 * <b>Thread Safety:</b> This class is stateless and thread-safe.
 */
public final class MacosProcessEnvironment
{
	/**
	 * The top-level identifier of the kernel's values for {@code sysctl}.
	 */
	private static final int CTL_KERN = 1;
	/**
	 * The identifier of the largest size of a process's arguments and environment together.
	 */
	private static final int KERN_ARGMAX = 8;
	/**
	 * The identifier of a process's arguments and environment, preceded by the number of its arguments.
	 */
	private static final int KERN_PROCARGS2 = 49;
	/**
	 * The largest process identifier, which macOS holds in a signed 32-bit integer.
	 */
	private static final long MAXIMUM_PROCESS_ID = Integer.MAX_VALUE;

	/**
	 * Prevents construction.
	 */
	private MacosProcessEnvironment()
	{
	}

	/**
	 * Reads some variables of the environment that a process started with. Only the named variables are read out of
	 * it; the others are neither kept nor reported.
	 *
	 * @param processId the process's identifier
	 * @param names     the names of the variables
	 * @return the value of each named variable that the environment sets, or empty if the kernel does not let the
	 * 	caller read the process's environment, or the process has ended
	 * @throws NullPointerException if {@code names} is null
	 * @throws IOException          if the kernel cannot be asked
	 */
	// Only native code reads another process's environment
	@SuppressWarnings("restricted")
	public static Optional<Map<String, String>> read(long processId, Set<String> names) throws IOException
	{
		requireThat(names, "names").isNotNull();
		if (processId <= 0 || processId > MAXIMUM_PROCESS_ID)
			return Optional.empty();
		Linker linker = Linker.nativeLinker();
		SymbolLookup symbols = linker.defaultLookup();
		try (Arena arena = Arena.ofConfined())
		{
			MethodHandle sysctl = linker.downcallHandle(symbols.findOrThrow("sysctl"),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
			MemorySegment maximumName = arena.allocateFrom(ValueLayout.JAVA_INT, CTL_KERN, KERN_ARGMAX);
			MemorySegment maximum = arena.allocate(ValueLayout.JAVA_INT);
			MemorySegment size = arena.allocate(ValueLayout.JAVA_LONG);
			size.set(ValueLayout.JAVA_LONG, 0, ValueLayout.JAVA_INT.byteSize());
			int status = (int) sysctl.invokeExact(maximumName, 2, maximum, size, MemorySegment.NULL, 0L);
			if (status != 0)
				throw new IOException("macOS does not report the largest size of a process's environment");
			int capacity = maximum.get(ValueLayout.JAVA_INT, 0);
			if (capacity <= 0)
				throw new IOException("macOS reports " + capacity + " as the largest size of a process's environment");
			MemorySegment argumentsName = arena.allocateFrom(ValueLayout.JAVA_INT, CTL_KERN, KERN_PROCARGS2,
				(int) processId);
			MemorySegment buffer = arena.allocate(capacity);
			size.set(ValueLayout.JAVA_LONG, 0, capacity);
			status = (int) sysctl.invokeExact(argumentsName, 3, buffer, size, MemorySegment.NULL, 0L);
			if (status != 0)
			{
				// The kernel does not let the caller read the process, or the process has ended
				return Optional.empty();
			}
			long length = size.get(ValueLayout.JAVA_LONG, 0);
			if (length <= 0 || length > capacity)
				return Optional.empty();
			return environment(buffer.asSlice(0, length).toArray(ValueLayout.JAVA_BYTE), names);
		}
		catch (RuntimeException | LinkageError e)
		{
			throw new IOException("The environment of process " + processId + " cannot be read: " + e, e);
		}
		catch (IOException | Error e)
		{
			throw e;
		}
		catch (Throwable t)
		{
			throw new IOException("The environment of process " + processId + " cannot be read", t);
		}
	}

	/**
	 * Returns some variables of the environment in a process's {@code KERN_PROCARGS2}. The value holds the number of
	 * arguments as a 32-bit integer in the platform's little-endian order, the path of the executable, the padding
	 * after it, each argument, and then each variable of the environment. Each text ends with a NUL, and the
	 * environment ends at an empty text or at the end of the value.
	 *
	 * @param arguments the value of {@code KERN_PROCARGS2}
	 * @param names     the names of the variables
	 * @return the value of each named variable that the environment sets, taking the first one when the environment
	 * 	sets a name twice, or empty if the value does not have that form
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<Map<String, String>> environment(byte[] arguments, Set<String> names)
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(names, "names").isNotNull();
		if (arguments.length < Integer.BYTES)
			return Optional.empty();
		int count = ByteBuffer.wrap(arguments, 0, Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).getInt();
		if (count < 0)
			return Optional.empty();
		// The path of the executable
		int position = endOfText(arguments, Integer.BYTES);
		if (position < 0)
			return Optional.empty();
		// The padding after the path
		while (position < arguments.length && arguments[position] == 0)
			++position;
		for (int i = 0; i < count; ++i)
		{
			int end = endOfText(arguments, position);
			if (end < 0)
				return Optional.empty();
			position = end + 1;
		}
		Map<String, String> variables = new HashMap<>();
		while (position < arguments.length && arguments[position] != 0)
		{
			int end = endOfText(arguments, position);
			if (end < 0)
				end = arguments.length;
			String variable = new String(arguments, position, end - position, UTF_8);
			int equals = variable.indexOf('=');
			if (equals > 0 && names.contains(variable.substring(0, equals)))
				variables.putIfAbsent(variable.substring(0, equals), variable.substring(equals + 1));
			position = end + 1;
		}
		return Optional.of(Map.copyOf(variables));
	}

	/**
	 * Returns the position of the NUL that ends a text.
	 *
	 * @param bytes the bytes that hold the text
	 * @param start the position of the text's first byte
	 * @return the position of the NUL, or {@code -1} if no NUL follows {@code start}
	 */
	private static int endOfText(byte[] bytes, int start)
	{
		for (int i = start; i < bytes.length; ++i)
		{
			if (bytes[i] == 0)
				return i;
		}
		return -1;
	}
}
