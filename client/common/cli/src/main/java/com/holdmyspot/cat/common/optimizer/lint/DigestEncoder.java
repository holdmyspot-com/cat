package com.holdmyspot.cat.common.optimizer.lint;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.TreeMap;

/**
 * Encodes parts so that two different sequences of parts never encode to the same bytes: each part carries a type
 * marker and its length.
 */
final class DigestEncoder
{
	private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

	/**
	 * Creates an empty encoder.
	 */
	DigestEncoder()
	{
	}

	/**
	 * Adds a text.
	 *
	 * @param text the text
	 * @return this encoder
	 */
	DigestEncoder text(String text)
	{
		byte[] encoded = text.getBytes(UTF_8);
		bytes.write('s');
		length(encoded.length);
		bytes.writeBytes(encoded);
		return this;
	}

	/**
	 * Adds a number.
	 *
	 * @param number the number
	 * @return this encoder
	 */
	DigestEncoder number(long number)
	{
		bytes.write('n');
		for (int shift = 56; shift >= 0; shift -= 8)
			bytes.write((int) (number >>> shift));
		return this;
	}

	/**
	 * Adds the digest of another part.
	 *
	 * @param digest the digest
	 * @return this encoder
	 */
	DigestEncoder digest(Sha256 digest)
	{
		bytes.write('d');
		bytes.writeBytes(digest.hex().getBytes(UTF_8));
		return this;
	}

	/**
	 * Adds the number of parts that follow.
	 *
	 * @param count the number
	 * @return this encoder
	 */
	DigestEncoder count(int count)
	{
		bytes.write('c');
		length(count);
		return this;
	}

	/**
	 * Adds a test case's values: each variable's name with its text, or with its generator, version, seed and
	 * parameters.
	 *
	 * @param values the value of each variable, by name
	 * @return this encoder
	 */
	DigestEncoder values(Map<String, TestValue> values)
	{
		Map<String, TestValue> sorted = new TreeMap<>(values);
		count(sorted.size());
		for (Map.Entry<String, TestValue> value : sorted.entrySet())
		{
			text(value.getKey());
			switch (value.getValue())
			{
				case TestValue.Text text -> text("text").text(text.text());
				case TestValue.Generated generated ->
				{
					text("generated").text(generated.generator()).number(generated.version()).number(generated.seed());
					Map<String, Long> parameters = new TreeMap<>(generated.parameters());
					count(parameters.size());
					for (Map.Entry<String, Long> parameter : parameters.entrySet())
						text(parameter.getKey()).number(parameter.getValue());
				}
			}
		}
		return this;
	}

	/**
	 * Adds a length.
	 *
	 * @param length the length
	 */
	private void length(int length)
	{
		for (int shift = 24; shift >= 0; shift -= 8)
			bytes.write(length >>> shift);
	}

	/**
	 * Returns the digest of the encoded parts.
	 *
	 * @return the digest
	 */
	Sha256 digest()
	{
		return Sha256.of(bytes.toByteArray());
	}
}
