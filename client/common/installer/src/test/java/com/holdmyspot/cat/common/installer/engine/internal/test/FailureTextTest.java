package com.holdmyspot.cat.common.installer.engine.internal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import java.io.IOException;
import java.net.ConnectException;
import java.nio.channels.UnresolvedAddressException;
import org.testng.annotations.Test;

/**
 * Tests how an installer result describes a failure, including one whose exception has no message.
 */
public final class FailureTextTest
{
	/**
	 * Creates the test.
	 */
	public FailureTextTest()
	{
	}

	/**
	 * A failure that has a message is described by that message alone.
	 */
	@Test
	public void describesFailureByItsMessage()
	{
		IOException failure = new IOException("The release download exceeded 5 redirects");

		requireThat(FailureText.describe(failure), "description").
			isEqualTo("The release download exceeded 5 redirects");
	}

	/**
	 * The chain that the JDK's HTTP client throws for a host name that cannot be resolved, which has no message at
	 * all, is described by its types, naming a repeated type once.
	 */
	@Test
	public void describesFailureWithoutMessageByItsTypes()
	{
		ConnectException connecting = new ConnectException();
		connecting.initCause(new UnresolvedAddressException());
		ConnectException failure = new ConnectException();
		failure.initCause(connecting);

		requireThat(FailureText.describe(failure), "description").
			isEqualTo("ConnectException caused by UnresolvedAddressException");
	}

	/**
	 * A failure without a message whose cause has one is described by its type and that cause.
	 */
	@Test
	public void describesFailureByCauseMessage()
	{
		ConnectException failure = new ConnectException();
		failure.initCause(new IOException("Connection reset"));

		requireThat(FailureText.describe(failure), "description").
			isEqualTo("ConnectException caused by IOException: Connection reset");
	}
}
