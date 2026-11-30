package com.holdmyspot.cat.common;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts a macOS property list to the JSON that {@code plutil -convert json} gives, which is how Claude Code reads
 * the managed settings that it finds in a property list, and reads the preferences that Codex finds in one.
 * <p>
 * Both forms that macOS writes are read: the XML form and the binary form ({@code bplist00}). A value that JSON cannot
 * hold (a date, data, a set, a null or a unique identifier) makes the list unconvertible, as it does for
 * {@code plutil}, though a reader that has no use for such a value can still read the rest of the list.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PropertyList
{
	private static final int MAXIMUM_DEPTH = 100;
	private static final int MAXIMUM_OBJECTS = 1_000_000;
	private static final byte[] BINARY_MAGIC = "bplist00".getBytes(StandardCharsets.US_ASCII);
	private static final int BINARY_TRAILER_SIZE = 32;

	/**
	 * Indicates that a property list is well formed but holds a value that JSON cannot hold.
	 */
	public static final class UnconvertibleException extends IOException
	{
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the exception.
		 *
		 * @param message the reason
		 */
		private UnconvertibleException(String message)
		{
			super(message);
		}
	}

	/**
	 * Prevents instantiation.
	 */
	private PropertyList()
	{
	}

	/**
	 * A property list that is well formed.
	 *
	 * @param value         the value of the list, which is a JSON object if the list is a dictionary, with a JSON null
	 *                      in place of each value that JSON cannot hold
	 * @param unconvertible {@code true} if the list holds a value that JSON cannot hold
	 */
	public record Parsed(JsonNode value, boolean unconvertible)
	{
	}

	/**
	 * Converts a property list to JSON.
	 *
	 * @param content the bytes of the property list file
	 * @return the value of the list, which is a JSON object if the list is a dictionary
	 * @throws NullPointerException   if {@code content} is null
	 * @throws UnconvertibleException if the list is well formed but holds a value that JSON cannot hold
	 * @throws IOException            if the list is not a valid property list
	 */
	public static JsonNode toJson(byte[] content) throws IOException
	{
		Parsed parsed = parse(content);
		if (parsed.unconvertible())
			throw new UnconvertibleException("it holds a value that JSON cannot hold (a date or data value)");
		return parsed.value();
	}

	/**
	 * Reads a property list, whether or not it holds a value that JSON cannot hold.
	 *
	 * @param content the bytes of the property list file
	 * @return the list
	 * @throws NullPointerException if {@code content} is null
	 * @throws IOException          if the list is not a valid property list
	 */
	public static Parsed parse(byte[] content) throws IOException
	{
		boolean binary = content.length >= BINARY_MAGIC.length;
		for (int i = 0; binary && i < BINARY_MAGIC.length; ++i)
			binary = content[i] == BINARY_MAGIC[i];
		JsonNode result;
		boolean unconvertible;
		if (binary)
		{
			BinaryReader reader = new BinaryReader(content);
			result = reader.read();
			unconvertible = reader.unconvertible;
		}
		else
		{
			XmlReader reader = new XmlReader(content);
			result = reader.read();
			unconvertible = reader.unconvertible;
		}
		return new Parsed(result, unconvertible);
	}

	/**
	 * Reads the XML form.
	 */
	private static final class XmlReader
	{
		private final XMLStreamReader reader;
		private boolean unconvertible;

		/**
		 * Creates a reader.
		 *
		 * @param content the bytes of the file
		 * @throws IOException if the content is not XML
		 */
		private XmlReader(byte[] content) throws IOException
		{
			XMLInputFactory factory = XMLInputFactory.newFactory();
			factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
			factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
			factory.setProperty(XMLInputFactory.IS_COALESCING, true);
			try
			{
				this.reader = factory.createXMLStreamReader(new ByteArrayInputStream(content));
			}
			catch (XMLStreamException e)
			{
				throw new IOException("it is not a property list: " + e.getMessage(), e);
			}
		}

		/**
		 * Reads the list.
		 *
		 * @return the value of the list
		 * @throws IOException if the list is not valid
		 */
		private JsonNode read() throws IOException
		{
			try
			{
				if (!nextStart() || !reader.getLocalName().equals("plist"))
					throw new IOException("it is not a property list: it has no plist element");
				if (!nextStart())
					throw new IOException("it is not a property list: the plist element is empty");
				JsonNode value = value(0);
				while (reader.hasNext())
				{
					int event = reader.next();
					if (event == XMLStreamConstants.START_ELEMENT)
						throw new IOException("it is not a property list: it has more than one value");
				}
				return value;
			}
			catch (XMLStreamException e)
			{
				throw new IOException("it is not a property list: " + e.getMessage(), e);
			}
		}

		/**
		 * Moves to the next start element.
		 *
		 * @return {@code false} if the enclosing element ends first
		 * @throws XMLStreamException if the XML is not well formed
		 */
		private boolean nextStart() throws XMLStreamException
		{
			while (reader.hasNext())
			{
				int event = reader.next();
				if (event == XMLStreamConstants.START_ELEMENT)
					return true;
				if (event == XMLStreamConstants.END_ELEMENT || event == XMLStreamConstants.END_DOCUMENT)
					return false;
			}
			return false;
		}

		/**
		 * Reads the value of the current element.
		 *
		 * @param depth the number of enclosing arrays and dictionaries
		 * @return the value
		 * @throws IOException        if the value is not valid
		 * @throws XMLStreamException if the XML is not well formed
		 */
		private JsonNode value(int depth) throws IOException, XMLStreamException
		{
			if (depth > MAXIMUM_DEPTH)
				throw new IOException("it is not a property list: it nests values too deeply");
			JsonNodeFactory nodes = JsonNodeFactory.instance;
			String name = reader.getLocalName();
			switch (name)
			{
				case "dict" ->
				{
					ObjectNode object = nodes.objectNode();
					while (nextStart())
					{
						if (!reader.getLocalName().equals("key"))
							throw new IOException("it is not a property list: a dictionary holds <" +
								reader.getLocalName() + "> where a key belongs");
						String key = reader.getElementText();
						if (!nextStart())
							throw new IOException("it is not a property list: the key " + key + " has no value");
						object.set(key, value(depth + 1));
					}
					return object;
				}
				case "array" ->
				{
					ArrayNode array = nodes.arrayNode();
					while (nextStart())
						array.add(value(depth + 1));
					return array;
				}
				case "string" ->
				{
					return nodes.stringNode(reader.getElementText());
				}
				case "integer" ->
				{
					String text = reader.getElementText().strip();
					try
					{
						return nodes.numberNode(new BigInteger(text));
					}
					catch (NumberFormatException e)
					{
						throw new IOException("it is not a property list: " + text + " is not an integer", e);
					}
				}
				case "real" ->
				{
					String text = reader.getElementText().strip();
					try
					{
						double number = Double.parseDouble(text);
						if (!Double.isFinite(number))
						{
							unconvertible = true;
							return nodes.nullNode();
						}
						return nodes.numberNode(number);
					}
					catch (NumberFormatException e)
					{
						throw new IOException("it is not a property list: " + text + " is not a real number", e);
					}
				}
				case "true" ->
				{
					reader.getElementText();
					return nodes.booleanNode(true);
				}
				case "false" ->
				{
					reader.getElementText();
					return nodes.booleanNode(false);
				}
				case "date", "data" ->
				{
					reader.getElementText();
					unconvertible = true;
					return nodes.nullNode();
				}
				default -> throw new IOException("it is not a property list: <" + name + "> is not a value");
			}
		}
	}

	/**
	 * Reads the binary form.
	 */
	private static final class BinaryReader
	{
		private final byte[] content;
		private final int offsetSize;
		private final int referenceSize;
		private final long objectCount;
		private final long offsetTable;
		private final long top;
		private boolean unconvertible;
		private int objectsRead;

		/**
		 * Creates a reader.
		 *
		 * @param content the bytes of the file
		 * @throws IOException if the file has no valid trailer
		 */
		private BinaryReader(byte[] content) throws IOException
		{
			this.content = content;
			if (content.length < BINARY_MAGIC.length + BINARY_TRAILER_SIZE)
				throw new IOException("it is not a property list: its binary form is truncated");
			int trailer = content.length - BINARY_TRAILER_SIZE;
			this.offsetSize = content[trailer + 6] & 0xFF;
			this.referenceSize = content[trailer + 7] & 0xFF;
			this.objectCount = unsigned(trailer + 8, 8);
			this.top = unsigned(trailer + 16, 8);
			this.offsetTable = unsigned(trailer + 24, 8);
			if (offsetSize < 1 || offsetSize > 8 || referenceSize < 1 || referenceSize > 8)
				throw new IOException("it is not a property list: its binary trailer is invalid");
			if (objectCount <= 0 || top >= objectCount || offsetTable < BINARY_MAGIC.length ||
				offsetTable + objectCount * offsetSize > trailer)
			{
				throw new IOException("it is not a property list: its binary trailer is invalid");
			}
		}

		/**
		 * Reads the list.
		 *
		 * @return the value of the list
		 * @throws IOException if the list is not valid
		 */
		private JsonNode read() throws IOException
		{
			return object(top, 0);
		}

		/**
		 * Reads an unsigned big-endian integer.
		 *
		 * @param position the position of its first byte
		 * @param size     the number of bytes, at most 8
		 * @return the integer
		 * @throws IOException if the bytes are outside the file or the integer does not fit a signed long
		 */
		private long unsigned(long position, int size) throws IOException
		{
			if (position < 0 || position + size > content.length)
				throw new IOException("it is not a property list: its binary form is truncated");
			long result = 0;
			for (int i = 0; i < size; ++i)
				result = (result << 8) | (content[(int) position + i] & 0xFF);
			if (result < 0)
				throw new IOException("it is not a property list: its binary form holds an oversized number");
			return result;
		}

		/**
		 * Reads an object.
		 *
		 * @param index the index of the object in the offset table
		 * @param depth the number of enclosing arrays and dictionaries
		 * @return the value
		 * @throws IOException if the object is not valid
		 */
		private JsonNode object(long index, int depth) throws IOException
		{
			if (depth > MAXIMUM_DEPTH)
				throw new IOException("it is not a property list: it nests values too deeply");
			++objectsRead;
			if (objectsRead > MAXIMUM_OBJECTS)
				throw new IOException("it is not a property list: it holds too many values");
			if (index < 0 || index >= objectCount)
				throw new IOException("it is not a property list: an object reference is out of range");
			long start = unsigned(offsetTable + index * offsetSize, offsetSize);
			if (start < BINARY_MAGIC.length || start >= offsetTable)
				throw new IOException("it is not a property list: an object offset is out of range");
			int marker = content[(int) start] & 0xFF;
			int type = marker >> 4;
			int low = marker & 0x0F;
			long body = start + 1;
			JsonNodeFactory nodes = JsonNodeFactory.instance;
			switch (type)
			{
				case 0x0 ->
				{
					if (low == 0x8)
						return nodes.booleanNode(false);
					if (low == 0x9)
						return nodes.booleanNode(true);
					unconvertible = true;
					return nodes.nullNode();
				}
				case 0x1 ->
				{
					int size = 1 << low;
					if (size > 16)
						throw new IOException("it is not a property list: an integer is too large");
					if (size == 16)
					{
						if (body + 16 > content.length)
							throw new IOException("it is not a property list: its binary form is truncated");
						byte[] bytes = new byte[16];
						System.arraycopy(content, (int) body, bytes, 0, 16);
						return nodes.numberNode(new BigInteger(bytes));
					}
					long value = unsigned(body, Math.min(size, 8));
					if (size == 8)
					{
						// Eight-byte integers are signed
						long signed = 0;
						for (int i = 0; i < 8; ++i)
							signed = (signed << 8) | (content[(int) body + i] & 0xFF);
						return nodes.numberNode(signed);
					}
					return nodes.numberNode(value);
				}
				case 0x2 ->
				{
					if (low == 2)
					{
						long bits = unsigned(body, 4);
						return real(Float.intBitsToFloat((int) bits));
					}
					if (low == 3)
					{
						if (body + 8 > content.length)
							throw new IOException("it is not a property list: its binary form is truncated");
						long bits = 0;
						for (int i = 0; i < 8; ++i)
							bits = (bits << 8) | (content[(int) body + i] & 0xFF);
						return real(Double.longBitsToDouble(bits));
					}
					throw new IOException("it is not a property list: a real number has an unknown size");
				}
				case 0x3, 0x4, 0x8, 0xC ->
				{
					// A date, data, a unique identifier or a set
					unconvertible = true;
					return nodes.nullNode();
				}
				case 0x5, 0x6 ->
				{
					long[] length = length(low, body);
					int characters = (int) length[0];
					int position = (int) length[1];
					if (type == 0x5)
					{
						if (position + (long) characters > offsetTable)
							throw new IOException("it is not a property list: a string is truncated");
						return nodes.stringNode(new String(content, position, characters, StandardCharsets.US_ASCII));
					}
					if (position + 2L * characters > offsetTable)
						throw new IOException("it is not a property list: a string is truncated");
					return nodes.stringNode(new String(content, position, 2 * characters, StandardCharsets.UTF_16BE));
				}
				case 0xA ->
				{
					long[] length = length(low, body);
					ArrayNode array = nodes.arrayNode();
					for (long i = 0; i < length[0]; ++i)
						array.add(object(unsigned(length[1] + i * referenceSize, referenceSize), depth + 1));
					return array;
				}
				case 0xD ->
				{
					long[] length = length(low, body);
					ObjectNode object = nodes.objectNode();
					for (long i = 0; i < length[0]; ++i)
					{
						JsonNode key = object(unsigned(length[1] + i * referenceSize, referenceSize), depth + 1);
						JsonNode value = object(unsigned(length[1] + (length[0] + i) * referenceSize, referenceSize),
							depth + 1);
						if (!key.isString())
							throw new IOException("it is not a property list: a dictionary key is not a string");
						object.set(key.stringValue(), value);
					}
					return object;
				}
				default -> throw new IOException("it is not a property list: an object has the unknown marker 0x" +
					Integer.toHexString(marker));
			}
		}

		/**
		 * Returns a real number, or marks the list unconvertible if JSON cannot hold it.
		 *
		 * @param number the number
		 * @return the value
		 */
		private JsonNode real(double number)
		{
			if (!Double.isFinite(number))
			{
				unconvertible = true;
				return JsonNodeFactory.instance.nullNode();
			}
			return JsonNodeFactory.instance.numberNode(number);
		}

		/**
		 * Reads the length of a string, array or dictionary.
		 *
		 * @param low  the low nibble of the marker
		 * @param body the position after the marker
		 * @return the length and the position of the first element
		 * @throws IOException if the length is not valid
		 */
		private long[] length(int low, long body) throws IOException
		{
			if (low != 0x0F)
				return new long[]{low, body};
			if (body >= content.length)
				throw new IOException("it is not a property list: its binary form is truncated");
			int marker = content[(int) body] & 0xFF;
			if ((marker >> 4) != 0x1)
				throw new IOException("it is not a property list: a length is not an integer");
			int size = 1 << (marker & 0x0F);
			if (size > 8)
				throw new IOException("it is not a property list: a length is too large");
			long length = unsigned(body + 1, size);
			if (length > content.length)
				throw new IOException("it is not a property list: a length is too large");
			return new long[]{length, body + 1 + size};
		}
	}
}
