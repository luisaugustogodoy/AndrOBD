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

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Application;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowLooper;

import androidx.appcompat.app.ActionBar;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Starts the real app (real layouts, real activities) on the JVM and walks the first steps a
 * user does. It catches crashes on start and layout/resource mistakes before an APK is built.
 * It can not replace a test with the real adapter and car.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LaunchSmokeTest
{
	/**
	 * Intent of the activity started last. Reflection on purpose: calling Shadows.shadowOf() for
	 * the application does not compile against the API 37 android.jar (missing FingerprintManager).
	 */
	private static Intent nextStartedActivity() throws Exception
	{
		Application app = ApplicationProvider.getApplicationContext();
		Object shadow = Shadow.extract(app);
		return (Intent) shadow.getClass().getMethod("getNextStartedActivity").invoke(shadow);
	}

	/**
	 * Grant the Bluetooth permissions the user gives on the first start, for the tests which are
	 * about something else than the permission dialogs (see the tests at the end for those).
	 */
	private static void grantBluetoothPermissions() throws Exception
	{
		Application app = ApplicationProvider.getApplicationContext();
		Object shadow = Shadow.extract(app);
		shadow.getClass().getMethod("grantPermissions", String[].class).invoke(
			shadow,
			(Object) new String[]{"android.permission.BLUETOOTH_SCAN",
			                      "android.permission.BLUETOOTH_CONNECT",
			                      "android.permission.ACCESS_FINE_LOCATION"});
	}

	/** the app must open on the home screen without crashing */
	@Test
	public void appStartsOnTheHomeScreen() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class))
		{
			scenario.onActivity(activity ->
			{
				assertNotNull("panel", activity.findViewById(R.id.nav_panel));
				assertNotNull("demo button", activity.findViewById(R.id.home_demo));
				assertNotNull("ELM state", activity.findViewById(R.id.home_elm_state));
				assertNotNull("ECU state", activity.findViewById(R.id.home_ecu_state));
			});
		}
	}

	/** the panel shows the vehicle of the settings: title and the boost gauge of the Tiguan */
	@Test
	public void panelShowsTheVehicleOfTheSettings() throws Exception
	{
		grantBluetoothPermissions();
		android.content.SharedPreferences prefs = android.preference.PreferenceManager
			.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext());
		prefs.edit().putString(VehicleProfile.KEY_PROFILE, "tiguan_ccta").commit();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			main.onActivity(a ->
			{
				TextView title = a.findViewById(R.id.panel_title);
				assertEquals(a.getString(R.string.profile_tiguan_title), title.getText().toString());
				ArcGaugeView third = a.findViewById(R.id.panel_gauge_3);
				assertEquals(a.getString(R.string.panel_boost), third.getContentDescription().toString());
				ActionBar bar = a.getSupportActionBar();
				assertTrue("the panel has its own title, no toolbar", bar == null || !bar.isShowing());
			});
		} finally
		{
			prefs.edit().remove(VehicleProfile.KEY_PROFILE).commit();
		}
	}

	/** back from the engine list: the panel is shown again, and it agrees with the mode */
	@Test
	public void panelIsRestoredAfterTheEngineList() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			try
			{
				main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());
				main.onActivity(a -> a.findViewById(R.id.nav_engine).performClick());
				main.onActivity(a ->
				{
					ActionBar bar = a.getSupportActionBar();
					assertTrue("the lists have the toolbar", bar != null && bar.isShowing());
				});
				main.onActivity(a -> a.onBackPressed());
				main.onActivity(a ->
				{
					assertNotNull("panel is back", a.findViewById(R.id.nav_panel));
					TextView elm = a.findViewById(R.id.home_elm_state);
					TextView ecu = a.findViewById(R.id.home_ecu_state);
					String demo = a.getString(R.string.home_state_demo);
					assertEquals("ELM line", demo, elm.getText().toString());
					assertTrue("ECU line", ecu.getText().toString().contains(demo));
					ActionBar bar = a.getSupportActionBar();
					assertTrue("no toolbar on the panel", bar == null || !bar.isShowing());
				});
			}
			finally
			{
				ElmProt.runDemo = false;
			}
		}
	}

	/** DEMO mode must feed the dashboard with values */
	@Test
	public void demoModeFeedsTheDashboard() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			// the data items exist once the app has started
			EcuDataItem rpm = EcuDataItems.byMnemonic.get("engine_speed");
			assertNotNull("engine_speed item", rpm);
			rpm.lastUpdate_ms = 0;

			// like the user: start the demo; the panel selects the live data by itself
			main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());

			try
			{
				// the demo vehicle runs in its own thread in real time
				long end = System.currentTimeMillis() + 60_000;
				while (rpm.lastUpdate_ms == 0 && System.currentTimeMillis() < end)
				{
					Thread.sleep(250);
					ShadowLooper.idleMainLooper();
				}
				assertTrue("the demo vehicle delivered no engine speed within 60 s (elm status="
				           + CommService.elm.getStatus() + ", runDemo=" + ElmProt.runDemo
				           + ", PIDs known=" + ObdProt.PidPvs.size() + ")",
				           rpm.lastUpdate_ms > 0);

				// ... and the panel shows numbers
				end = System.currentTimeMillis() + 10_000;
				final boolean[] shown = {false};
				while (!shown[0] && System.currentTimeMillis() < end)
				{
					Thread.sleep(250);
					ShadowLooper.idleMainLooper();
					main.onActivity(a ->
					{
						ArcGaugeView gauge = a.findViewById(R.id.panel_gauge_1);
						ViewGroup tiles = a.findViewById(R.id.panel_tiles);
						boolean tileNumbers = false;
						for (int r = 0; r < tiles.getChildCount(); r++)
						{
							ViewGroup row = (ViewGroup) tiles.getChildAt(r);
							for (int i = 0; i < row.getChildCount(); i++)
							{
								TextView value = row.getChildAt(i).findViewById(R.id.panel_tile_value);
								tileNumbers |= value.getText().toString().matches(".*\\d.*");
							}
						}
						shown[0] = gauge.getValueString().matches(".*\\d.*") && tileNumbers;
					});
				}
				assertTrue("the panel shows no values in demo mode", shown[0]);

				// charts of the main values of the panel
				while (nextStartedActivity() != null)
				{
					// forget what was started before
				}
				final String[] diagnosis = {""};
				main.onActivity(a ->
				{
					a.findViewById(R.id.nav_charts).performClick();
					diagnosis[0] = a.chartDiagnosis;
				});
				Intent chart = nextStartedActivity();
				assertNotNull("the charts were not opened: " + diagnosis[0], chart);
				assertEquals(ChartActivity.class.getName(), chart.getComponent().getClassName());
				assertTrue("no values for the chart",
				           chart.getIntArrayExtra(ChartActivity.POSITIONS).length > 0);
			}
			finally
			{
				// stop the demo thread
				ElmProt.runDemo = false;
			}
		}
	}

	/**
	 * First start on a phone: no Bluetooth permission yet. The app must show the home screen and
	 * ask for the permissions ONCE. It looped endlessly before (the system answers a second,
	 * overlapping permission request with an empty result, and the app asked again), which froze
	 * the start until Android killed the app.
	 */
	@Test
	public void appStartsWithoutBluetoothPermissionsAndDoesNotLoop() throws Exception
	{
		try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class))
		{
			scenario.onActivity(activity ->
			{
				assertNotNull("panel", activity.findViewById(R.id.nav_panel));
				assertNotNull("ELM state", activity.findViewById(R.id.home_elm_state));
			});
		}
	}

	/**
	 * Start without the Bluetooth permission must ask for it, not open the device list: Android
	 * stopped the app there with a SecurityException (found by the emulator walk).
	 */
	@Test
	public void startWithoutBluetoothPermissionAsksInsteadOfCrashing() throws Exception
	{
		try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class))
		{
			scenario.onActivity(activity ->
			{
				// the user denied the question of the first start
				activity.onRequestPermissionsResult(8,
					new String[]{android.Manifest.permission.BLUETOOTH_SCAN,
					             android.Manifest.permission.BLUETOOTH_CONNECT},
					new int[]{android.content.pm.PackageManager.PERMISSION_DENIED,
					          android.content.pm.PackageManager.PERMISSION_DENIED});
			});
			while (nextStartedActivity() != null)
			{
				// forget what was started before
			}
			scenario.onActivity(activity -> activity.findViewById(R.id.home_connection_toggle).performClick());
			Intent started;
			while ((started = nextStartedActivity()) != null)
			{
				String target = started.getComponent() != null ? started.getComponent().getClassName() : "";
				assertTrue("device list opened without permission",
				           !target.endsWith("BtDeviceListActivity") && !target.endsWith("BleDeviceListActivity"));
			}
			scenario.onActivity(activity ->
			{
				TextView toggle = activity.findViewById(R.id.home_connection_toggle);
				assertEquals("still offline", activity.getString(R.string.home_connect), toggle.getText().toString());
			});
		}
	}

	/**
	 * A cancelled permission request (empty result, e.g. interrupted by another request) is no
	 * answer: the app must neither crash nor ask again from there.
	 */
	@Test
	public void cancelledPermissionRequestIsIgnored() throws Exception
	{
		try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class))
		{
			scenario.onActivity(activity ->
			{
				// request code 8 = Bluetooth permissions
				activity.onRequestPermissionsResult(8, new String[0], new int[0]);
				assertNotNull("panel", activity.findViewById(R.id.nav_panel));
			});
		}
	}

	/**
	 * Every button of the navigation must open something and the way back must work.
	 * Walks the navigation in demo mode, like a user would.
	 */
	@Test
	public void everyNavigationButtonOpensAndTheWayBackWorks() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			try
			{
				main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());

				int[] buttons = {R.id.nav_engine, R.id.nav_misfire, R.id.nav_diagnosis};
				for (int button : buttons)
				{
					main.onActivity(a -> a.findViewById(button).performClick());
					// a list is shown instead of the panel ...
					main.onActivity(a -> assertTrue("button " + a.getResources().getResourceEntryName(button)
					                                + " opened nothing",
					                                a.findViewById(R.id.nav_panel) == null));
					// ... and back leads to the panel again
					main.onActivity(a -> a.onBackPressed());
					main.onActivity(a -> assertNotNull(
						"back from " + a.getResources().getResourceEntryName(button)
						+ " does not show the panel",
						a.findViewById(R.id.nav_panel)));
				}

				// the settings have their own activity
				while (nextStartedActivity() != null)
				{
					// forget what was started before
				}
				main.onActivity(a -> a.findViewById(R.id.nav_settings).performClick());
				Intent settings = nextStartedActivity();
				assertNotNull("settings were not started", settings);
				assertEquals(SettingsActivity.class.getName(),
				             settings.getComponent().getClassName());

				// the sensor check answers (here: not connected to a real vehicle yet)
				main.onActivity(a -> a.findViewById(R.id.panel_status_line).performClick());
			}
			finally
			{
				ElmProt.runDemo = false;
			}
		}
	}

	/** the settings can be left with the back button and with the arrow of the action bar */
	@Test
	public void settingsCanBeLeft() throws Exception
	{
		try (ActivityScenario<SettingsActivity> settings =
			     ActivityScenario.launch(SettingsActivity.class))
		{
			settings.onActivity(a ->
			{
				a.getOnBackPressedDispatcher().onBackPressed();
				assertTrue("back button does not leave the settings", a.isFinishing());
			});
		}
		try (ActivityScenario<SettingsActivity> settings =
			     ActivityScenario.launch(SettingsActivity.class))
		{
			settings.onActivity(a ->
			{
				assertNotNull("settings have no action bar", a.getSupportActionBar());
				assertTrue("no back arrow in the settings",
				           (a.getSupportActionBar().getDisplayOptions()
				            & ActionBar.DISPLAY_HOME_AS_UP) != 0);
				assertTrue("back arrow was not handled", a.onSupportNavigateUp());
				assertTrue("back arrow does not leave the settings", a.isFinishing());
			});
		}
	}
}
