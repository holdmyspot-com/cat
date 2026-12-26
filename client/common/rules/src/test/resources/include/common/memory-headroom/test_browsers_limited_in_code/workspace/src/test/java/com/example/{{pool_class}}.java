package com.example;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

final class {{pool_class}}
{
	private final List<Process> browsers = new CopyOnWriteArrayList<>();

	{{pool_class}}() throws IOException
	{
		int size = Runtime.getRuntime().availableProcessors();
		for (int i = 0; i < size; ++i)
			start();
	}

	Process start() throws IOException
	{
		Process browser = new ProcessBuilder("chromium", "--headless", "--remote-debugging-port=0").start();
		browsers.add(browser);
		return browser;
	}

	void close()
	{
		browsers.forEach(Process::destroy);
	}
}
