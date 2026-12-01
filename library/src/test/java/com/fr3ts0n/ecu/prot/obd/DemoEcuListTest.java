/*
 * Added in the luisaugustogodoy/AndrOBD fork of AndrOBD.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation; either version 2 of
 * the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 */

package com.fr3ts0n.ecu.prot.obd;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The demo mode offers the ECUs of the original demo and the two of the Honda Civic
 */
class DemoEcuListTest
{
	@Test
	@SuppressWarnings("unchecked")
	void demoOffersTheOriginalEcusAndTheTwoOfTheCivic() throws Exception
	{
		ElmProt elm = new ElmProt();
		final AtomicReference<Set<Integer>> found = new AtomicReference<>();
		elm.addPropertyChangeListener(event ->
		{
			if (ElmProt.PROP_ECU_ADDRESS.equals(event.getPropertyName()))
			{
				found.set(new TreeSet<>((Set<Integer>) event.getNewValue()));
			}
		});

		Thread demo = new Thread(elm);
		demo.setDaemon(true);
		demo.start();
		try
		{
			long end = System.currentTimeMillis() + 15_000;
			while (found.get() == null && System.currentTimeMillis() < end)
			{
				Thread.sleep(50);
			}
		}
		finally
		{
			// stop the demo thread and wait until it is gone: it works on static protocol state
			// which other tests rely on
			ElmProt.runDemo = false;
			demo.interrupt();
			demo.join(10_000);
			// the demo leaves queued commands and PID lists in static fields: clear them,
			// otherwise they leak into the tests which run afterwards in the same JVM
			elm.reset();
		}
		assertTrue(!demo.isAlive(), "the demo thread did not stop");

		Set<Integer> addresses = found.get();
		assertTrue(addresses != null, "the demo reported no ECU addresses");
		int[] expected = {0x10, 0x7E8, 0x7E9, 0x7EA, 0x18DAF110, 0x18DAF111, 0x18DAF11D};
		for (int address : expected)
		{
			assertTrue(addresses.contains(address),
			           String.format("ECU 0x%X is missing, found: %s", address, addresses));
		}
	}
}
