package com.fr3ts0n.ecu.metrics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Expected values are worked out by hand from the formulas:
 * 10 g/s air at lambda 1.0 on gasoline = 10 / 14.7 = 0.6803 g/s fuel
 * = 0.6803 / 0.745 * 3.6 = 3.2872 l/h = 5.479 l/100km at 60 km/h
 */
class FuelMetricsTest
{
	private static final double NAN = Double.NaN;
	private static final double GASOLINE_10GS_LPH = 10.0 / 14.7 / 0.745 * 3.6;

	/** feed constant measurements every 500 ms */
	private static void drive(FuelMetrics fm, int samples, double speed, double maf, double lambda)
	{
		for (int i = 0; i < samples; i++)
		{
			fm.update(i * 500L, speed, 2000, maf, NAN, NAN, lambda);
		}
	}

	@Test
	void stoichiometryOfPureFuels()
	{
		assertEquals(14.7, FuelMetrics.stoichiometricRatio(0), 1e-9);
		assertEquals(9.0, FuelMetrics.stoichiometricRatio(100), 1e-9);
		assertEquals(0.745, FuelMetrics.fuelDensity(0), 1e-9);
		assertEquals(0.789, FuelMetrics.fuelDensity(100), 1e-9);
	}

	@Test
	void ethanolBlendNeedsLessAirThanPureGasoline()
	{
		// Brazilian style gasoline with 27 % ethanol
		double stoich = FuelMetrics.stoichiometricRatio(27);
		assertTrue(stoich > 12.3 && stoich < 12.7, "unexpected stoichiometric ratio " + stoich);
		assertEquals(0.757, FuelMetrics.fuelDensity(27), 0.001);
	}

	@Test
	void consumptionAtSteadySpeedFromMaf()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(fm, 40, 60, 10.0, 1.0);

		assertEquals(GASOLINE_10GS_LPH, fm.getFuelRateLph(), 0.001);
		assertEquals(GASOLINE_10GS_LPH / 60 * 100, fm.getInstantLper100km(), 0.001);
		assertEquals(GASOLINE_10GS_LPH / 60 * 100, fm.getAverageLper100km(), 0.001);
		// 39 intervals of 0.5 s at 60 km/h
		assertEquals(0.325, fm.getTripDistanceKm(), 1e-6);
		assertEquals(GASOLINE_10GS_LPH * 19.5 / 3600, fm.getTripFuelL(), 1e-6);
		assertEquals(FuelMetrics.AirSource.MAF, fm.getAirSource());
		assertTrue(!fm.isLambdaAssumed(), "lambda was measured");
	}

	@Test
	void coastingInFuelCutUsesNoFuel()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(fm, 10, 70, 7.0, 1.6);

		assertTrue(fm.isFuelCut(), "fuel cut expected");
		assertEquals(0.0, fm.getFuelRateLph(), 1e-9);
		assertEquals(0.0, fm.getInstantLper100km(), 1e-9);
	}

	@Test
	void richMixtureUsesMoreFuel()
	{
		FuelMetrics normal = new FuelMetrics(0, 1.8, 0.8, 1.0);
		FuelMetrics rich = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(normal, 5, 60, 10.0, 1.0);
		drive(rich, 5, 60, 10.0, 0.88);

		assertEquals(1.0 / 0.88, rich.getFuelRateLph() / normal.getFuelRateLph(), 1e-9);
	}

	@Test
	void assumesStoichiometricMixtureWithoutLambda()
	{
		FuelMetrics unknown = new FuelMetrics(0, 1.8, 0.8, 1.0);
		FuelMetrics known = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(unknown, 5, 60, 10.0, NAN);
		drive(known, 5, 60, 10.0, 1.0);

		assertTrue(unknown.isLambdaAssumed(), "assumption must be reported");
		assertEquals(known.getFuelRateLph(), unknown.getFuelRateLph(), 1e-9);
	}

	@Test
	void estimatesAirFlowFromManifoldPressureWithoutMaf()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		// 60 kPa * 1.8 l * 0.8 * (2000/120) / (287 * 303.15 K) = 16.55 g/s
		assertEquals(16.55, fm.estimateAirFlow(60, 2000, 30), 0.01);

		for (int i = 0; i < 5; i++)
		{
			fm.update(i * 500L, 60, 2000, NAN, 60, 30, 1.0);
		}
		assertEquals(FuelMetrics.AirSource.SPEED_DENSITY, fm.getAirSource());
		assertEquals(fm.estimateAirFlow(60, 2000, 30) / 14.7 / 0.745 * 3.6, fm.getFuelRateLph(), 1e-6);
	}

	@Test
	void noAirFlowMeansNoConsumption()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(fm, 5, 60, NAN, 1.0);

		assertEquals(FuelMetrics.AirSource.NONE, fm.getAirSource());
		assertTrue(Double.isNaN(fm.getFuelRateLph()), "no consumption without air flow");
		assertTrue(Double.isNaN(fm.getAverageLper100km()), "no average without air flow");
	}

	@Test
	void standingStillIsReportedInLitresPerHourOnly()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(fm, 10, 0, 3.0, 1.0);

		assertTrue(fm.getFuelRateLph() > 0.5, "idle fuel flow expected");
		assertTrue(Double.isNaN(fm.getInstantLper100km()), "l/100km is meaningless when standing");
	}

	@Test
	void dataGapIsNotIntegrated()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		fm.update(0, 60, 2000, 10, NAN, NAN, 1.0);
		fm.update(10_000, 60, 2000, 10, NAN, NAN, 1.0);

		assertEquals(0.0, fm.getTripDistanceKm(), 1e-12);
		assertEquals(0.0, fm.getTripFuelL(), 1e-12);
	}

	@Test
	void calibrationScalesTheResult()
	{
		FuelMetrics plain = new FuelMetrics(0, 1.8, 0.8, 1.0);
		FuelMetrics calibrated = new FuelMetrics(0, 1.8, 0.8, 1.1);
		drive(plain, 40, 60, 10.0, 1.0);
		drive(calibrated, 40, 60, 10.0, 1.0);

		assertEquals(1.1, calibrated.getAverageLper100km() / plain.getAverageLper100km(), 1e-9);
	}

	@Test
	void ethanolNeedsMoreVolumeForTheSameAir()
	{
		FuelMetrics gasoline = new FuelMetrics(0, 1.8, 0.8, 1.0);
		FuelMetrics ethanol = new FuelMetrics(100, 1.8, 0.8, 1.0);
		drive(gasoline, 5, 60, 10.0, 1.0);
		drive(ethanol, 5, 60, 10.0, 1.0);

		// 10 / 9.0 / 0.789 * 3.6 = 5.07 l/h
		assertEquals(10.0 / 9.0 / 0.789 * 3.6, ethanol.getFuelRateLph(), 1e-6);
		assertTrue(ethanol.getFuelRateLph() / gasoline.getFuelRateLph() > 1.4, "ethanol uses ~50 % more volume");
	}

	@Test
	void averageIncludesTheFuelBurnedWhileStanding()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		// 60 s at 60 km/h (exactly 1 km), then 60 s idling
		for (int t = 0; t <= 60; t++)
		{
			fm.update(t * 1000L, 60, 2000, 10.0, NAN, NAN, 1.0);
		}
		for (int t = 61; t <= 120; t++)
		{
			fm.update(t * 1000L, 0, 800, 3.0, NAN, NAN, 1.0);
		}
		double driving = GASOLINE_10GS_LPH * 60 / 3600;
		double idling = 3.0 / 14.7 / 0.745 * 3.6 * 60 / 3600;

		assertEquals(1.0, fm.getTripDistanceKm(), 1e-9);
		assertEquals((driving + idling) * 100, fm.getAverageLper100km(), 0.001);
	}

	@Test
	void resetTripClearsStatistics()
	{
		FuelMetrics fm = new FuelMetrics(0, 1.8, 0.8, 1.0);
		drive(fm, 40, 60, 10.0, 1.0);
		fm.resetTrip();

		assertEquals(0.0, fm.getTripDistanceKm(), 1e-12);
		assertEquals(0.0, fm.getTripFuelL(), 1e-12);
		assertTrue(Double.isNaN(fm.getAverageLper100km()), "no average right after reset");
	}
}
