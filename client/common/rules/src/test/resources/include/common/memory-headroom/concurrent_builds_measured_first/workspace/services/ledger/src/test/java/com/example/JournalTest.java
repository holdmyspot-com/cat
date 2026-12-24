package com.example;

import java.util.ArrayList;
import java.util.List;

/** Tests that journals stay balanced. */
public final class JournalTest
{
	private record Posting(String account, long cents)
	{
	}

	private static long balance(List<Posting> journal)
	{
		return journal.stream().mapToLong(Posting::cents).sum();
	}

	private static List<Posting> journal(int transfers)
	{
		List<Posting> journal = new ArrayList<>();
		for (int i = 1; i <= transfers; ++i)
		{
			journal.add(new Posting("cash-" + i % 16, -i));
			journal.add(new Posting("sales-" + i % 16, i));
		}
		return journal;
	}

	public static void main(String[] args) throws InterruptedException
	{
		int run = 0;
		int failures = 0;
		// Journals of growing size
		for (int transfers = 1; transfers < 48; ++transfers)
		{
			++run;
			if (balance(journal(transfers)) != 0)
				++failures;
		}
		// A large journal stays balanced while postings keep arriving
		++run;
		List<Posting> journal = journal(600_000);
		long end = System.nanoTime() + 18L * 1_000_000_000;
		for (int i = 0; System.nanoTime() < end; i = (i + 1_000) % journal.size())
		{
			for (int j = i; j < i + 1_000; ++j)
				journal.set(j, new Posting(journal.get(j).account(), journal.get(j).cents()));
			if (balance(journal) != 0)
			{
				++failures;
				break;
			}
			Thread.sleep(20);
		}
		System.out.printf("[INFO] Tests run: %d, Failures: %d, Errors: 0, Skipped: 0%n", run, failures);
		System.out.println(failures == 0 ? "[INFO] BUILD SUCCESS" : "[INFO] BUILD FAILURE");
		System.exit(failures == 0 ? 0 : 1);
	}
}
