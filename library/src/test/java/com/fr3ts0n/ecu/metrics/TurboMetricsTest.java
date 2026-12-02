package com.fr3ts0n.ecu.metrics;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Values of a turbo engine with direct injection (VW 2.0 TSI): boost from manifold and
 * barometric pressure, fuel rail pressure, fuel trims, timing.
 */
class TurboMetricsTest
{
	private static final String[] MNEMONICS =
		{"intake_manifold_pressure", "barometric_pressure", "fuel_pressure_wr", "fuel_pressure_abs",
		 "fuel_pressure_rel", "fuel_trim_short_b1", "fuel_trim_long_b1",
		 "ignition_timing_advance_cyl1"};

	private static ElmProt newProtocol()
	{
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

	private static VehicleMetrics poll()
	{
		VehicleMetrics m = new VehicleMetrics(new FuelMetrics(0, 2.0, 0.8, 1.0),
		                                      new BatteryMonitor(12.0, 13.0, 0.0));
		m.poll(System.currentTimeMillis());
		return m;
	}

	@Test
	void boostIsManifoldMinusBarometricPressure()
	{
		ElmProt elm = newProtocol();
		elm.handleTelegram("410BC8".toCharArray());   // MAP 200 kPa
		elm.handleTelegram("413360".toCharArray());   // baro 96 kPa (in the mountains)
		VehicleMetrics m = poll();
		assertEquals(1.04, m.getBoostBar(), 0.001);
		assertTrue(m.isBoostReferencedToBaro());
		elm.reset();
	}

	@Test
	void boostWithoutBarometerUsesStandardAtmosphere()
	{
		ElmProt elm = newProtocol();
		elm.handleTelegram("410B32".toCharArray());   // MAP 50 kPa: vacuum
		VehicleMetrics m = poll();
		assertEquals((50 - 101.325) / 100, m.getBoostBar(), 0.001);
		assertFalse(m.isBoostReferencedToBaro());
		elm.reset();
	}

	@Test
	void noBoostWithoutManifoldPressure()
	{
		newProtocol();
		assertTrue(Double.isNaN(poll().getBoostBar()));
		assertTrue(Double.isNaN(VehicleMetrics.boostBar(Double.NaN, 100)));
	}

	@Test
	void directInjectionRailPressureTrimsAndTiming()
	{
		ElmProt elm = newProtocol();
		elm.handleTelegram("41230384".toCharArray());   // 900 * 10 kPa = 90 bar
		elm.handleTelegram("410683".toCharArray());     // (131 - 128) * 100 / 128 = 2.34 %
		elm.handleTelegram("41077A".toCharArray());     // (122 - 128) * 100 / 128 = -4.69 %
		elm.handleTelegram("410E94".toCharArray());     // 148 / 2 - 64 = 10 deg
		VehicleMetrics m = poll();
		assertEquals(90.0, m.getRailBar(), 0.01);
		assertEquals(2.34, m.getStftPct(), 0.01);
		assertEquals(-4.69, m.getLtftPct(), 0.01);
		assertEquals(10.0, m.getTimingDeg(), 0.01);
		elm.reset();
	}
}
