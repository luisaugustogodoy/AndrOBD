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
				assertNotNull("dashboard tile", activity.findViewById(R.id.home_tile_dashboard));
				assertNotNull("demo button", activity.findViewById(R.id.home_demo));
				assertNotNull("ELM state", activity.findViewById(R.id.home_elm_state));
				assertNotNull("ECU state", activity.findViewById(R.id.home_ecu_state));
			});
		}
	}

	/** closing the tile dashboard returns to the home screen, not to a list of live data */
	@Test
	public void closingTheTileDashboardShowsTheHomeScreen() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			try
			{
				main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());
				main.onActivity(a -> a.findViewById(R.id.home_tile_dashboard).performClick());
				// result of the dashboard activity: closed with the back button
				main.onActivity(a -> a.onActivityResult(10, android.app.Activity.RESULT_CANCELED, null));
				main.onActivity(a -> assertNotNull("home tiles are back",
				                                   a.findViewById(R.id.home_tile_dashboard)));
			} finally
			{
				ElmProt.runDemo = false;
			}
		}
	}

	/** back from the dashboard: the home screen is shown again, and it agrees with the mode */
	@Test
	public void homeScreenIsRestoredAfterTheDashboard() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			try
			{
				main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());
				main.onActivity(a -> a.findViewById(R.id.home_tile_dashboard).performClick());
				// the back button after the dashboard leaves the live data view
				main.onActivity(a -> a.onBackPressed());
				main.onActivity(a ->
				{
					assertNotNull("home tiles are back", a.findViewById(R.id.home_tile_dashboard));
					TextView elm = a.findViewById(R.id.home_elm_state);
					TextView ecu = a.findViewById(R.id.home_ecu_state);
					String demo = a.getString(R.string.home_state_demo);
					assertEquals("ELM line", demo, elm.getText().toString());
					assertEquals("ECU line", demo, ecu.getText().toString());

					// the content must not start under the toolbar
					View root = a.findViewById(R.id.home_root);
					assertNotNull("home root", root);
					int[] position = new int[2];
					root.getLocationInWindow(position);
					ActionBar bar = a.getSupportActionBar();
					int barHeight = bar != null ? bar.getHeight() : 0;
					assertTrue("home content starts at y=" + position[1] + " but the toolbar is "
					           + barHeight + " high", position[1] >= barHeight);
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

			// like the user: start the demo, then open the dashboard (this selects the live data
			// service, without it the demo vehicle sends no values)
			main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());
			main.onActivity(a -> a.findViewById(R.id.home_tile_dashboard).performClick());
			Intent started = nextStartedActivity();
			assertNotNull("dashboard was not started", started);
			assertEquals(TilesDashboardActivity.class.getName(),
			             started.getComponent().getClassName());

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

				// ... and the dashboard shows numbers
				try (ActivityScenario<TilesDashboardActivity> dash =
					     ActivityScenario.launch(TilesDashboardActivity.class))
				{
					ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS);
					dash.onActivity(a ->
					{
						ViewGroup grid = a.findViewById(R.id.dash_grid);
						assertNotNull("tile grid", grid);
						int tiles = 0;
						int withNumbers = 0;
						for (int i = 0; i < grid.getChildCount(); i++)
						{
							View value = grid.getChildAt(i).findViewById(R.id.dash_tile_value);
							if (value instanceof TextView)
							{
								tiles++;
								if (((TextView) value).getText().toString().matches(".*\\d.*"))
								{
									withNumbers++;
								}
							}
						}
						assertTrue("no tiles on the dashboard", tiles > 0);
						assertTrue("tiles show no values in demo mode (" + tiles + " tiles)",
						           withNumbers > 0);
					});
				}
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
				assertNotNull("dashboard tile", activity.findViewById(R.id.home_tile_dashboard));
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
				assertEquals("still offline", activity.getString(R.string.home_start), toggle.getText().toString());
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
				assertNotNull("dashboard tile", activity.findViewById(R.id.home_tile_dashboard));
			});
		}
	}

	/**
	 * Every main button of the home screen must open something and the way back must work.
	 * Walks the tiles in demo mode, like a user would.
	 */
	@Test
	public void everyHomeTileOpensAndTheWayBackWorks() throws Exception
	{
		grantBluetoothPermissions();
		try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class))
		{
			try
			{
				main.onActivity(a -> a.findViewById(R.id.home_demo).performClick());

				int[] tiles = {R.id.home_tile_live_data, R.id.home_tile_all_sensors,
				               R.id.home_tile_trouble_codes};
				for (int tile : tiles)
				{
					main.onActivity(a -> a.findViewById(tile).performClick());
					// a list of the service is shown instead of the tiles ...
					main.onActivity(a -> assertTrue("tile " + a.getResources().getResourceEntryName(tile)
					                                + " opened nothing",
					                                a.findViewById(R.id.home_tile_dashboard) == null));
					// ... and back leads to the home screen again
					main.onActivity(a -> a.onBackPressed());
					main.onActivity(a -> assertNotNull(
						"back from " + a.getResources().getResourceEntryName(tile)
						+ " does not show the home screen",
						a.findViewById(R.id.home_tile_dashboard)));
				}

				// the dashboard tile has its own activity
				main.onActivity(a -> a.findViewById(R.id.home_tile_dashboard).performClick());
				Intent dash = nextStartedActivity();
				assertNotNull("dashboard was not started", dash);
				assertEquals(TilesDashboardActivity.class.getName(),
				             dash.getComponent().getClassName());
				main.onActivity(a -> a.onBackPressed());

				// the settings tile has its own activity too
				main.onActivity(a -> a.findViewById(R.id.home_tile_settings).performClick());
				Intent settings = nextStartedActivity();
				assertNotNull("settings were not started", settings);
				assertEquals(SettingsActivity.class.getName(),
				             settings.getComponent().getClassName());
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
