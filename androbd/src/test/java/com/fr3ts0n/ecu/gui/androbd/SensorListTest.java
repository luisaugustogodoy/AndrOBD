package com.fr3ts0n.ecu.gui.androbd;

import android.app.Application;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.pvs.PvList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.test.core.app.ApplicationProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The list of the live data shows only the sensors which delivered a valid value, unless the
 * user asks for all of them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SensorListTest
{
	private Application app;
	private SharedPreferences prefs;
	private EcuDataItem rpm;
	private EcuDataItem coolant;
	private PvList list;

	@Before
	public void setUp()
	{
		app = ApplicationProvider.getApplicationContext();
		prefs = PreferenceManager.getDefaultSharedPreferences(app);
		prefs.edit().clear().commit();
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
		rpm = EcuDataItems.byMnemonic.get("engine_speed");
		coolant = EcuDataItems.byMnemonic.get("engine_coolant_temperature");
		assertTrue("test needs both sensors", rpm != null && coolant != null);
		rpm.lastUpdate_ms = 0;
		coolant.lastUpdate_ms = 0;
		rpm.pv.put(EcuDataPv.FID_VALUE, Float.valueOf(0f));
		coolant.pv.put(EcuDataPv.FID_VALUE, Float.valueOf(0f));
		list = new PvList();
		list.put("rpm", rpm.pv);
		list.put("coolant", coolant.pv);
	}

	@After
	public void tearDown()
	{
		if (rpm != null) rpm.lastUpdate_ms = 0;
		if (coolant != null) coolant.lastUpdate_ms = 0;
		new ElmProt().reset();
		prefs.edit().clear().commit();
	}

	private void answer(EcuDataItem item, float value)
	{
		item.lastUpdate_ms = System.currentTimeMillis();
		item.pv.put(EcuDataPv.FID_VALUE, Float.valueOf(value));
	}

	@Test
	public void sensorsWithoutAnswerAreNotListed()
	{
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertEquals("nothing answered yet", 0, adapter.getCount());
		assertTrue(adapter.isValidOnlyMode());
	}

	@Test
	public void sensorAppearsAfterItsFirstValidValue()
	{
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertFalse("nothing changed yet", adapter.refreshShownSensors());

		answer(rpm, 1700f);
		assertTrue("the list changed", adapter.refreshShownSensors());
		assertEquals(1, adapter.getCount());
		assertTrue(adapter.getItem(0) == rpm.pv);

		// second call without a change must not rebuild the list again
		assertFalse(adapter.refreshShownSensors());

		answer(coolant, 90f);
		assertTrue(adapter.refreshShownSensors());
		assertEquals(2, adapter.getCount());
	}

	@Test
	public void valueOutsideTheLimitsIsNotListed()
	{
		answer(rpm, 99_999_999f);
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertEquals(0, adapter.getCount());
	}

	@Test
	public void showAllListsEverySensor()
	{
		prefs.edit().putBoolean(ObdItemAdapter.KEY_SHOW_ALL_SENSORS, true).commit();
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertEquals(2, adapter.getCount());
		assertFalse(adapter.isValidOnlyMode());
		assertFalse("nothing to refresh when all are shown", adapter.refreshShownSensors());
	}

	@Test
	public void switchingBackAndForthFollowsThePreference()
	{
		answer(rpm, 1700f);
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertEquals(1, adapter.getCount());

		prefs.edit().putBoolean(ObdItemAdapter.KEY_SHOW_ALL_SENSORS, true).commit();
		adapter.setPvList(list);
		assertEquals(2, adapter.getCount());

		prefs.edit().putBoolean(ObdItemAdapter.KEY_SHOW_ALL_SENSORS, false).commit();
		adapter.setPvList(list);
		assertEquals(1, adapter.getCount());
	}

	@Test
	public void otherListsAreNotFiltered()
	{
		// trouble codes, vehicle info: everything which is there is shown
		PvList codes = new PvList();
		codes.put("a", new EcuDataPv());
		ObdItemAdapter adapter = new DfcItemAdapter(app, R.layout.obd_item, codes);
		assertFalse(adapter.isValidOnlyMode());
		assertEquals(1, adapter.getCount());
	}

	@Test
	public void selectionOfSensorsIsNotUndoneByTheRefresh()
	{
		answer(rpm, 1700f);
		answer(coolant, 90f);
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertEquals(2, adapter.getCount());
		adapter.filterPositions(new int[]{0});
		assertEquals(1, adapter.getCount());
		assertFalse("the user's selection stays", adapter.refreshShownSensors());
		assertEquals(1, adapter.getCount());
	}

	@Test
	public void sensorStaysListedWhenItsValueIsOutOfRangeForAMoment()
	{
		answer(rpm, 1700f);
		ObdItemAdapter adapter = new ObdItemAdapter(app, R.layout.obd_item, list);
		assertEquals(1, adapter.getCount());
		// a short spike out of the limits must not make the row disappear (and the list churn)
		answer(rpm, 99_999_999f);
		assertFalse("no rebuild for a spike", adapter.refreshShownSensors());
		assertEquals(1, adapter.getCount());
	}
}
