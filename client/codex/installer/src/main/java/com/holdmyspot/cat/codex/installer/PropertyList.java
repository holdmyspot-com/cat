package com.holdmyspot.cat.codex.installer;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Reads one string value of the top-level dictionary of a macOS property list, which is either an XML document or the
 * binary form that starts with {@code bplist00}.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class PropertyList
{
	/**
	 * The size of a binary property list's header, {@code bplist00}.
	 */
	private static final int HEADER_SIZE = 8;
	/**
	 * The size of a binary property list's trailer.
	 */
	private static final int TRAILER_SIZE = 32;

	/**
	 * A property list that CAT cannot read.
	 */
	static final class Malformed extends Exception
	{
		private static final long serialVersionUID = 0L;

		/**
		 * Creates the exception.
		 *
		 * @param message what is wrong with the property list
		 */
		Malformed(String message)
		{
			super(message);
		}

		/**
		 * Creates the exception.
		 *
		 * @param message what is wrong with the property list
		 * @param cause   the cause
		 */
		Malformed(String message, Throwable cause)
		{
			super(message, cause);
		}
	}

	private final byte[] content;

	/**
	 * Creates a reader.
	 *
	 * @param content the bytes of a binary property list
	 */
	private PropertyList(byte[] content)
	{
		this.content = content;
	}

	/**
	 * Reads a string of the top-level dictionary.
	 *
	 * @param content the property list's bytes
	 * @param key     the key of the value
	 * @return the value, or empty if the dictionary has no such key
	 * @throws NullPointerException if any argument is null
	 * @throws Malformed            if the content is not a property list whose top level is a dictionary, or the value of
	 *                              the key is not a string
	 */
	static Optional<String> stringValue(byte[] content, String key) throws Malformed
	{
		if (content.length >= 6 && new String(content, 0, 6, StandardCharsets.ISO_8859_1).equals("bplist"))
			return new PropertyList(content).binaryValue(key);
		return xmlValue(content, key);
	}

	/**
	 * Reads a string of the top-level dictionary of an XML property list.
	 *
	 * @param content the property list's bytes
	 * @param key     the key of the value
	 * @return the value, or empty if the dictionary has no such key
	 * @throws Malformed if the content is not an XML property list whose top level is a dictionary, or the value of
	 *                   the key is not a string
	 */
	private static Optional<String> xmlValue(byte[] content, String key) throws Malformed
	{
		XMLInputFactory factory = XMLInputFactory.newFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		factory.setProperty(XMLInputFactory.IS_COALESCING, true);
		XMLStreamReader reader = null;
		try
		{
			reader = factory.createXMLStreamReader(new ByteArrayInputStream(content));
			if (!startsElement(reader, "plist") || !startsElement(reader, "dict"))
				throw new Malformed("it is not an XML property list whose top level is a dictionary");
			String found = null;
			while (reader.nextTag() == XMLStreamConstants.START_ELEMENT)
			{
				if (!reader.getLocalName().equals("key"))
					throw new Malformed("a dictionary entry has no key");
				String name = reader.getElementText();
				if (reader.nextTag() != XMLStreamConstants.START_ELEMENT)
					throw new Malformed("the key " + name + " has no value");
				if (name.equals(key) && found == null)
				{
					if (!reader.getLocalName().equals("string"))
						throw new Malformed(key + " is not a string");
					found = reader.getElementText();
				}
				else
					skipElement(reader);
			}
			return Optional.ofNullable(found);
		}
		catch (XMLStreamException e)
		{
			throw new Malformed("it is not a well-formed XML property list: " + e.getMessage(), e);
		}
		finally
		{
			if (reader != null)
			{
				try
				{
					reader.close();
				}
				catch (XMLStreamException _)
				{
					// The result is already decided
				}
			}
		}
	}

	/**
	 * Moves to the next start tag, passing the document type declaration, comments, processing instructions and
	 * whitespace, and checks its name.
	 *
	 * @param reader the reader
	 * @param name   the expected element name
	 * @return {@code true} if the next tag starts an element of that name
	 * @throws XMLStreamException if the document is not well formed
	 */
	private static boolean startsElement(XMLStreamReader reader, String name) throws XMLStreamException
	{
		while (true)
		{
			int event = reader.next();
			switch (event)
			{
				case XMLStreamConstants.START_ELEMENT:
					return reader.getLocalName().equals(name);
				case XMLStreamConstants.DTD, XMLStreamConstants.COMMENT, XMLStreamConstants.PROCESSING_INSTRUCTION,
					XMLStreamConstants.SPACE:
					break;
				case XMLStreamConstants.CHARACTERS:
					if (!reader.isWhiteSpace())
						return false;
					break;
				default:
					return false;
			}
		}
	}

	/**
	 * Skips the element that the reader is at the start of, with its content.
	 *
	 * @param reader the reader
	 * @throws XMLStreamException if the document is not well formed
	 */
	private static void skipElement(XMLStreamReader reader) throws XMLStreamException
	{
		int depth = 1;
		while (depth > 0)
		{
			int event = reader.next();
			if (event == XMLStreamConstants.START_ELEMENT)
				++depth;
			else if (event == XMLStreamConstants.END_ELEMENT)
				--depth;
			else if (event == XMLStreamConstants.END_DOCUMENT)
				throw new XMLStreamException("the document ends inside an element");
		}
	}

	/**
	 * Reads a string of the top-level dictionary of a binary property list.
	 *
	 * @param key the key of the value
	 * @return the value, or empty if the dictionary has no such key
	 * @throws Malformed if the content is not a binary property list whose top level is a dictionary, or the value of
	 *                   the key is not a string
	 */
	private Optional<String> binaryValue(String key) throws Malformed
	{
		if (content.length < HEADER_SIZE + TRAILER_SIZE ||
			!new String(content, 0, HEADER_SIZE, StandardCharsets.ISO_8859_1).equals("bplist00"))
		{
			throw new Malformed("it is not a binary property list of version 00");
		}
		int trailer = content.length - TRAILER_SIZE;
		int offsetSize = content[trailer + 6] & 0xFF;
		int referenceSize = content[trailer + 7] & 0xFF;
		long objectCount = number(trailer + 8, 8);
		long top = number(trailer + 16, 8);
		long offsetTable = number(trailer + 24, 8);
		if (offsetSize < 1 || offsetSize > 8 || referenceSize < 1 || referenceSize > 8 || objectCount < 1 ||
			top >= objectCount || offsetTable < HEADER_SIZE || objectCount > trailer ||
			offsetTable + objectCount * offsetSize > trailer)
		{
			throw new Malformed("its trailer is not valid");
		}
		long topOffset = number((int) (offsetTable + top * offsetSize), offsetSize);
		Entry entry = entry(topOffset);
		if (entry.type() != 0xD)
			throw new Malformed("its top level is not a dictionary");
		for (long i = 0; i < entry.length(); ++i)
		{
			long keyReference = number((int) (entry.start() + i * referenceSize), referenceSize);
			Entry name = entry(offsetOf(keyReference, offsetTable, offsetSize, objectCount));
			if (!isString(name.type()) || !text(name).equals(key))
				continue;
			long valueReference = number((int) (entry.start() + (entry.length() + i) * referenceSize), referenceSize);
			Entry value = entry(offsetOf(valueReference, offsetTable, offsetSize, objectCount));
			if (!isString(value.type()))
				throw new Malformed(key + " is not a string");
			return Optional.of(text(value));
		}
		return Optional.empty();
	}

	/**
	 * An object of a binary property list.
	 *
	 * @param type   the object's type, the high nibble of its marker
	 * @param length the object's length: bytes of a string, characters of a UTF-16 string, or entries of a dictionary
	 * @param start  the offset of the object's content
	 */
	private record Entry(int type, long length, int start)
	{
	}

	/**
	 * Returns the offset of an object.
	 *
	 * @param reference   the object's index
	 * @param offsetTable the offset of the table of object offsets
	 * @param offsetSize  the size of an entry of the table
	 * @param objectCount the number of objects
	 * @return the object's offset
	 * @throws Malformed if the reference is not an object
	 */
	private long offsetOf(long reference, long offsetTable, int offsetSize, long objectCount) throws Malformed
	{
		if (reference >= objectCount)
			throw new Malformed("a reference names no object");
		return number((int) (offsetTable + reference * offsetSize), offsetSize);
	}

	/**
	 * Reads the marker of an object.
	 *
	 * @param offset the object's offset
	 * @return the object
	 * @throws Malformed if the object is not inside the file
	 */
	private Entry entry(long offset) throws Malformed
	{
		if (offset < HEADER_SIZE || offset >= content.length - TRAILER_SIZE)
			throw new Malformed("an object lies outside the file");
		int marker = content[(int) offset] & 0xFF;
		int position = (int) offset + 1;
		int type = marker >> 4;
		long length = marker & 0xF;
		if (length == 0xF && (type == 0x5 || type == 0x6 || type == 0x7 || type == 0xA || type == 0xD))
		{
			int integerMarker = require(position) & 0xFF;
			if (integerMarker >> 4 != 0x1)
				throw new Malformed("an object's length is not an integer");
			int size = 1 << (integerMarker & 0xF);
			if (size > 8)
				throw new Malformed("an object's length is too large");
			length = number(position + 1, size);
			position += 1 + size;
		}
		return new Entry(type, length, position);
	}

	/**
	 * Indicates whether a type is that of a string.
	 *
	 * @param type the type
	 * @return {@code true} if it is an ASCII, UTF-16 or UTF-8 string
	 */
	private static boolean isString(int type)
	{
		return type == 0x5 || type == 0x6 || type == 0x7;
	}

	/**
	 * Reads a string.
	 *
	 * @param entry the string's object
	 * @return the text
	 * @throws Malformed if the string does not fit in the file
	 */
	private String text(Entry entry) throws Malformed
	{
		long bytes = entry.length();
		if (entry.type() == 0x6)
			bytes *= 2;
		long end = entry.start() + bytes;
		if (bytes > content.length || end > content.length - TRAILER_SIZE)
			throw new Malformed("a string lies outside the file");
		int length = (int) bytes;
		return switch (entry.type())
		{
			case 0x5 -> new String(content, entry.start(), length, StandardCharsets.US_ASCII);
			case 0x6 -> new String(content, entry.start(), length, StandardCharsets.UTF_16BE);
			default -> new String(content, entry.start(), length, StandardCharsets.UTF_8);
		};
	}

	/**
	 * Returns a byte.
	 *
	 * @param position its position
	 * @return the byte
	 * @throws Malformed if the position is outside the file
	 */
	private byte require(int position) throws Malformed
	{
		if (position < 0 || position >= content.length)
			throw new Malformed("a value lies outside the file");
		return content[position];
	}

	/**
	 * Reads a big-endian unsigned number.
	 *
	 * @param position the position of its first byte
	 * @param size     its size in bytes, at most 8
	 * @return the number
	 * @throws Malformed if the number lies outside the file or does not fit in a signed long
	 */
	private long number(int position, int size) throws Malformed
	{
		if (position < 0 || position + size > content.length)
			throw new Malformed("a value lies outside the file");
		long result = 0;
		for (int i = 0; i < size; ++i)
			result = (result << 8) | (content[position + i] & 0xFF);
		if (result < 0)
			throw new Malformed("a value is too large");
		return result;
	}
}
