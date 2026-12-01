package com.fr3ts0n.ecu;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** which sensors are shown as valid in the sensor list */
class ValidSensorTest
{
	private static void no(boolean condition)
	{
		assertTrue(!condition);
	}

	private static void no(boolean condition, String message)
	{
		assertTrue(!condition, message);
	}

	@Test
	void textThatIsNotAValueIsNotUsable()
	{
		no(EcuDataItem.isUsableValue(null, null, null));
		no(EcuDataItem.isUsableValue("n/a", null, null));
		no(EcuDataItem.isUsableValue("N/A", null, null));
		no(EcuDataItem.isUsableValue("  ", null, null));
		assertTrue(EcuDataItem.isUsableValue("On", null, null));
	}

	@Test
	void numbersMustBeFiniteAndInsideTheirLimits()
	{
		no(EcuDataItem.isUsableValue(Float.NaN, null, null));
		no(EcuDataItem.isUsableValue(Double.POSITIVE_INFINITY, null, null));
		assertTrue(EcuDataItem.isUsableValue(90, -40, 215));
		assertTrue(EcuDataItem.isUsableValue(215.5, -40, 215), "small rounding tolerance");
		no(EcuDataItem.isUsableValue(400, -40, 215));
		no(EcuDataItem.isUsableValue(-100, -40, 215));
		// no usable limits: only finite is required
		assertTrue(EcuDataItem.isUsableValue(5000, 0, 0));
		assertTrue(EcuDataItem.isUsableValue(5000, null, null));
	}

	@Test
	void sensorIsValidOnlyAfterTheVehicleAnswered()
	{
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
		ElmProt elm = new ElmProt();
		elm.setService(ObdProt.OBD_SVC_DATA);
		EcuDataItem rpm = EcuDataItems.byMnemonic.get("engine_speed");
		rpm.lastUpdate_ms = 0;
		no(rpm.pv.hasValidValue(), "never answered, the start value 0 is only a placeholder");

		// engine speed 1700 rpm
		elm.handleTelegram("410C1A90".toCharArray());
		assertTrue(rpm.lastUpdate_ms > 0, "the answer was not taken");
		assertTrue(rpm.pv.hasValidValue(), "answered with a plausible value");
	}

	@Test
	void sensorWithValueOutsideItsLimitsIsNotValid()
	{
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
		ElmProt elm = new ElmProt();
		elm.setService(ObdProt.OBD_SVC_DATA);
		EcuDataItem rpm = EcuDataItems.byMnemonic.get("engine_speed");
		rpm.lastUpdate_ms = System.currentTimeMillis();
		Object before = rpm.pv.get(EcuDataPv.FID_VALUE);
		try
		{
			rpm.pv.put(EcuDataPv.FID_VALUE, Float.valueOf(99_999_999f));
			no(rpm.pv.hasValidValue(), "far above the physical limit");
			rpm.pv.put(EcuDataPv.FID_VALUE, "n/a");
			no(rpm.pv.hasValidValue(), "failed conversion");
			rpm.pv.put(EcuDataPv.FID_VALUE, Float.valueOf(1700f));
			assertTrue(rpm.pv.hasValidValue());
		}
		finally
		{
			rpm.pv.put(EcuDataPv.FID_VALUE, before);
			rpm.lastUpdate_ms = 0;
		}
	}

	@Test
	void pvWithoutDataItemIsJudgedByItsValue()
	{
		EcuDataPv pv = new EcuDataPv();
		pv.put(EcuDataPv.FID_VALUE, "n/a");
		no(pv.hasValidValue());
		pv.put(EcuDataPv.FID_VALUE, Float.valueOf(12.5f));
		assertTrue(pv.hasValidValue());
	}
}
