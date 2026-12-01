package com.fr3ts0n.ecu.prot.obd;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The simulated demo vehicle must be internally consistent, otherwise the dashboard can not be
 * judged in demo mode (consumption, A/F ratio, battery alert, ...).
 */
class DemoVehicleTest
{
	private final DemoVehicle car = new DemoVehicle();

	/** elapsed time in ms for a time [s] within the driving cycle (cycle starts after cranking) */
	private static long cycle(double seconds)
	{
		return (long) ((DemoVehicle.CRANKING_S + seconds) * 1000);
	}

	private static int word(byte[] data)
	{
		return ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
	}

	@Test
	void startsWithCranking()
	{
		DemoVehicle.State s = car.stateAt(1000);
		assertTrue(s.cranking, "engine should be cranking during the first seconds");
		assertTrue(s.rpm < 400, "cranking speed expected, was " + s.rpm);
		assertTrue(s.batteryV < 11.0, "battery voltage must dip while cranking, was " + s.batteryV);
	}

	@Test
	void idlesAfterStart()
	{
		DemoVehicle.State s = car.stateAt(cycle(5));
		assertTrue(!s.cranking, "cranking must be over");
		assertEquals(0.0, s.speedKmh, 0.001);
		assertEquals(800.0, s.rpm, 25.0);
		assertTrue(s.lambda > 0.95 && s.lambda < 1.05, "closed loop lambda expected, was " + s.lambda);
		assertTrue(s.batteryV > 13.5, "alternator must charge, was " + s.batteryV);
		assertTrue(s.mafGs > 2 && s.mafGs < 6, "idle air flow unrealistic: " + s.mafGs);
	}

	@Test
	void cruisesAtRoadSpeed()
	{
		DemoVehicle.State s = car.stateAt(cycle(100));
		assertEquals(90.0, s.speedKmh, 0.5);
		assertEquals(5, s.gear);
		assertTrue(s.rpm > 1900 && s.rpm < 2300, "cruise rpm unrealistic: " + s.rpm);
		assertTrue(!s.fuelCut, "no fuel cut while cruising");
	}

	@Test
	void cutsFuelWhenCoasting()
	{
		// 90 -> 60 km/h
		DemoVehicle.State s = car.stateAt(cycle(130));
		assertTrue(s.fuelCut, "fuel cut expected while decelerating");
		assertTrue(s.lambda > 1.3, "lean reading expected in fuel cut, was " + s.lambda);
	}

	@Test
	void enrichesUnderHardAcceleration()
	{
		DemoVehicle.State s = car.stateAt(cycle(75));
		assertTrue(s.accelMs2 > 1.0, "acceleration expected, was " + s.accelMs2);
		assertEquals(0.88, s.lambda, 0.0001);
	}

	@Test
	void drivingCycleRepeats()
	{
		for (double t = 0; t < DemoVehicle.CYCLE_S; t += 7.5)
		{
			assertEquals(car.stateAt(cycle(t)).speedKmh,
			             car.stateAt(cycle(t + DemoVehicle.CYCLE_S)).speedKmh, 1e-9);
		}
	}

	@Test
	void coolantWarmsUp()
	{
		double cold = car.stateAt(3000).coolantC;
		double warm = car.stateAt(900_000).coolantC;
		assertTrue(cold < 45, "cold start expected, was " + cold);
		assertTrue(warm > 85 && warm < 95, "operating temperature expected, was " + warm);
	}

	@Test
	void rawBytesDecodeToSimulatedState()
	{
		long t = cycle(100) + 250;
		DemoVehicle.State s = car.stateAt(t);

		assertEquals(s.rpm, word(car.getPidData(0x0C, t)) / 4.0, 0.25);
		assertEquals(s.speedKmh, car.getPidData(0x0D, t)[0] & 0xFF, 0.5);
		assertEquals(s.coolantC, (car.getPidData(0x05, t)[0] & 0xFF) - 40, 0.5);
		assertEquals(s.mafGs, word(car.getPidData(0x10, t)) / 100.0, 0.01);
		assertEquals(s.mapKpa, car.getPidData(0x0B, t)[0] & 0xFF, 0.5);
		assertEquals(s.batteryV, word(car.getPidData(0x42, t)) / 1000.0, 0.001);
		assertEquals(s.lambda, word(car.getPidData(0x24, t)) * 2.0 / 65535.0, 0.0001);
		assertEquals(1.0 / s.lambda, word(car.getPidData(0x44, t)) / 32768.0, 0.0001);
	}

	@Test
	void payloadLengthsMatchPidDefinitions()
	{
		int[][] expected = {{0x04, 1}, {0x05, 1}, {0x0B, 1}, {0x0C, 2}, {0x0D, 1}, {0x0F, 1},
		                    {0x10, 2}, {0x11, 1}, {0x24, 4}, {0x42, 2}, {0x44, 2}};
		for (int[] e : expected)
		{
			byte[] data = car.getPidData(e[0], 20_000);
			assertNotNull(data);
			assertEquals(e[1], data.length);
		}
	}

	@Test
	void unknownPidIsNotSimulated()
	{
		assertNull(car.getPidData(0x14, 1000));
	}

	@Test
	void announcedPidsCoverTheSimulatedPids()
	{
		int[] simulated = {0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x24, 0x42, 0x44};
		for (int pid : simulated)
		{
			boolean announced = false;
			for (String response : DemoVehicle.SUPPORTED_PID_RESPONSES)
			{
				int start = Integer.parseInt(response.substring(0, 2), 16);
				long mask = Long.parseLong(response.substring(2), 16);
				int offset = pid - start;
				if (offset >= 1 && offset <= 32 && ((mask >> (32 - offset)) & 1) != 0)
				{
					announced = true;
				}
			}
			assertTrue(announced, String.format("PID %02X is simulated but not announced as supported", pid));
		}
	}
}
