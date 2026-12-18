package com.example.shipping;

/**
 * Quotes a delivery to a customer.
 */
public final class ShippingQuote
{
	private ShippingQuote()
	{
	}

	/**
	 * Returns how many days a parcel travels.
	 *
	 * @param speed the shipping speed
	 * @return the number of days
	 */
	public static int transitDays(Speed speed)
	{
		switch (speed)
		{
			case ECONOMY:
				return {{economy_days}};
			case EXPRESS:
				return 2;
			case OVERNIGHT:
				return 1;
			default:
				return 0;
		}
	}
}
