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
 * Fuel consumption calculated from OBD data (no fuel flow PID needed).
 *
 * <pre>
 *   air flow  [g/s]  = MAF sensor, or (if the car has none) estimated from manifold pressure
 *   fuel flow [g/s]  = air flow / (lambda * stoichiometric air/fuel ratio of the fuel)
 *   fuel flow [l/h]  = fuel flow [g/s] / fuel density * 3.6
 * </pre>
 *
 * Using the measured lambda (instead of assuming 1.0) accounts for enrichment while the engine
 * is cold or under full load and for the fuel cut-off while coasting.
 *
 * The stoichiometric ratio depends on the fuel: 14.7 for pure gasoline, 9.0 for ethanol. Brazilian
 * pump gasoline already contains a good share of ethanol (and flex cars burn any mix), so the
 * ethanol share is an input. All values are approximations: calibrate against real tank fillings
 * using the calibration factor (real litres / displayed litres).
 *
 * Unknown input values are passed as {@link Double#NaN}.
 */
public class FuelMetrics
{
	/** stoichiometric air/fuel ratio of pure gasoline (the reference scan tools use for A/F) */
	public static final double STOICH_GASOLINE = 14.7;
	/** stoichiometric air/fuel ratio of pure ethanol */
	public static final double STOICH_ETHANOL = 9.0;
	/** density of gasoline [g/ml] */
	public static final double DENSITY_GASOLINE = 0.745;
	/** density of ethanol [g/ml] */
	public static final double DENSITY_ETHANOL = 0.789;

	/** measured lambda above this is considered a fuel cut-off (no fuel injected) */
	public static final double FUEL_CUT_LAMBDA = 1.25;
	/** gaps between two samples longer than this [s] are not integrated (app paused, reconnect) */
	public static final double MAX_STEP_S = 5.0;
	/** below this speed [km/h] consumption is only meaningful in l/h, not in l/100km */
	public static final double MIN_SPEED_FOR_PER_100KM = 5.0;
	/** time constant of the display smoothing [s] */
	public static final double SMOOTHING_S = 2.0;
	/** minimum distance [km] before an average consumption is reported */
	public static final double MIN_AVERAGE_DISTANCE_KM = 0.05;

	/** gas constant of air [J/(kg K)] */
	private static final double R_AIR = 287.0;

	/** where the air flow came from */
	public enum AirSource
	{
		/** no air flow available -> no consumption */
		NONE,
		/** mass air flow sensor */
		MAF,
		/** estimated from manifold pressure, engine speed and intake air temperature */
		SPEED_DENSITY
	}

	private final double ethanolPercent;
	private final double displacementL;
	private final double volumetricEfficiency;
	private final double calibration;

	private long lastTimeMs = -1;
	private double fuelRateLph = Double.NaN;
	private double smoothedSpeedKmh = Double.NaN;
	private double smoothedFuelLph = Double.NaN;
	private double tripFuelL = 0;
	private double tripDistanceKm = 0;
	private double tripTimeS = 0;
	private AirSource airSource = AirSource.NONE;
	private boolean lambdaAssumed = false;
	private boolean fuelCut = false;

	/**
	 * @param ethanolPercent       ethanol share of the fuel [% by volume, 0...100]
	 * @param displacementL        engine displacement [l] (only used to estimate air flow)
	 * @param volumetricEfficiency volumetric efficiency (0.7...0.9, only used to estimate air flow)
	 * @param calibration         correction factor for the result (1.0 = none)
	 */
	public FuelMetrics(double ethanolPercent,
	                   double displacementL,
	                   double volumetricEfficiency,
	                   double calibration)
	{
		this.ethanolPercent = Math.max(0, Math.min(100, ethanolPercent));
		this.displacementL = displacementL;
		this.volumetricEfficiency = volumetricEfficiency;
		this.calibration = calibration;
	}

	/**
	 * Fuel density of a gasoline / ethanol blend
	 *
	 * @param ethanolPercent ethanol share [% by volume]
	 * @return density [g/ml]
	 */
	public static double fuelDensity(double ethanolPercent)
	{
		double e = Math.max(0, Math.min(100, ethanolPercent)) / 100.0;
		return e * DENSITY_ETHANOL + (1 - e) * DENSITY_GASOLINE;
	}

	/**
	 * Stoichiometric air/fuel ratio (mass) of a gasoline / ethanol blend
	 *
	 * @param ethanolPercent ethanol share [% by volume]
	 * @return kg air per kg fuel
	 */
	public static double stoichiometricRatio(double ethanolPercent)
	{
		double e = Math.max(0, Math.min(100, ethanolPercent)) / 100.0;
		// mass fraction of ethanol in the blend
		double w = e * DENSITY_ETHANOL / (e * DENSITY_ETHANOL + (1 - e) * DENSITY_GASOLINE);
		return 1.0 / ((1 - w) / STOICH_GASOLINE + w / STOICH_ETHANOL);
	}

	private static boolean valid(double value)
	{
		return !Double.isNaN(value) && !Double.isInfinite(value);
	}

	/**
	 * Estimate the air flow from manifold pressure (speed density method)
	 *
	 * @param mapKpa manifold absolute pressure [kPa]
	 * @param rpm    engine speed [1/min]
	 * @param iatC   intake air temperature [deg C]
	 * @return air mass flow [g/s]
	 */
	public double estimateAirFlow(double mapKpa, double rpm, double iatC)
	{
		double airKgPerS = mapKpa * 1000.0 * (displacementL / 1000.0) * volumetricEfficiency
		                   * (rpm / 120.0) / (R_AIR * (iatC + 273.15));
		return airKgPerS * 1000.0;
	}

	/**
	 * Process a new set of measurements
	 *
	 * @param timeMs   time of the measurements [ms]
	 * @param speedKmh vehicle speed [km/h]
	 * @param rpm      engine speed [1/min]
	 * @param mafGs    mass air flow [g/s]
	 * @param mapKpa   intake manifold pressure [kPa]
	 * @param iatC     intake air temperature [deg C]
	 * @param lambda   measured lambda (1.0 = stoichiometric)
	 */
	public void update(long timeMs, double speedKmh, double rpm, double mafGs,
	                   double mapKpa, double iatC, double lambda)
	{
		double dt = (lastTimeMs < 0) ? 0 : (timeMs - lastTimeMs) / 1000.0;
		lastTimeMs = timeMs;
		if (dt < 0 || dt > MAX_STEP_S)
		{
			// clock jump or data gap -> do not integrate over it
			dt = 0;
		}

		// 1. air flow
		double airGs;
		if (valid(mafGs) && mafGs >= 0)
		{
			airGs = mafGs;
			airSource = AirSource.MAF;
		}
		else if (valid(mapKpa) && valid(rpm) && valid(iatC) && rpm > 0 && mapKpa > 0)
		{
			airGs = estimateAirFlow(mapKpa, rpm, iatC);
			airSource = AirSource.SPEED_DENSITY;
		}
		else
		{
			airGs = Double.NaN;
			airSource = AirSource.NONE;
		}

		// 2. fuel flow
		if (!valid(airGs))
		{
			fuelRateLph = Double.NaN;
			fuelCut = false;
			lambdaAssumed = false;
		}
		else
		{
			lambdaAssumed = !(valid(lambda) && lambda >= 0.5 && lambda <= 3.0);
			double lam = lambdaAssumed ? 1.0 : lambda;
			fuelCut = lam > FUEL_CUT_LAMBDA;
			double fuelGs = fuelCut ? 0 : airGs / (lam * stoichiometricRatio(ethanolPercent));
			fuelRateLph = fuelGs / fuelDensity(ethanolPercent) * 3.6 * calibration;
		}

		// 3. display smoothing
		double alpha = (dt <= 0) ? 1.0 : 1.0 - Math.exp(-dt / SMOOTHING_S);
		smoothedFuelLph = smooth(smoothedFuelLph, fuelRateLph, alpha);
		smoothedSpeedKmh = smooth(smoothedSpeedKmh, speedKmh, alpha);

		// 4. trip integration (only if fuel flow and speed are both known)
		if (dt > 0 && valid(fuelRateLph) && valid(speedKmh))
		{
			tripFuelL += fuelRateLph * dt / 3600.0;
			tripDistanceKm += speedKmh * dt / 3600.0;
			tripTimeS += dt;
		}
	}

	private static double smooth(double old, double now, double alpha)
	{
		if (!valid(now))
		{
			return Double.NaN;
		}
		if (!valid(old))
		{
			return now;
		}
		return old + alpha * (now - old);
	}

	/** @return current fuel flow [l/h] (smoothed), NaN if unknown */
	public double getFuelRateLph()
	{
		return smoothedFuelLph;
	}

	/** @return instant consumption [l/100km] (smoothed), NaN if unknown or (nearly) standing */
	public double getInstantLper100km()
	{
		if (!valid(smoothedFuelLph) || !valid(smoothedSpeedKmh)
		    || smoothedSpeedKmh < MIN_SPEED_FOR_PER_100KM)
		{
			return Double.NaN;
		}
		return smoothedFuelLph / smoothedSpeedKmh * 100.0;
	}

	/** @return average consumption since last reset [l/100km], NaN if not enough distance */
	public double getAverageLper100km()
	{
		if (tripDistanceKm < MIN_AVERAGE_DISTANCE_KM)
		{
			return Double.NaN;
		}
		return tripFuelL / tripDistanceKm * 100.0;
	}

	/** @return fuel used since last reset [l] */
	public double getTripFuelL()
	{
		return tripFuelL;
	}

	/** @return distance since last reset [km] */
	public double getTripDistanceKm()
	{
		return tripDistanceKm;
	}

	/** @return time covered by the trip statistics [s] */
	public double getTripTimeS()
	{
		return tripTimeS;
	}

	/** @return source of the air flow of the last update */
	public AirSource getAirSource()
	{
		return airSource;
	}

	/** @return true if no lambda was available and 1.0 was assumed for the last update */
	public boolean isLambdaAssumed()
	{
		return lambdaAssumed;
	}

	/** @return true if the engine is currently in fuel cut-off */
	public boolean isFuelCut()
	{
		return fuelCut;
	}

	/** Start a new trip */
	public void resetTrip()
	{
		tripFuelL = 0;
		tripDistanceKm = 0;
		tripTimeS = 0;
	}
}
