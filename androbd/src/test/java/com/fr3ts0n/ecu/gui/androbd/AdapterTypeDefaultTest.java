package com.fr3ts0n.ecu.gui.androbd;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.test.core.app.ApplicationProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The adapter type had DEMO as default value: opening the settings saved it and "Start" ran the
 * demo instead of connecting to the adapter.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AdapterTypeDefaultTest
{
	private static final String DEMO = String.valueOf(CommService.MEDIUM.DEMO.ordinal());
	private static final String BLUETOOTH = String.valueOf(CommService.MEDIUM.BLUETOOTH.ordinal());

	private SharedPreferences prefs;

	@Before
	public void setUp()
	{
		prefs = PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext());
		prefs.edit().clear().commit();
	}

	@Test
	public void savedDemoDefaultBecomesBluetoothOnce()
	{
		prefs.edit().putString(SettingsActivity.KEY_COMM_MEDIUM, DEMO).commit();
		MainActivity.repairAdapterTypeDefault(prefs);
		assertEquals(BLUETOOTH, prefs.getString(SettingsActivity.KEY_COMM_MEDIUM, null));

		// chosen by the user afterwards: stays
		prefs.edit().putString(SettingsActivity.KEY_COMM_MEDIUM, DEMO).commit();
		MainActivity.repairAdapterTypeDefault(prefs);
		assertEquals(DEMO, prefs.getString(SettingsActivity.KEY_COMM_MEDIUM, null));
	}

	@Test
	public void otherAdapterTypesAreKept()
	{
		String usb = String.valueOf(CommService.MEDIUM.USB.ordinal());
		prefs.edit().putString(SettingsActivity.KEY_COMM_MEDIUM, usb).commit();
		MainActivity.repairAdapterTypeDefault(prefs);
		assertEquals(usb, prefs.getString(SettingsActivity.KEY_COMM_MEDIUM, null));
	}

	@Test
	public void nothingSavedStaysNothing()
	{
		MainActivity.repairAdapterTypeDefault(prefs);
		assertNull(prefs.getString(SettingsActivity.KEY_COMM_MEDIUM, null));
	}
}
