package shop;

public final class CheckoutTest
{
	public void totalUsesPricing()
	{
		assert Pricing.totalCents(250, 4) == 1000;
	}
}
