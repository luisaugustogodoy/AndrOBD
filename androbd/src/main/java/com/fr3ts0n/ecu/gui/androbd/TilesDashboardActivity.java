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

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.fr3ts0n.ecu.metrics.BatteryMonitor;
import com.fr3ts0n.ecu.metrics.FuelMetrics;
import com.fr3ts0n.ecu.metrics.VehicleMetrics;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dashboard with value tiles: the user picks which values are shown (consumption, A/F ratio,
 * coolant temperature, battery voltage with alert, ...).
 *
 * While the dashboard is open the protocol polls only the PIDs it needs, which makes the values
 * refresh several times faster than in the full sensor list. The same code path serves the
 * real car and the demo mode.
 */
public class TilesDashboardActivity extends AppCompatActivity
{
	/** preference: comma separated ids of the tiles to show */
	static final String KEY_TILES = "dashboard_tiles";
	static final String KEY_ETHANOL = "dash_ethanol_percent";
	static final String KEY_CALIBRATION = "dash_calibration_percent";
	static final String KEY_DISPLACEMENT = "dash_displacement_l";
	static final String KEY_VE = "dash_volumetric_efficiency";
	static final String KEY_BATT_RESTING = "dash_batt_low_resting";
	static final String KEY_BATT_CHARGING = "dash_batt_low_charging";
	static final String KEY_BATT_OFFSET = "dash_batt_offset";

	/** refresh period of the tiles [ms] */
	private static final long REFRESH_MS = 500;
	private static final String NO_VALUE = "--";

	/** the values which can be shown as tile */
	enum Metric
	{
		INSTANT_CONSUMPTION("instant_consumption", R.string.dash_instant_consumption, true),
		AVG_CONSUMPTION("avg_consumption", R.string.dash_avg_consumption, true),
		AIR_FUEL_RATIO("air_fuel_ratio", R.string.dash_air_fuel_ratio, true),
		COOLANT("coolant", R.string.dash_coolant, true),
		BATTERY("battery", R.string.dash_battery, true),
		RPM("rpm", R.string.dash_rpm, true),
		SPEED("speed", R.string.dash_speed, true),
		FUEL_RATE("fuel_rate", R.string.dash_fuel_rate, false),
		LAMBDA("lambda", R.string.dash_lambda, false),
		ENGINE_LOAD("engine_load", R.string.dash_load, false),
		THROTTLE("throttle", R.string.dash_throttle, false),
		MAP("map", R.string.dash_map, false),
		MAF("maf", R.string.dash_maf, false),
		INTAKE_TEMP("intake_temp", R.string.dash_iat, false),
		TRIP_DISTANCE("trip_distance", R.string.dash_trip_distance, false),
		TRIP_FUEL("trip_fuel", R.string.dash_trip_fuel, false);

		final String id;
		final int labelRes;
		final boolean defaultOn;

		Metric(String id, int labelRes, boolean defaultOn)
		{
			this.id = id;
			this.labelRes = labelRes;
			this.defaultOn = defaultOn;
		}
	}

	/** what a tile shows */
	private static class Reading
	{
		final String value;
		final String unit;
		final String sub;
		final boolean alert;

		Reading(String value, String unit, String sub, boolean alert)
		{
			this.value = value;
			this.unit = unit;
			this.sub = sub;
			this.alert = alert;
		}
	}

	/** views of one tile */
	private static class TileViews
	{
		View tile;
		TextView label;
		TextView value;
		TextView unit;
		TextView sub;
		boolean alertShown = false;
	}

	/*
	 * The calculation state is kept statically: the trip statistics must survive screen rotation
	 * and leaving / re-entering the dashboard.
	 */
	private static VehicleMetrics metrics;
	private static FuelMetrics fuelEngine;
	private static String fuelConfig = "";
	private static String batteryConfig = "";

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Map<Metric, TileViews> tiles = new EnumMap<>(Metric.class);
	private List<Metric> selected = new ArrayList<>();
	private LinearLayout grid;
	private TextView banner;
	private SharedPreferences prefs;
	/** number of supported PIDs the polling was limited for (-1 = not limited yet) */
	private int limitedForPidCount = -1;

	private final Runnable refreshTask = new Runnable()
	{
		@Override
		public void run()
		{
			refresh();
			handler.postDelayed(this, REFRESH_MS);
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		setContentView(R.layout.dashboard_tiles);
		if (getSupportActionBar() != null)
		{
			getSupportActionBar().setDisplayHomeAsUpEnabled(true);
		}
		// a dashboard is looked at while driving -> do not let the screen go off
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

		prefs = PreferenceManager.getDefaultSharedPreferences(this);
		grid = findViewById(R.id.dash_grid);
		banner = findViewById(R.id.dash_banner);

		findViewById(R.id.dash_choose).setOnClickListener(v -> chooseValues());
		findViewById(R.id.dash_reset_trip).setOnClickListener(v ->
		{
			fuelEngine.resetTrip();
			Toast.makeText(this, R.string.dash_trip_reset_done, Toast.LENGTH_SHORT).show();
		});
		findViewById(R.id.dash_settings).setOnClickListener(v ->
			startActivity(new Intent(this, SettingsActivity.class)));
	}

	@Override
	public boolean onSupportNavigateUp()
	{
		finish();
		return true;
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		// settings may have been changed meanwhile
		createMetrics();
		selected = loadSelection();
		buildGrid();
		limitedForPidCount = -1;
		handler.post(refreshTask);
	}

	@Override
	protected void onPause()
	{
		handler.removeCallbacks(refreshTask);
		// the rest of the app polls all PIDs again
		ObdProt.resetFixedPid();
		super.onPause();
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig)
	{
		super.onConfigurationChanged(newConfig);
		buildGrid();
	}

	// ------------------------------------------------------------------ settings

	private double prefDouble(String key, double defaultValue, double min, double max)
	{
		try
		{
			String text = prefs.getString(key, null);
			if (text != null)
			{
				// users with a decimal comma
				double value = Double.parseDouble(text.trim().replace(',', '.'));
				if (value >= min && value <= max)
				{
					return value;
				}
			}
		}
		catch (Exception ex)
		{
			// fall through to default
		}
		return defaultValue;
	}

	/**
	 * (Re-)create the calculations from the settings. The trip statistics are only restarted if a
	 * setting which changes the consumption calculation was modified.
	 */
	private void createMetrics()
	{
		double ethanol = prefDouble(KEY_ETHANOL, 27, 0, 100);
		double displacement = prefDouble(KEY_DISPLACEMENT, 1.8, 0.3, 10);
		double efficiency = prefDouble(KEY_VE, 80, 30, 120) / 100.0;
		double calibration = prefDouble(KEY_CALIBRATION, 100, 50, 200) / 100.0;
		double lowResting = prefDouble(KEY_BATT_RESTING, 12.0, 6, 16);
		double lowCharging = prefDouble(KEY_BATT_CHARGING, 13.0, 6, 16);
		double offset = prefDouble(KEY_BATT_OFFSET, 0.0, -3, 3);

		String newFuelConfig = ethanol + "|" + displacement + "|" + efficiency + "|" + calibration;
		String newBatteryConfig = lowResting + "|" + lowCharging + "|" + offset;

		boolean fuelChanged = fuelEngine == null || !newFuelConfig.equals(fuelConfig);
		boolean batteryChanged = metrics == null || !newBatteryConfig.equals(batteryConfig);
		if (fuelChanged || batteryChanged)
		{
			if (fuelChanged)
			{
				fuelEngine = new FuelMetrics(ethanol, displacement, efficiency, calibration);
				fuelConfig = newFuelConfig;
			}
			metrics = new VehicleMetrics(fuelEngine,
			                             new BatteryMonitor(lowResting, lowCharging, offset));
			batteryConfig = newBatteryConfig;
		}
	}

	private List<Metric> loadSelection()
	{
		List<Metric> result = new ArrayList<>();
		String saved = prefs.getString(KEY_TILES, null);
		if (saved != null && !saved.isEmpty())
		{
			Set<String> ids = new HashSet<>(Arrays.asList(saved.split(",")));
			for (Metric metric : Metric.values())
			{
				if (ids.contains(metric.id))
				{
					result.add(metric);
				}
			}
		}
		if (result.isEmpty())
		{
			for (Metric metric : Metric.values())
			{
				if (metric.defaultOn)
				{
					result.add(metric);
				}
			}
		}
		return result;
	}

	private void saveSelection()
	{
		StringBuilder ids = new StringBuilder();
		for (Metric metric : selected)
		{
			if (ids.length() > 0)
			{
				ids.append(',');
			}
			ids.append(metric.id);
		}
		prefs.edit().putString(KEY_TILES, ids.toString()).apply();
	}

	private void chooseValues()
	{
		final Metric[] all = Metric.values();
		final String[] names = new String[all.length];
		final boolean[] checked = new boolean[all.length];
		for (int i = 0; i < all.length; i++)
		{
			names[i] = getString(all[i].labelRes);
			checked[i] = selected.contains(all[i]);
		}
		new AlertDialog.Builder(this)
			.setTitle(R.string.dash_choose_title)
			.setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
			.setPositiveButton(android.R.string.ok, (dialog, which) ->
			{
				List<Metric> newSelection = new ArrayList<>();
				for (int i = 0; i < all.length; i++)
				{
					if (checked[i])
					{
						newSelection.add(all[i]);
					}
				}
				if (!newSelection.isEmpty())
				{
					selected = newSelection;
					saveSelection();
					buildGrid();
				}
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}

	// ------------------------------------------------------------------ view

	/** (Re-)build the tiles for the current selection and screen orientation */
	private void buildGrid()
	{
		grid.removeAllViews();
		tiles.clear();

		boolean landscape = getResources().getConfiguration().orientation
		                    == Configuration.ORIENTATION_LANDSCAPE;
		int columns = landscape ? 3 : 2;

		LinearLayout row = null;
		int inRow = columns;
		for (Metric metric : selected)
		{
			if (inRow == columns)
			{
				row = newRow();
				inRow = 0;
			}
			View tile = getLayoutInflater().inflate(R.layout.dashboard_tile, row, false);
			TileViews views = new TileViews();
			views.tile = tile;
			views.label = tile.findViewById(R.id.dash_tile_label);
			views.value = tile.findViewById(R.id.dash_tile_value);
			views.unit = tile.findViewById(R.id.dash_tile_unit);
			views.sub = tile.findViewById(R.id.dash_tile_sub);
			views.label.setText(metric.labelRes);
			views.value.setText(NO_VALUE);
			row.addView(tile);
			tiles.put(metric, views);
			inRow++;
		}
		// invisible fillers keep the tiles of the last row at the same width
		while (row != null && inRow < columns)
		{
			View filler = getLayoutInflater().inflate(R.layout.dashboard_tile, row, false);
			filler.setVisibility(View.INVISIBLE);
			row.addView(filler);
			inRow++;
		}
	}

	private LinearLayout newRow()
	{
		LinearLayout row = new LinearLayout(this);
		row.setOrientation(LinearLayout.HORIZONTAL);
		grid.addView(row, new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
		return row;
	}

	// ------------------------------------------------------------------ data

	/**
	 * Limit the polling to the PIDs of the dashboard. This has to be repeated when the list of
	 * PIDs supported by the car becomes known (right after connecting).
	 */
	private void limitPolling()
	{
		int count = ObdProt.PidPvs.size();
		if (count != limitedForPidCount)
		{
			limitedForPidCount = count;
			ObdProt.resetFixedPid();
			Set<Integer> pids = new HashSet<>();
			for (int pid : VehicleMetrics.REQUIRED_PIDS)
			{
				pids.add(pid);
			}
			MainActivity.setFixedPids(pids);
		}
	}

	private void refresh()
	{
		limitPolling();
		metrics.poll(System.currentTimeMillis());

		for (Map.Entry<Metric, TileViews> entry : tiles.entrySet())
		{
			Reading reading = render(entry.getKey());
			TileViews views = entry.getValue();
			views.value.setText(reading.value);
			views.unit.setText(reading.unit);
			views.sub.setText(reading.sub);
			if (reading.alert != views.alertShown)
			{
				views.alertShown = reading.alert;
				views.tile.setBackgroundResource(
					reading.alert ? R.drawable.dash_tile_alert_bg : R.drawable.home_tile_bg);
			}
		}
		updateBanner();
	}

	private void updateBanner()
	{
		BatteryMonitor battery = metrics.getBattery();
		String text = null;
		int color = 0xCCB3261E;
		switch (battery.getAlert())
		{
			case LOW_RESTING:
				text = getString(R.string.dash_battery_alert_resting, battery.getVoltage());
				break;
			case LOW_CHARGING:
				text = getString(R.string.dash_battery_alert_charging, battery.getVoltage());
				break;
			default:
				if (Double.isNaN(metrics.getRpm()) && Double.isNaN(metrics.getSpeedKmh()))
				{
					text = getString(R.string.dash_waiting);
					color = 0xCC616161;
				}
				break;
		}
		if (text == null)
		{
			banner.setVisibility(View.GONE);
		}
		else
		{
			banner.setText(text);
			banner.setBackgroundColor(color);
			banner.setVisibility(View.VISIBLE);
		}
	}

	private static String fmt(double value, String format)
	{
		return Double.isNaN(value) ? NO_VALUE : String.format(Locale.getDefault(), format, value);
	}

	private String noDataIf(double value, String otherwise)
	{
		return Double.isNaN(value) ? getString(R.string.dash_sub_no_data) : otherwise;
	}

	private String airSourceText()
	{
		switch (fuelEngine.getAirSource())
		{
			case MAF:
				return fuelEngine.isLambdaAssumed() ? getString(R.string.dash_sub_lambda_assumed)
				                                    : getString(R.string.dash_sub_maf);
			case SPEED_DENSITY:
				return getString(R.string.dash_sub_map);
			default:
				return getString(R.string.dash_sub_no_data);
		}
	}

	private String lambdaText(double lambda)
	{
		if (Double.isNaN(lambda))
		{
			return getString(R.string.dash_sub_no_data);
		}
		if (fuelEngine.isFuelCut())
		{
			return getString(R.string.dash_sub_fuel_cut);
		}
		if (lambda < 0.97)
		{
			return getString(R.string.dash_sub_rich);
		}
		if (lambda > 1.03)
		{
			return getString(R.string.dash_sub_lean);
		}
		return getString(R.string.dash_sub_stoich);
	}

	/** get the text of a tile from the current values */
	private Reading render(Metric metric)
	{
		VehicleMetrics m = metrics;
		switch (metric)
		{
			case INSTANT_CONSUMPTION:
			{
				double per100 = fuelEngine.getInstantLper100km();
				if (!Double.isNaN(per100))
				{
					return new Reading(fmt(per100, "%.1f"), "L/100km", airSourceText(), false);
				}
				double perHour = fuelEngine.getFuelRateLph();
				return new Reading(fmt(perHour, "%.1f"), "L/h", airSourceText(), false);
			}
			case AVG_CONSUMPTION:
			{
				double avg = fuelEngine.getAverageLper100km();
				String sub = getString(R.string.dash_sub_trip,
				                       fuelEngine.getTripDistanceKm(), fuelEngine.getTripFuelL());
				return new Reading(fmt(avg, "%.1f"), "L/100km", sub, false);
			}
			case FUEL_RATE:
				return new Reading(fmt(fuelEngine.getFuelRateLph(), "%.2f"), "L/h",
				                   airSourceText(), false);
			case AIR_FUEL_RATIO:
			{
				double afr = m.getAirFuelRatio();
				String sub = Double.isNaN(afr) ? getString(R.string.dash_sub_no_data)
				                               : getString(R.string.dash_sub_lambda, m.getLambda());
				return new Reading(fmt(afr, "%.1f"), ": 1", sub, false);
			}
			case LAMBDA:
				return new Reading(fmt(m.getLambda(), "%.3f"), "",
				                   lambdaText(m.getLambda()), false);
			case COOLANT:
				return new Reading(fmt(m.getCoolantC(), "%.0f"), "°C",
				                   noDataIf(m.getCoolantC(), ""), false);
			case BATTERY:
			{
				BatteryMonitor battery = metrics.getBattery();
				double volts = Double.isNaN(m.getVoltage()) ? Double.NaN : battery.getVoltage();
				String sub;
				switch (battery.getState())
				{
					case ENGINE_OFF:
						sub = getString(R.string.dash_sub_engine_off);
						break;
					case CRANKING:
						sub = getString(R.string.dash_sub_cranking);
						break;
					case RUNNING:
						sub = getString(R.string.dash_sub_running);
						break;
					default:
						sub = "";
						break;
				}
				boolean alert = battery.getAlert() != BatteryMonitor.Alert.NONE;
				if (alert)
				{
					sub = getString(R.string.dash_sub_alert);
				}
				return new Reading(fmt(volts, "%.1f"), "V",
				                   Double.isNaN(volts) ? getString(R.string.dash_sub_no_data) : sub,
				                   alert);
			}
			case RPM:
				return new Reading(fmt(m.getRpm(), "%.0f"), "rpm", noDataIf(m.getRpm(), ""), false);
			case SPEED:
				return new Reading(fmt(m.getSpeedKmh(), "%.0f"), "km/h",
				                   noDataIf(m.getSpeedKmh(), ""), false);
			case ENGINE_LOAD:
				return new Reading(fmt(m.getLoadPct(), "%.0f"), "%", noDataIf(m.getLoadPct(), ""), false);
			case THROTTLE:
				return new Reading(fmt(m.getThrottlePct(), "%.0f"), "%",
				                   noDataIf(m.getThrottlePct(), ""), false);
			case MAP:
				return new Reading(fmt(m.getMapKpa(), "%.0f"), "kPa", noDataIf(m.getMapKpa(), ""), false);
			case MAF:
				return new Reading(fmt(m.getMafGs(), "%.1f"), "g/s", noDataIf(m.getMafGs(), ""), false);
			case INTAKE_TEMP:
				return new Reading(fmt(m.getIatC(), "%.0f"), "°C", noDataIf(m.getIatC(), ""), false);
			case TRIP_DISTANCE:
				return new Reading(fmt(fuelEngine.getTripDistanceKm(), "%.1f"), "km", "", false);
			case TRIP_FUEL:
				return new Reading(fmt(fuelEngine.getTripFuelL(), "%.2f"), "L", "", false);
			default:
				return new Reading(NO_VALUE, "", "", false);
		}
	}
}
