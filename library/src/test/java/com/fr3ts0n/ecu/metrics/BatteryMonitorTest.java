package com.fr3ts0n.ecu.metrics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BatteryMonitorTest
{
	private static final double NAN = Double.NaN;

	private static BatteryMonitor monitor()
	{
		return new BatteryMonitor(12.0, 13.0, 0.0);
	}

	/** feed constant readings once per second */
	private static long feed(BatteryMonitor m, long fromMs, int seconds, double volts, double rpm)
	{
		long t = fromMs;
		for (int i = 0; i < seconds; i++)
		{
			m.update(t, volts, rpm);
			t += 1000;
		}
		return t;
	}

	@Test
	void healthyBatteryWithEngineOffRaisesNoAlert()
	{
		BatteryMonitor m = monitor();
		feed(m, 0, 120, 12.4, 0);
		assertEquals(BatteryMonitor.State.ENGINE_OFF, m.getState());
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());
	}

	@Test
	void dischargedBatteryRaisesAlertOnlyAfterDebounce()
	{
		BatteryMonitor m = monitor();
		long t = feed(m, 0, 5, 11.6, 0);
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());      // too short to be sure
		feed(m, t, 10, 11.6, 0);
		assertEquals(BatteryMonitor.Alert.LOW_RESTING, m.getAlert());
	}

	@Test
	void alertClearsOnlyAfterRealRecovery()
	{
		BatteryMonitor m = monitor();
		long t = feed(m, 0, 15, 11.6, 0);
		assertEquals(BatteryMonitor.Alert.LOW_RESTING, m.getAlert());
		t = feed(m, t, 3, 12.1, 0);                                   // above limit, inside hysteresis
		assertEquals(BatteryMonitor.Alert.LOW_RESTING, m.getAlert());
		feed(m, t, 3, 12.4, 0);
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());
	}

	@Test
	void chargingVoltageIsNormalWhileRunning()
	{
		BatteryMonitor m = monitor();
		feed(m, 0, 120, 14.2, 900);
		assertEquals(BatteryMonitor.State.RUNNING, m.getState());
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());
	}

	@Test
	void failingChargingSystemIsDetectedWhileRunning()
	{
		BatteryMonitor m = monitor();
		// 12.6 V is fine with the engine off, but proves the alternator is not charging
		long t = feed(m, 0, 15, 12.6, 900);
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());        // still settling after the start
		feed(m, t, 15, 12.6, 900);
		assertEquals(BatteryMonitor.Alert.LOW_CHARGING, m.getAlert());
	}

	@Test
	void crankingDipIsNotAnAlarm()
	{
		BatteryMonitor m = monitor();
		long t = feed(m, 0, 30, 12.5, 0);                             // engine off
		t = feed(m, t, 3, 9.8, 250);                                  // cranking
		assertEquals(BatteryMonitor.State.CRANKING, m.getState());
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());
		t = feed(m, t, 5, 12.4, 900);                                 // engine just started, recovering
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());
		feed(m, t, 60, 14.1, 900);
		assertEquals(BatteryMonitor.Alert.NONE, m.getAlert());
		assertEquals(9.8, m.getMinCrankingVoltage(), 1e-9);
	}

	@Test
	void offsetCorrectsAdapterReadings()
	{
		BatteryMonitor m = new BatteryMonitor(12.0, 13.0, -0.3);
		feed(m, 0, 15, 12.1, 0);                                      // really 11.8 V
		assertEquals(11.8, m.getVoltage(), 1e-9);
		assertEquals(BatteryMonitor.Alert.LOW_RESTING, m.getAlert());
	}

	@Test
	void withoutEngineSpeedTheVoltageDecidesTheState()
	{
		BatteryMonitor m = monitor();
		m.update(0, 14.2, NAN);
		assertEquals(BatteryMonitor.State.RUNNING, m.getState());
		m.update(1000, 12.3, NAN);
		assertEquals(BatteryMonitor.State.ENGINE_OFF, m.getState());
	}

	@Test
	void missingVoltageIsIgnored()
	{
		BatteryMonitor m = monitor();
		m.update(0, NAN, 800);
		assertEquals(BatteryMonitor.State.UNKNOWN, m.getState());
		assertTrue(Double.isNaN(m.getVoltage()), "no voltage yet");
	}
}
