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

/**
 * Simulated vehicle for the demo mode.
 *
 * Instead of random saw-tooth values, the key engine parameters follow one coherent driving
 * cycle (idle - urban acceleration - cruise - stop - road acceleration - cruise - stop), so that
 * every value is consistent with the others (speed vs. RPM, load vs. manifold pressure vs. air
 * flow, lambda in closed loop / enrichment / fuel cut, coolant warm-up, battery voltage while
 * cranking and running).
 *
 * The simulation is a pure function of the elapsed time, so it is deterministic and testable.
 * It returns the raw payload bytes exactly like an ECU would answer to a mode 01 request.
 */
public class DemoVehicle
{
	/** length of the driving cycle [s] */
	public static final double CYCLE_S = 180.0;
	/** duration of the engine start (cranking) at the very beginning of the demo [s] */
	public static final double CRANKING_S = 2.5;
	/** engine displacement [l] */
	public static final double DISPLACEMENT_L = 1.8;
	/** volumetric efficiency used to derive the air flow */
	public static final double VOLUMETRIC_EFFICIENCY = 0.80;
	/** idle speed [1/min] */
	public static final double IDLE_RPM = 800.0;

	/** speed profile of one cycle: {time [s], speed [km/h]}, linear in between */
	private static final double[][] SPEED_PROFILE =
		{
			{0, 0}, {12, 0}, {27, 50}, {45, 50}, {55, 0}, {65, 0},
			{85, 90}, {125, 90}, {140, 60}, {150, 60}, {165, 0}, {180, 0}
		};

	/**
	 * "Supported PIDs" answers of the simulated ECU (PID 00, 20, 40), without the leading "41".
	 *
	 * Superset of the sample ECU of the demo mode, extended by everything the simulation delivers
	 * and the dashboard needs: mass air flow (10), wide range lambda (24), module voltage (42)
	 * and commanded equivalence ratio (44).
	 */
	public static final String[] SUPPORTED_PID_RESPONSES =
		{
			"00BE3FB811",   // 01-20: ... 04 05 0B 0C 0D 0F 10 11 ..., next block
			"2030002001",   // 21-40: 23 (fuel rail), 24, 33 (barometer), next block
			"4050000000"    // 41-60: 42 44
		};

	/**
	 * Simulate a turbo engine with direct injection (VW 2.0 TSI) instead of the naturally
	 * aspirated Honda engine: boost under load and high fuel rail pressure.
	 */
	public static volatile boolean turbo = false;

	/** barometric pressure of the demo [kPa] */
	public static final double BARO_KPA = 101.0;

	/** engine speed per vehicle speed [1/min per km/h] for gears 1...5 */
	private static final double[] RPM_PER_KMH = {0, 105, 62, 42, 30, 23};

	/**
	 * Complete simulated state of the vehicle at a given point in time
	 */
	public static class State
	{
		public double timeS;
		public boolean cranking;
		public boolean fuelCut;
		public double speedKmh;
		public double accelMs2;
		public int gear;
		public double rpm;
		public double loadPct;
		public double throttlePct;
		public double mapKpa;
		public double iatC;
		public double coolantC;
		public double mafGs;
		public double lambda;
		public double batteryV;
		public double railBar;
		public double stftPct;
		public double ltftPct;
		public double timingDeg;
	}

	/**
	 * Get vehicle speed from the speed profile
	 *
	 * @param timeS time since start [s]
	 * @return vehicle speed [km/h]
	 */
	static double profileSpeed(double timeS)
	{
		double t = timeS % CYCLE_S;
		if (t < 0) t += CYCLE_S;
		for (int i = 1; i < SPEED_PROFILE.length; i++)
		{
			if (t <= SPEED_PROFILE[i][0])
			{
				double t0 = SPEED_PROFILE[i - 1][0];
				double t1 = SPEED_PROFILE[i][0];
				double v0 = SPEED_PROFILE[i - 1][1];
				double v1 = SPEED_PROFILE[i][1];
				return v0 + (v1 - v0) * (t - t0) / (t1 - t0);
			}
		}
		return 0;
	}

	private static double clamp(double value, double min, double max)
	{
		return Math.max(min, Math.min(max, value));
	}

	/**
	 * Calculate the complete vehicle state
	 *
	 * @param elapsedMs time since start of the demo [ms]
	 * @return simulated vehicle state
	 */
	public State stateAt(long elapsedMs)
	{
		State s = new State();
		double t = Math.max(0, elapsedMs) / 1000.0;
		s.timeS = t;
		s.cranking = t < CRANKING_S;

		// ambient
		s.iatC = 28 + 6 * (1 - Math.exp(-t / 200.0));
		s.coolantC = 90 - 55 * Math.exp(-t / 150.0) + 0.4 * Math.sin(t / 9.0);

		if (s.cranking)
		{
			s.railBar = turbo ? 8 : 3;
			s.timingDeg = 5;
			s.speedKmh = 0;
			s.gear = 0;
			s.rpm = 250 + 20 * Math.sin(t * 25);
			s.loadPct = 30;
			s.throttlePct = 12;
			s.mapKpa = 95;
			s.lambda = 0.80;
			s.batteryV = 10.4 + 0.3 * Math.sin(t * 12);
			s.mafGs = 0.5;
			return s;
		}

		// time within the driving cycle (cycle starts when the engine is running)
		double tc = t - CRANKING_S;
		s.speedKmh = profileSpeed(tc);
		s.accelMs2 = (profileSpeed(tc + 0.5) - profileSpeed(tc - 0.5)) / 3.6;

		// gear selection and engine speed
		if (s.speedKmh < 15) s.gear = 1;
		else if (s.speedKmh < 30) s.gear = 2;
		else if (s.speedKmh < 50) s.gear = 3;
		else if (s.speedKmh < 75) s.gear = 4;
		else s.gear = 5;
		s.rpm = Math.max(IDLE_RPM, s.speedKmh * RPM_PER_KMH[s.gear])
		        + 12 * Math.sin(tc * 3.1) + 8 * Math.sin(tc * 7.7);

		// deceleration with engaged gear -> fuel cut-off
		s.fuelCut = s.speedKmh > 20 && s.accelMs2 < -0.45;

		// engine load: idle + road load + acceleration
		if (s.fuelCut)
		{
			s.loadPct = 5;
		}
		else
		{
			s.loadPct = 15 + 0.25 * s.speedKmh + 28 * Math.max(0, s.accelMs2);
		}
		s.loadPct = clamp(s.loadPct, 0, 100);
		s.throttlePct = clamp(12 + 0.8 * (s.loadPct - 15), 0, 100);
		s.mapKpa = turbo
		           // turbo: vacuum at part load, up to about 1 bar of boost under acceleration
		           ? clamp(28 + 1.9 * s.loadPct + 55 * Math.max(0, s.accelMs2), 20, 205)
		           : clamp(22 + 0.85 * s.loadPct, 15, 99);

		// air flow from speed-density: m = p * V * VE * n / (120 * R * T)
		double tempK = s.iatC + 273.15;
		double airKgS = s.mapKpa * 1000 * (DISPLACEMENT_L / 1000.0) * VOLUMETRIC_EFFICIENCY
		                * (s.rpm / 120.0) / (287.0 * tempK);
		s.mafGs = airKgS * 1000;

		// lambda: fuel cut -> very lean, power enrichment -> rich, otherwise closed loop dither
		if (s.fuelCut)
		{
			s.lambda = 1.60;
		}
		else if (s.loadPct > 60)
		{
			s.lambda = 0.88;
		}
		else
		{
			s.lambda = 1.0 + 0.025 * Math.sin(2 * Math.PI * tc / 1.7) + 0.005 * Math.sin(tc * 7);
		}

		// battery: alternator charging, slight dip under high load
		s.batteryV = 14.15 + 0.12 * Math.sin(2 * Math.PI * tc / 7.0) - 0.002 * s.loadPct;

		// direct injection: 40 bar at idle up to about 110 bar under load
		s.railBar = turbo ? clamp(40 + 0.9 * s.loadPct + 6 * Math.sin(tc * 1.3), 35, 120)
		                  : 3.5 + 0.1 * Math.sin(tc);
		s.stftPct = s.fuelCut ? 0 : 2.5 * Math.sin(2 * Math.PI * tc / 1.7);
		s.ltftPct = 2.3;
		s.timingDeg = s.fuelCut ? 2 : clamp(32 - 0.28 * s.loadPct + 3 * Math.sin(tc * 0.7), -5, 40);
		return s;
	}

	private static byte[] bytes(int... values)
	{
		byte[] result = new byte[values.length];
		for (int i = 0; i < values.length; i++)
		{
			result[i] = (byte) values[i];
		}
		return result;
	}

	private static int u8(double value)
	{
		return (int) Math.round(clamp(value, 0, 255));
	}

	private static int u16(double value)
	{
		return (int) Math.round(clamp(value, 0, 65535));
	}

	/**
	 * Get payload of the response for a mode 01 PID
	 *
	 * @param pid       requested PID
	 * @param elapsedMs time since start of the demo [ms]
	 * @return raw payload bytes, or null if this PID is not simulated
	 */
	public byte[] getPidData(int pid, long elapsedMs)
	{
		State s = stateAt(elapsedMs);
		int raw;
		switch (pid)
		{
			case 0x04:      // calculated engine load
				return bytes(u8(s.loadPct * 255 / 100));
			case 0x05:      // coolant temperature
				return bytes(u8(s.coolantC + 40));
			case 0x0B:      // intake manifold pressure
				return bytes(u8(s.mapKpa));
			case 0x0C:      // engine speed
				raw = u16(s.rpm * 4);
				return bytes(raw >> 8, raw & 0xFF);
			case 0x0D:      // vehicle speed
				return bytes(u8(s.speedKmh));
			case 0x0F:      // intake air temperature
				return bytes(u8(s.iatC + 40));
			case 0x10:      // mass air flow
				raw = u16(s.mafGs * 100);
				return bytes(raw >> 8, raw & 0xFF);
			case 0x11:      // absolute throttle position
				return bytes(u8(s.throttlePct * 255 / 100));
			case 0x24:      // wide range O2 sensor 1: lambda (0..2) + sensor voltage (0..8 V)
				raw = u16(s.lambda * 65535 / 2);
				int volt = u16(clamp(2.0 + (s.lambda - 1.0) * 4.0, 0, 8) * 65535 / 8);
				return bytes(raw >> 8, raw & 0xFF, volt >> 8, volt & 0xFF);
			case 0x42:      // control module voltage
				raw = u16(s.batteryV * 1000);
				return bytes(raw >> 8, raw & 0xFF);
			case 0x06:      // short term fuel trim bank 1: (A - 128) * 100 / 128
				return bytes(u8(128 + s.stftPct * 128 / 100));
			case 0x07:      // long term fuel trim bank 1
				return bytes(u8(128 + s.ltftPct * 128 / 100));
			case 0x0E:      // timing advance: A / 2 - 64
				return bytes(u8((s.timingDeg + 64) * 2));
			case 0x23:      // fuel rail gauge pressure: 10 kPa per bit
				raw = u16(s.railBar * 100 / 10);
				return bytes(raw >> 8, raw & 0xFF);
			case 0x33:      // barometric pressure [kPa]
				return bytes(u8(BARO_KPA));
			case 0x44:      // commanded equivalence ratio (1 / lambda), 100 % = stoichiometric
				raw = u16(32768.0 / Math.max(0.5, Math.min(s.lambda, 2.0)));
				return bytes(raw >> 8, raw & 0xFF);
			default:
				return null;
		}
	}

	/**
	 * Answer of the simulated ECU to a Mode 06 request
	 *
	 * @param mid       requested MID
	 * @param elapsedMs time since start of the demo [ms]
	 * @return response telegram (hex, without spaces)
	 */
	public String getMisfireResponse(int mid, long elapsedMs)
	{
		if (mid == 0xA0)
		{
			// MIDs A1 (general) and A2..A5 (cylinders 1..4) supported
			return "46A0F8000000";
		}
		int cylinder = mid - 0xA1;
		// cylinder 3 misfires a little after the engine got warm: something to look at
		long seconds = elapsedMs / 1000;
		int current = cylinder == 3 ? (int) Math.min(seconds / 20, 250) : 0;
		int avg = cylinder == 3 ? 4 : 0;
		return String.format("46%02X0B24%04X0000FFFF%02X0C24%04X0000FFFF", mid, avg, mid, current);
	}
}
