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

package com.fr3ts0n.ecu.metrics;

/**
 * Battery voltage watchdog.
 *
 * A single voltage limit does not work for a car: with the engine off a healthy battery shows
 * 12.4...12.7 V, with the engine running the alternator lifts it to about 13.8...14.5 V, and while
 * cranking it legitimately drops to 9...11 V. This monitor therefore classifies the engine state
 * (from engine speed) first and judges the voltage against the limit of that state:
 *
 * <ul>
 * <li>engine off: below {@code lowRestingV} -> {@link Alert#LOW_RESTING} (discharged battery)</li>
 * <li>engine running: below {@code lowChargingV} -> {@link Alert#LOW_CHARGING} (alternator, belt
 * or a battery that can not take charge)</li>
 * <li>cranking: never an alert, but the lowest voltage is recorded</li>
 * </ul>
 *
 * An alert needs the condition to persist for {@link #DEBOUNCE_MS}, and after the engine has
 * started the voltage is ignored for {@link #SETTLE_MS} (recovery after the starter).
 *
 * Limits of what can be seen from a phone: this only detects a discharged battery or a failing
 * charging system. A worn-out battery still shows a normal resting voltage; its typical symptom
 * is a deep voltage dip while cranking, which a polled Bluetooth adapter (about 1 reading per
 * second) can only catch by luck, so {@link #getMinCrankingVoltage()} is indicative at best.
 */
public class BatteryMonitor
{
	/** engine speed below which the engine is considered stopped [1/min] */
	public static final double RPM_STOPPED = 100;
	/** engine speed from which the engine is considered running [1/min] */
	public static final double RPM_RUNNING = 500;
	/** voltage above which the engine is considered running if no engine speed is available [V] */
	public static final double VOLTAGE_CHARGING = 13.2;
	/** time to ignore the voltage after the engine started [ms] */
	public static final long SETTLE_MS = 10_000;
	/** time a low voltage has to persist before the alert is raised [ms] */
	public static final long DEBOUNCE_MS = 10_000;
	/** voltage the battery has to recover above the limit to clear an alert [V] */
	public static final double HYSTERESIS_V = 0.2;

	/** state of the engine as far as it can be told from engine speed */
	public enum State
	{
		UNKNOWN, ENGINE_OFF, CRANKING, RUNNING
	}

	/** active alert */
	public enum Alert
	{
		NONE, LOW_RESTING, LOW_CHARGING
	}

	private final double lowRestingV;
	private final double lowChargingV;
	private final double offsetV;

	private State state = State.UNKNOWN;
	private Alert alert = Alert.NONE;
	private double voltage = Double.NaN;
	private double minCrankingV = Double.NaN;
	private long runningSinceMs = -1;
	private long lowSinceMs = -1;

	/**
	 * @param lowRestingV  alert limit with the engine off [V]
	 * @param lowChargingV alert limit with the engine running [V]
	 * @param offsetV      correction added to every reading [V] (cheap adapters read off by 0.1...0.5 V)
	 */
	public BatteryMonitor(double lowRestingV, double lowChargingV, double offsetV)
	{
		this.lowRestingV = lowRestingV;
		this.lowChargingV = lowChargingV;
		this.offsetV = offsetV;
	}

	private static boolean valid(double value)
	{
		return !Double.isNaN(value) && !Double.isInfinite(value);
	}

	/**
	 * Process a new reading
	 *
	 * @param timeMs time of the reading [ms]
	 * @param volts  battery / module voltage [V], NaN if unknown
	 * @param rpm    engine speed [1/min], NaN if unknown
	 */
	public void update(long timeMs, double volts, double rpm)
	{
		if (!valid(volts))
		{
			return;
		}
		voltage = volts + offsetV;

		// 1. engine state
		State newState;
		if (valid(rpm))
		{
			newState = rpm < RPM_STOPPED ? State.ENGINE_OFF
			                             : rpm < RPM_RUNNING ? State.CRANKING : State.RUNNING;
		}
		else
		{
			newState = voltage >= VOLTAGE_CHARGING ? State.RUNNING : State.ENGINE_OFF;
		}

		if (newState != state)
		{
			// limits differ per state -> start over
			state = newState;
			lowSinceMs = -1;
			alert = Alert.NONE;
			if (state == State.RUNNING)
			{
				runningSinceMs = timeMs;
			}
		}

		// 2. cranking voltage
		if (state == State.CRANKING && (!valid(minCrankingV) || voltage < minCrankingV))
		{
			minCrankingV = voltage;
		}

		// 3. limit check
		double limit = Double.NaN;
		Alert candidate = Alert.NONE;
		if (state == State.ENGINE_OFF)
		{
			limit = lowRestingV;
			candidate = Alert.LOW_RESTING;
		}
		else if (state == State.RUNNING && timeMs - runningSinceMs >= SETTLE_MS)
		{
			limit = lowChargingV;
			candidate = Alert.LOW_CHARGING;
		}

		if (!valid(limit))
		{
			// cranking, unknown or still settling -> nothing to judge
			lowSinceMs = -1;
			return;
		}

		// an active alert needs some recovery before it is cleared
		double effectiveLimit = (alert == candidate) ? limit + HYSTERESIS_V : limit;
		if (voltage < effectiveLimit)
		{
			if (lowSinceMs < 0)
			{
				lowSinceMs = timeMs;
			}
			if (timeMs - lowSinceMs >= DEBOUNCE_MS)
			{
				alert = candidate;
			}
		}
		else
		{
			lowSinceMs = -1;
			alert = Alert.NONE;
		}
	}

	/** @return last voltage including the correction offset [V], NaN if never received */
	public double getVoltage()
	{
		return voltage;
	}

	/** @return engine state */
	public State getState()
	{
		return state;
	}

	/** @return active alert */
	public Alert getAlert()
	{
		return alert;
	}

	/** @return lowest voltage seen while cranking [V], NaN if no start was observed */
	public double getMinCrankingVoltage()
	{
		return minCrankingV;
	}
}
