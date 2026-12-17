package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Derives the identities that a harness records for the children of a story, so that the same trial expands to the
 * same identities every time and two trials never share one.
 */
public final class StoryIdentities
{
	private static final String BASE_62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

	/**
	 * Returns the digest of a trial's child for one kind of identity.
	 *
	 * @param trialId the trial's identifier
	 * @param kind    which identity the digest is for
	 * @param label   the child's label
	 * @return the SHA-256 digest of the three values
	 * @throws NullPointerException if {@code trialId} or {@code label} are null
	 */
	public static byte[] digest(String trialId, int kind, String label)
	{
		requireThat(trialId, "trialId").isNotNull();
		requireThat(label, "label").isNotNull();
		try
		{
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return digest.digest((trialId + '\0' + kind + '\0' + label).getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new AssertionError(e);
		}
	}

	/**
	 * Returns the first characters of the digest of a child, written in base 62.
	 *
	 * @param trialId the trial's identifier
	 * @param kind    which identity the digest is for
	 * @param label   the child's label
	 * @param length  the number of characters
	 * @return the characters
	 * @throws IllegalArgumentException if {@code length} is not positive
	 */
	public static String base62(String trialId, int kind, String label, int length)
	{
		requireThat(length, "length").isPositive();
		BigInteger value = new BigInteger(1, digest(trialId, kind, label));
		BigInteger base = BigInteger.valueOf(BASE_62.length());
		StringBuilder result = new StringBuilder(length);
		for (int i = 0; i < length; i += 1)
		{
			BigInteger[] parts = value.divideAndRemainder(base);
			result.append(BASE_62.charAt(parts[1].intValue()));
			value = parts[0];
		}
		return result.toString();
	}

	/**
	 * Returns the first characters of the digest of a child, written in lower-case hexadecimal.
	 *
	 * @param trialId the trial's identifier
	 * @param kind    which identity the digest is for
	 * @param label   the child's label
	 * @param length  the number of characters, at most 64
	 * @return the characters
	 * @throws IllegalArgumentException if {@code length} is not between 1 and 64
	 */
	public static String hex(String trialId, int kind, String label, int length)
	{
		requireThat(length, "length").isBetween(1, 64);
		return HexFormat.of().formatHex(digest(trialId, kind, label)).substring(0, length);
	}

	/**
	 * Returns an identity in the form of a version 7 UUID, which is the form of a Codex thread.
	 *
	 * @param trialId the trial's identifier
	 * @param kind    which identity the digest is for
	 * @param label   the child's label
	 * @return the identity
	 */
	public static String uuid(String trialId, int kind, String label)
	{
		byte[] digest = digest(trialId, kind, label);
		digest[6] = (byte) ((digest[6] & 0x0f) | 0x70);
		digest[8] = (byte) ((digest[8] & 0x3f) | 0x80);
		long high = 0;
		long low = 0;
		for (int i = 0; i < 8; i += 1)
		{
			high = (high << 8) | (digest[i] & 0xff);
			low = (low << 8) | (digest[8 + i] & 0xff);
		}
		return new UUID(high, low).toString();
	}

	/**
	 * Prevents instantiation.
	 */
	private StoryIdentities()
	{
	}
}
