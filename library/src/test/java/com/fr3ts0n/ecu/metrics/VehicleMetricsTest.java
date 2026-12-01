package com.fr3ts0n.ecu.metrics;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Feeds real OBD response telegrams through the protocol and checks what the dashboard sees,
 * i.e. the whole chain telegram -> PID conversion -> metrics.
 */
class VehicleMetricsTest
{
	private static final String[] MNEMONICS =
		{"engine_speed", "vehicle_speed", "engine_load_calculated", "throttle_position_abs",
		 "intake_manifold_pressure", "mass_airflow", "intake_air_temperature",
		 "engine_coolant_temperature", "o2_wr_lambda_b1s1", "o2_wr_lambda_s1",
		 "equiv_ratio_commanded", "ecu_voltage"};

	private static VehicleMetrics newMetrics()
	{
		return new VehicleMetrics(new FuelMetrics(0, 1.8, 0.8, 1.0),
		                          new BatteryMonitor(12.0, 13.0, 0.0));
	}

	/** protocol with all dashboard items marked as never received */
	private static ElmProt newProtocol()
	{
		// the unit system is global state which other tests leave behind (e.g. imperial)
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
		ElmProt elm = new ElmProt();
		elm.setService(ObdProt.OBD_SVC_DATA);
		for (String mnemonic : MNEMONICS)
		{
			EcuDataItem item = EcuDataItems.byMnemonic.get(mnemonic);
			assertTrue(item != null, "data item missing: " + mnemonic);
			item.lastUpdate_ms = 0;
		}
		return elm;
	}

	@Test
	void unsupportedPidsAreUnknownNotZero()
	{
		newProtocol();
		VehicleMetrics m = newMetrics();
		m.poll(System.currentTimeMillis());

		assertTrue(Double.isNaN(m.getMafGs()), "MAF was never received");
		assertTrue(Double.isNaN(m.getVoltage()), "voltage was never received");
		assertTrue(Double.isNaN(m.getLambda()), "lambda was never received");
		assertTrue(Double.isNaN(m.getFuel().getFuelRateLph()), "no consumption without air flow");
	}

	@Test
	void valuesArriveInMetricUnits()
	{
		ElmProt elm = newProtocol();
		elm.handleTelegram("410C1F40".toCharArray());       // 2000 rpm
		elm.handleTelegram("410D3C".toCharArray());         // 60 km/h
		elm.handleTelegram("41057F".toCharArray());         // 87 deg C
		elm.handleTelegram("41100400".toCharArray());       // 10.24 g/s
		elm.handleTelegram("41423700".toCharArray());       // 14.08 V
		elm.handleTelegram("412480008000".toCharArray());   // lambda 1.0

		VehicleMetrics m = newMetrics();
		m.poll(System.currentTimeMillis());

		assertEquals(2000.0, m.getRpm(), 0.01);
		assertEquals(60.0, m.getSpeedKmh(), 0.01);
		assertEquals(87.0, m.getCoolantC(), 0.01);
		assertEquals(10.24, m.getMafGs(), 0.001);
		assertEquals(14.08, m.getVoltage(), 0.001);
		assertEquals(1.0, m.getLambda(), 0.001);
		assertEquals(14.7, m.getAirFuelRatio(), 0.01);
	}

	@Test
	void lambdaFallsBackToCommandedEquivalenceRatio()
	{
		ElmProt elm = newProtocol();
		// 125 % equivalence ratio (0xA000 / 32768) = lambda 0.8 (rich)
		elm.handleTelegram("4144A000".toCharArray());

		VehicleMetrics m = newMetrics();
		m.poll(System.currentTimeMillis());

		assertEquals(0.8, m.getLambda(), 0.001);
	}

	@Test
	void outdatedValuesAreDropped()
	{
		ElmProt elm = newProtocol();
		elm.handleTelegram("410C1F40".toCharArray());

		VehicleMetrics m = newMetrics();
		long now = System.currentTimeMillis();
		m.poll(now);
		assertEquals(2000.0, m.getRpm(), 0.01);

		m.poll(now + VehicleMetrics.STALE_MS + 1000);
		assertTrue(Double.isNaN(m.getRpm()), "adapter stopped answering -> value must not stay on screen");
	}

	/** a user who selected imperial units in the settings must still get correct dashboard values */
	@Test
	void imperialSettingStillGivesMetricValues()
	{
		ElmProt elm = newProtocol();
		try
		{
			EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_IMPERIAL;
			elm.handleTelegram("410D3C".toCharArray());         // 60 km/h
			elm.handleTelegram("41057F".toCharArray());         // 87 deg C
			elm.handleTelegram("41100400".toCharArray());       // 10.24 g/s

			VehicleMetrics m = newMetrics();
			m.poll(System.currentTimeMillis());

			// the imperial values are rounded, so allow a little tolerance
			assertEquals(60.0, m.getSpeedKmh(), 0.05);
			assertEquals(87.0, m.getCoolantC(), 0.1);
			assertEquals(10.24, m.getMafGs(), 0.05);
		}
		finally
		{
			EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
		}
	}

	@Test
	void imperialUnitsAreConvertedBack()
	{
		assertEquals(96.56, VehicleMetrics.toMetric(60, "mph"), 0.01);
		assertEquals(100.0, VehicleMetrics.toMetric(212, "°F"), 0.001);
		assertEquals(7.5599, VehicleMetrics.toMetric(1, "lb/min"), 0.001);
		assertEquals(101.325, VehicleMetrics.toMetric(29.92, "inHg"), 0.05);
		assertEquals(42.0, VehicleMetrics.toMetric(42, "kPa"), 1e-12);
	}

	@Test
	void dashboardPidsAreAllKnownToTheProtocol()
	{
		newProtocol();
		for (int pid : VehicleMetrics.REQUIRED_PIDS)
		{
			boolean found = false;
			for (EcuDataItem item : EcuDataItems.byMnemonic.values())
			{
				if (item.pid == pid)
				{
					found = true;
					break;
				}
			}
			assertTrue(found, String.format("PID %02X is not defined in pids.csv", pid));
		}
	}
}
