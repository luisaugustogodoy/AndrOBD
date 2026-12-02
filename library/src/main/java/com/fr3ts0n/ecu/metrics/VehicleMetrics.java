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

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.EcuDataPv;

/**
 * Collects the live values the dashboard needs from the PID data store of the protocol and feeds
 * the fuel and battery calculations.
 *
 * Every value is NaN while the vehicle has not answered the corresponding PID (or stopped
 * answering it), so unsupported PIDs are never shown as "0". Values are always provided in metric
 * units, independent of the unit system selected in the settings.
 */
public class VehicleMetrics
{
	/** PIDs which are needed by the dashboard (polled with priority) */
	public static final int[] REQUIRED_PIDS =
		{0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x23, 0x24, 0x33,
		 0x34, 0x42, 0x44};

	/** pressure of the standard atmosphere [kPa]: reference for the boost without barometer */
	public static final double STANDARD_BARO_KPA = 101.325;

	/**
	 * A value which was not refreshed for this long [ms] is considered gone.
	 * The slowest PID of the set (coolant) is requested every 10 s.
	 */
	public static final long STALE_MS = 20_000;

	private final FuelMetrics fuel;
	private final BatteryMonitor battery;

	private double rpm = Double.NaN;
	private double speedKmh = Double.NaN;
	private double loadPct = Double.NaN;
	private double throttlePct = Double.NaN;
	private double mapKpa = Double.NaN;
	private double mafGs = Double.NaN;
	private double iatC = Double.NaN;
	private double coolantC = Double.NaN;
	private double lambda = Double.NaN;
	private double voltage = Double.NaN;
	private double baroKpa = Double.NaN;
	private double railKpa = Double.NaN;
	private double stftPct = Double.NaN;
	private double ltftPct = Double.NaN;
	private double timingDeg = Double.NaN;

	public VehicleMetrics(FuelMetrics fuel, BatteryMonitor battery)
	{
		this.fuel = fuel;
		this.battery = battery;
	}

	/**
	 * Convert a value to metric units
	 *
	 * @param value value in the unit given
	 * @param units unit text of the value as provided by the conversion
	 * @return value in metric unit (km/h, deg C, g/s, kPa), other units are unchanged
	 */
	static double toMetric(double value, String units)
	{
		if (units == null)
		{
			return value;
		}
		switch (units)
		{
			case "mph":
				return value * 1.609344;
			case "°F":
				return (value - 32.0) * 5.0 / 9.0;
			case "lb/min":
				return value * 453.59237 / 60.0;
			case "inHg":
				return value * 3.386389;
			case "PSI":
				return value * 6.894757;
			default:
				return value;
		}
	}

	/**
	 * Read a current value from the PID data store
	 *
	 * @param mnemonic mnemonic of the data item
	 * @param nowMs    current system time [ms]
	 * @return value in metric units, NaN if never received or outdated
	 */
	static double read(String mnemonic, long nowMs)
	{
		EcuDataItem item = EcuDataItems.byMnemonic.get(mnemonic);
		if (item == null || item.pv == null)
		{
			return Double.NaN;
		}
		long last = item.lastUpdate_ms;
		if (last == 0 || nowMs - last > STALE_MS)
		{
			return Double.NaN;
		}
		Object value = item.pv.get(EcuDataPv.FID_VALUE);
		if (!(value instanceof Number))
		{
			return Double.NaN;
		}
		return toMetric(((Number) value).doubleValue(), item.pv.getUnits());
	}

	/**
	 * Read all values and update the calculations
	 *
	 * @param nowMs current system time [ms]
	 */
	public void poll(long nowMs)
	{
		rpm = read("engine_speed", nowMs);
		speedKmh = read("vehicle_speed", nowMs);
		loadPct = read("engine_load_calculated", nowMs);
		throttlePct = read("throttle_position_abs", nowMs);
		mapKpa = read("intake_manifold_pressure", nowMs);
		mafGs = read("mass_airflow", nowMs);
		iatC = read("intake_air_temperature", nowMs);
		coolantC = read("engine_coolant_temperature", nowMs);
		voltage = read("ecu_voltage", nowMs);
		baroKpa = read("barometric_pressure", nowMs);
		stftPct = read("fuel_trim_short_b1", nowMs);
		ltftPct = read("fuel_trim_long_b1", nowMs);
		timingDeg = read("ignition_timing_advance_cyl1", nowMs);
		// fuel rail: direct injection (gauge pressure, wide range) is what a TSI reports;
		// absolute or vacuum referenced pressures are the alternatives of other engines
		railKpa = read("fuel_pressure_wr", nowMs);
		if (Double.isNaN(railKpa))
		{
			railKpa = read("fuel_pressure_abs", nowMs);
		}
		if (Double.isNaN(railKpa))
		{
			railKpa = read("fuel_pressure_rel", nowMs);
		}

		// lambda: measured by the wide range sensor if the car offers it ...
		lambda = read("o2_wr_lambda_b1s1", nowMs);
		if (Double.isNaN(lambda))
		{
			lambda = read("o2_wr_lambda_s1", nowMs);
		}
		// ... otherwise derive it from the commanded equivalence ratio (100 % = lambda 1.0)
		if (Double.isNaN(lambda))
		{
			double ratioPct = read("equiv_ratio_commanded", nowMs);
			if (!Double.isNaN(ratioPct) && ratioPct > 0)
			{
				lambda = 100.0 / ratioPct;
			}
		}

		fuel.update(nowMs, speedKmh, rpm, mafGs, mapKpa, iatC, lambda);
		battery.update(nowMs, voltage, rpm);
	}

	/**
	 * Calculate the boost (gauge pressure in the intake manifold)
	 *
	 * @param mapKpa  absolute pressure in the intake manifold [kPa]
	 * @param baroKpa barometric pressure [kPa], NaN if the car does not report it
	 * @return boost [bar], negative = vacuum; NaN without manifold pressure
	 */
	public static double boostBar(double mapKpa, double baroKpa)
	{
		if (Double.isNaN(mapKpa))
		{
			return Double.NaN;
		}
		double reference = Double.isNaN(baroKpa) ? STANDARD_BARO_KPA : baroKpa;
		return (mapKpa - reference) / 100.0;
	}

	/** @return boost [bar] = manifold pressure - barometric pressure, NaN if unknown */
	public double getBoostBar()
	{
		return boostBar(mapKpa, baroKpa);
	}

	/** @return true if the boost is referenced to the measured barometric pressure */
	public boolean isBoostReferencedToBaro()
	{
		return !Double.isNaN(baroKpa);
	}

	/** @return barometric pressure [kPa] */
	public double getBaroKpa()
	{
		return baroKpa;
	}

	/** @return fuel rail pressure [bar] */
	public double getRailBar()
	{
		return railKpa / 100.0;
	}

	/** @return short term fuel trim bank 1 [%] */
	public double getStftPct()
	{
		return stftPct;
	}

	/** @return long term fuel trim bank 1 [%] */
	public double getLtftPct()
	{
		return ltftPct;
	}

	/** @return ignition timing advance [deg before TDC] */
	public double getTimingDeg()
	{
		return timingDeg;
	}

	/** @return fuel calculations */
	public FuelMetrics getFuel()
	{
		return fuel;
	}

	/** @return battery watchdog */
	public BatteryMonitor getBattery()
	{
		return battery;
	}

	/** @return engine speed [1/min] */
	public double getRpm()
	{
		return rpm;
	}

	/** @return vehicle speed [km/h] */
	public double getSpeedKmh()
	{
		return speedKmh;
	}

	/** @return calculated engine load [%] */
	public double getLoadPct()
	{
		return loadPct;
	}

	/** @return absolute throttle position [%] */
	public double getThrottlePct()
	{
		return throttlePct;
	}

	/** @return intake manifold pressure [kPa] */
	public double getMapKpa()
	{
		return mapKpa;
	}

	/** @return mass air flow [g/s] */
	public double getMafGs()
	{
		return mafGs;
	}

	/** @return intake air temperature [deg C] */
	public double getIatC()
	{
		return iatC;
	}

	/** @return coolant temperature [deg C] */
	public double getCoolantC()
	{
		return coolantC;
	}

	/** @return lambda (1.0 = stoichiometric), NaN if the car does not report it */
	public double getLambda()
	{
		return lambda;
	}

	/** @return air/fuel ratio on the usual scan tool scale (lambda x 14.7), NaN if unknown */
	public double getAirFuelRatio()
	{
		return lambda * FuelMetrics.STOICH_GASOLINE;
	}

	/** @return module voltage as reported by the ECU [V], NaN if the car does not report it */
	public double getVoltage()
	{
		return voltage;
	}
}
