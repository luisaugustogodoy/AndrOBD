package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.metrics.BatteryMonitor;
import com.fr3ts0n.ecu.metrics.FuelMetrics;
import com.fr3ts0n.ecu.metrics.VehicleMetrics;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import androidx.appcompat.app.AlertDialog;

/**
 * The main panel: three gauges and a grid of tiles with the values of the vehicle profile,
 * and the status line. Shown on the home screen of the app.
 */
class VehiclePanel
{
	static final String KEY_ETHANOL = "dash_ethanol_percent";
	static final String KEY_CALIBRATION = "dash_calibration_percent";
	static final String KEY_DISPLACEMENT = "dash_displacement_l";
	static final String KEY_VE = "dash_volumetric_efficiency";
	static final String KEY_BATT_RESTING = "dash_batt_low_resting";
	static final String KEY_BATT_CHARGING = "dash_batt_low_charging";
	static final String KEY_BATT_OFFSET = "dash_batt_offset";
	/** preference prefix: the values chosen for gauges / tiles of a vehicle */
	static final String KEY_GAUGES = "panel_gauges_";
	static final String KEY_TILES = "panel_tiles_";

	static final String NO_VALUE = "--";
	/** coolant temperature which is shown as alert [deg C] */
	static final double COOLANT_HOT_C = 108;

	/** what a gauge or tile shows */
	static class Reading
	{
		final double number;
		final String value;
		final String unit;
		final String sub;
		final boolean alert;

		Reading(double number, String value, String unit, String sub, boolean alert)
		{
			this.number = number;
			this.value = value;
			this.unit = unit;
			this.sub = sub;
			this.alert = alert;
		}
	}

	/** state of the vehicle as text and color for the status line */
	enum Level
	{
		INFO(0xFFF5C451), OK(0xFF3DD68C), WARNING(0xFFF5A524), ALERT(0xFFE5484D);

		final int color;

		Level(int color)
		{
			this.color = color;
		}
	}

	private static class TileViews
	{
		View tile;
		TextView value;
		TextView unit;
		TextView sub;
		boolean alertShown;
	}

	/*
	 * The calculation state is kept statically: the trip statistics must survive screen rotation
	 * and leaving / re-entering the home screen.
	 */
	private static VehicleMetrics metrics;
	private static FuelMetrics fuelEngine;
	private static String fuelConfig = "";
	private static String batteryConfig = "";
	/** time of the last value from the vehicle */
	private static long lastDataMs = 0;

	private final Activity activity;
	private final SharedPreferences prefs;
	private final VehicleProfile profile;
	private final ArcGaugeView[] gaugeViews;
	private final List<TileViews> tileViews = new ArrayList<>();
	private PanelMetric[] gauges;
	private PanelMetric[] tiles;

	/**
	 * @param activity activity of the home screen (its layout contains the panel)
	 * @param prefs    settings
	 */
	VehiclePanel(Activity activity, SharedPreferences prefs)
	{
		this.activity = activity;
		this.prefs = prefs;
		this.profile = VehicleProfile.from(prefs);
		createMetrics();

		((TextView) activity.findViewById(R.id.panel_badge)).setText(profile.badge);
		((TextView) activity.findViewById(R.id.panel_title)).setText(profile.titleRes);
		((TextView) activity.findViewById(R.id.panel_subtitle)).setText(profile.subtitleRes);

		gaugeViews = new ArcGaugeView[]{
			activity.findViewById(R.id.panel_gauge_1),
			activity.findViewById(R.id.panel_gauge_2),
			activity.findViewById(R.id.panel_gauge_3)};
		gauges = load(KEY_GAUGES, profile.gauges);
		tiles = load(KEY_TILES, profile.tiles);
		for (int i = 0; i < gaugeViews.length; i++)
		{
			final int slot = i;
			gaugeViews[i].setOnLongClickListener(v ->
			{
				choose(KEY_GAUGES, gauges, slot);
				return true;
			});
		}
		buildTiles();
	}

	VehicleProfile getProfile()
	{
		return profile;
	}

	static VehicleMetrics getMetrics()
	{
		return metrics;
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
		} catch (Exception ex)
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
		double displacement = prefDouble(KEY_DISPLACEMENT, profile.displacementL, 0.3, 10);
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

	/** reset the trip (average consumption, distance, fuel) */
	static void resetTrip()
	{
		if (fuelEngine != null)
		{
			fuelEngine.resetTrip();
		}
	}

	/** @return the values chosen for the slots, the defaults of the vehicle if none */
	private PanelMetric[] load(String key, PanelMetric[] defaults)
	{
		PanelMetric[] result = defaults.clone();
		String saved = prefs.getString(key + profile.id, null);
		if (saved != null)
		{
			String[] ids = saved.split(",");
			for (int i = 0; i < result.length && i < ids.length; i++)
			{
				PanelMetric metric = PanelMetric.byId(ids[i]);
				if (metric != null)
				{
					result[i] = metric;
				}
			}
		}
		return result;
	}

	private void save(String key, PanelMetric[] slots)
	{
		StringBuilder ids = new StringBuilder();
		for (PanelMetric metric : slots)
		{
			if (ids.length() > 0)
			{
				ids.append(',');
			}
			ids.append(metric.id);
		}
		prefs.edit().putString(key + profile.id, ids.toString()).apply();
	}

	/** long press on a gauge or tile: choose another value for it */
	private void choose(String key, PanelMetric[] slots, int slot)
	{
		PanelMetric[] all = PanelMetric.values();
		String[] names = new String[all.length];
		int checked = 0;
		for (int i = 0; i < all.length; i++)
		{
			names[i] = activity.getString(all[i].labelRes);
			if (all[i] == slots[slot])
			{
				checked = i;
			}
		}
		new AlertDialog.Builder(activity)
			.setTitle(R.string.panel_choose_value)
			.setSingleChoiceItems(names, checked, (dialog, which) ->
			{
				slots[slot] = all[which];
				save(key, slots);
				if (slots == tiles)
				{
					buildTiles();
				}
				refresh(System.currentTimeMillis(), true);
				dialog.dismiss();
			})
			.setNeutralButton(R.string.panel_choose_default, (dialog, which) ->
			{
				prefs.edit().remove(key + profile.id).apply();
				PanelMetric[] defaults = key.equals(KEY_TILES) ? profile.tiles : profile.gauges;
				System.arraycopy(defaults, 0, slots, 0, slots.length);
				if (slots == tiles)
				{
					buildTiles();
				}
				refresh(System.currentTimeMillis(), true);
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}

	// ------------------------------------------------------------------ views

	/** fill the grid of tiles: 4 per row in landscape, 2 per row in portrait */
	private void buildTiles()
	{
		LinearLayout grid = activity.findViewById(R.id.panel_tiles);
		grid.removeAllViews();
		tileViews.clear();
		int perRow = activity.getResources().getInteger(R.integer.panel_tiles_per_row);
		LayoutInflater inflater = LayoutInflater.from(activity);
		LinearLayout row = null;
		for (int i = 0; i < tiles.length; i++)
		{
			if (i % perRow == 0)
			{
				row = new LinearLayout(activity);
				row.setOrientation(LinearLayout.HORIZONTAL);
				grid.addView(row, new LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			}
			View tile = inflater.inflate(R.layout.panel_tile, row, false);
			LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
				0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
			row.addView(tile, params);
			TileViews views = new TileViews();
			views.tile = tile;
			((TextView) tile.findViewById(R.id.panel_tile_label))
				.setText(activity.getString(tiles[i].labelRes).toUpperCase(Locale.getDefault()));
			views.value = tile.findViewById(R.id.panel_tile_value);
			views.unit = tile.findViewById(R.id.panel_tile_unit);
			views.sub = tile.findViewById(R.id.panel_tile_sub);
			tile.setContentDescription(activity.getString(tiles[i].labelRes));
			final int slot = i;
			tile.setOnLongClickListener(v ->
			{
				choose(KEY_TILES, tiles, slot);
				return true;
			});
			tileViews.add(views);
		}
		for (int i = 0; i < gaugeViews.length; i++)
		{
			PanelMetric metric = gauges[i];
			gaugeViews[i].setup(activity.getString(metric.labelRes), metric.min, metric.max,
			                    metric == PanelMetric.BOOST ? 0 : Double.NaN);
		}
	}

	/**
	 * Show the current values
	 *
	 * @param nowMs current time
	 * @param live  data is coming from the vehicle (or the demo)
	 */
	void refresh(long nowMs, boolean live)
	{
		metrics.poll(nowMs);
		if (!Double.isNaN(metrics.getRpm()) || !Double.isNaN(metrics.getSpeedKmh())
		    || !Double.isNaN(metrics.getVoltage()))
		{
			lastDataMs = nowMs;
		}
		for (int i = 0; i < gaugeViews.length; i++)
		{
			Reading reading = render(gauges[i]);
			gaugeViews[i].setValue(reading.number, reading.value, reading.unit, reading.alert);
		}
		for (int i = 0; i < tileViews.size(); i++)
		{
			Reading reading = render(tiles[i]);
			TileViews views = tileViews.get(i);
			// only what changed: every change is redrawn and announced to accessibility services
			setIfChanged(views.value, reading.value);
			setIfChanged(views.unit, reading.unit);
			setIfChanged(views.sub, reading.sub);
			int subVisibility = reading.sub.isEmpty() ? View.GONE : View.VISIBLE;
			if (views.sub.getVisibility() != subVisibility)
			{
				views.sub.setVisibility(subVisibility);
			}
			if (reading.alert != views.alertShown)
			{
				views.alertShown = reading.alert;
				views.tile.setBackgroundResource(
					reading.alert ? R.drawable.panel_card_alert_bg : R.drawable.panel_card_bg);
			}
		}
		TextView updated = activity.findViewById(R.id.panel_updated);
		setIfChanged(updated, lastDataMs == 0
		                      ? activity.getString(R.string.panel_updated, "--:--:--")
		                      : activity.getString(R.string.panel_updated,
		                                           DateFormat.getTimeInstance(DateFormat.MEDIUM)
		                                                     .format(new Date(lastDataMs))));
		logState(nowMs);
	}

	private static void setIfChanged(TextView view, String text)
	{
		if (!text.contentEquals(view.getText()))
		{
			view.setText(text);
		}
	}

	/** time of the last state line in the log */
	private long lastLogMs = 0;

	/**
	 * Write what the panel shows to the log every 5 s: helps to find problems in the car
	 * (log of the app) and lets the emulator test read the panel, which never stops changing.
	 */
	private void logState(long nowMs)
	{
		if (nowMs - lastLogMs < 5000)
		{
			return;
		}
		lastLogMs = nowMs;
		StringBuilder line = new StringBuilder("panel: title=")
			.append(activity.getString(profile.titleRes)).append(" | gauges=");
		for (int i = 0; i < gaugeViews.length; i++)
		{
			line.append(i > 0 ? ", " : "").append(gauges[i].id).append(' ')
			    .append(gaugeViews[i].getValueString());
		}
		line.append(" | tiles=");
		for (int i = 0; i < tileViews.size(); i++)
		{
			line.append(i > 0 ? ", " : "").append(tiles[i].id).append(' ')
			    .append(tileViews.get(i).value.getText());
		}
		TextView status = activity.findViewById(R.id.panel_status);
		TextView elm = activity.findViewById(R.id.home_elm_state);
		line.append(" | elm=").append(elm != null ? elm.getText() : "")
		    .append(" | status=").append(status != null ? status.getText() : "");
		android.util.Log.i("AndrOBD.panel", line.toString());
	}

	/**
	 * Show the state of the vehicle in the status line
	 *
	 * @param text  text, null: from the values of the vehicle
	 * @param level color, ignored if text is null
	 */
	void showStatus(String text, Level level)
	{
		if (text == null)
		{
			Object[] state = vehicleState();
			text = (String) state[0];
			level = (Level) state[1];
		}
		TextView status = activity.findViewById(R.id.panel_status);
		status.setText(text);
		status.setTextColor(level.color);
	}

	/** @return text and level of the state of the vehicle */
	private Object[] vehicleState()
	{
		VehicleMetrics m = metrics;
		BatteryMonitor battery = m.getBattery();
		switch (battery.getAlert())
		{
			case LOW_RESTING:
				return new Object[]{activity.getString(R.string.dash_battery_alert_resting,
				                                       battery.getVoltage()), Level.ALERT};
			case LOW_CHARGING:
				return new Object[]{activity.getString(R.string.dash_battery_alert_charging,
				                                       battery.getVoltage()), Level.ALERT};
			default:
				break;
		}
		if (m.getCoolantC() >= COOLANT_HOT_C)
		{
			return new Object[]{activity.getString(R.string.panel_status_hot, m.getCoolantC()),
			                    Level.ALERT};
		}
		String misfire = misfireSummary();
		if (misfire != null)
		{
			return new Object[]{misfire, Level.WARNING};
		}
		if (Double.isNaN(m.getRpm()) && Double.isNaN(m.getSpeedKmh()))
		{
			return new Object[]{activity.getString(R.string.dash_waiting), Level.INFO};
		}
		if (Double.isNaN(m.getRpm()) || m.getRpm() < 300)
		{
			return new Object[]{activity.getString(R.string.panel_status_engine_off), Level.INFO};
		}
		if (!Double.isNaN(m.getCoolantC()) && m.getCoolantC() < 70)
		{
			return new Object[]{activity.getString(R.string.panel_status_warming_up), Level.INFO};
		}
		return new Object[]{activity.getString(R.string.panel_status_ok), Level.OK};
	}

	/** @return text about misfires of this drive, null if there are none (or none were read) */
	static String misfireSummaryText(android.content.Context context)
	{
		StringBuilder cylinders = new StringBuilder();
		int total = 0;
		List<Object> counts;
		synchronized (ObdProt.MisfirePvs)
		{
			counts = new ArrayList<Object>(ObdProt.MisfirePvs.values());
		}
		for (Object item : counts)
		{
			EcuDataPv pv = (EcuDataPv) item;
			String key = String.valueOf(pv.get(EcuDataPv.FID_MNEMONIC));
			Object value = pv.get(EcuDataPv.FID_VALUE);
			if (key.endsWith("_current") && value instanceof Number
			    && ((Number) value).intValue() > 0)
			{
				total += ((Number) value).intValue();
				if (cylinders.length() > 0)
				{
					cylinders.append(", ");
				}
				cylinders.append(key.replaceAll("\\D", ""));
			}
		}
		return total == 0 ? null
		                  : context.getString(R.string.panel_status_misfire, cylinders, total);
	}

	private String misfireSummary()
	{
		return misfireSummaryText(activity);
	}

	// ------------------------------------------------------------------ values

	private static String fmt(double value, String format)
	{
		return Double.isNaN(value) ? NO_VALUE : String.format(Locale.getDefault(), format, value);
	}

	private String noDataIf(double value, String otherwise)
	{
		return Double.isNaN(value) ? activity.getString(R.string.dash_sub_no_data) : otherwise;
	}

	private String airSourceText()
	{
		switch (fuelEngine.getAirSource())
		{
			case MAF:
				return fuelEngine.isLambdaAssumed()
				       ? activity.getString(R.string.dash_sub_lambda_assumed)
				       : activity.getString(R.string.dash_sub_maf);
			case SPEED_DENSITY:
				return activity.getString(R.string.dash_sub_map);
			default:
				return activity.getString(R.string.dash_sub_no_data);
		}
	}

	private String lambdaText(double lambda)
	{
		if (Double.isNaN(lambda))
		{
			return activity.getString(R.string.dash_sub_no_data);
		}
		if (fuelEngine.isFuelCut())
		{
			return activity.getString(R.string.dash_sub_fuel_cut);
		}
		if (lambda < 0.97)
		{
			return activity.getString(R.string.dash_sub_rich);
		}
		if (lambda > 1.03)
		{
			return activity.getString(R.string.dash_sub_lean);
		}
		return activity.getString(R.string.dash_sub_stoich);
	}

	private Reading plain(double value, String format, String unit)
	{
		return new Reading(value, fmt(value, format), unit, noDataIf(value, ""), false);
	}

	/** get the text of a gauge or tile from the current values */
	Reading render(PanelMetric metric)
	{
		VehicleMetrics m = metrics;
		switch (metric)
		{
			case RPM:
				return plain(m.getRpm(), "%.0f", "rpm");
			case SPEED:
				return plain(m.getSpeedKmh(), "%.0f", "km/h");
			case BOOST:
			{
				double boost = m.getBoostBar();
				String sub = Double.isNaN(boost)
				             ? activity.getString(R.string.dash_sub_no_data)
				             : m.isBoostReferencedToBaro()
				               ? activity.getString(R.string.panel_sub_boost_baro, m.getBaroKpa())
				               : activity.getString(R.string.panel_sub_boost_std);
				return new Reading(boost, fmt(boost, "%.2f"), "bar", sub, false);
			}
			case INSTANT_CONSUMPTION:
			{
				double per100 = fuelEngine.getInstantLper100km();
				if (!Double.isNaN(per100))
				{
					return new Reading(per100, fmt(per100, "%.1f"), "L/100km", airSourceText(), false);
				}
				double perHour = fuelEngine.getFuelRateLph();
				return new Reading(perHour, fmt(perHour, "%.1f"), "L/h", airSourceText(), false);
			}
			case AVG_CONSUMPTION:
			{
				double avg = fuelEngine.getAverageLper100km();
				String sub = activity.getString(R.string.dash_sub_trip,
				                                fuelEngine.getTripDistanceKm(), fuelEngine.getTripFuelL());
				return new Reading(avg, fmt(avg, "%.1f"), "L/100km", sub, false);
			}
			case FUEL_RATE:
			{
				double rate = fuelEngine.getFuelRateLph();
				return new Reading(rate, fmt(rate, "%.2f"), "L/h", airSourceText(), false);
			}
			case AIR_FUEL_RATIO:
			{
				double afr = m.getAirFuelRatio();
				String sub = Double.isNaN(afr) ? activity.getString(R.string.dash_sub_no_data)
				                               : activity.getString(R.string.dash_sub_lambda, m.getLambda());
				return new Reading(afr, fmt(afr, "%.1f"), ": 1", sub, false);
			}
			case LAMBDA:
				return new Reading(m.getLambda(), fmt(m.getLambda(), "%.3f"), "",
				                   lambdaText(m.getLambda()), false);
			case COOLANT:
			{
				double c = m.getCoolantC();
				boolean hot = !Double.isNaN(c) && c >= COOLANT_HOT_C;
				return new Reading(c, fmt(c, "%.0f"), "°C", noDataIf(c, ""), hot);
			}
			case INTAKE_TEMP:
				return plain(m.getIatC(), "%.0f", "°C");
			case ENGINE_LOAD:
			{
				double timing = m.getTimingDeg();
				String sub = Double.isNaN(m.getLoadPct()) ? activity.getString(R.string.dash_sub_no_data)
				             : Double.isNaN(timing) ? ""
				             : activity.getString(R.string.panel_sub_timing, timing);
				return new Reading(m.getLoadPct(), fmt(m.getLoadPct(), "%.0f"), "%", sub, false);
			}
			case THROTTLE:
			{
				double maf = m.getMafGs();
				String sub = Double.isNaN(m.getThrottlePct())
				             ? activity.getString(R.string.dash_sub_no_data)
				             : Double.isNaN(maf) ? activity.getString(R.string.panel_sub_opening)
				             : activity.getString(R.string.panel_sub_maf, maf);
				return new Reading(m.getThrottlePct(), fmt(m.getThrottlePct(), "%.0f"), "%", sub, false);
			}
			case MAP:
				return plain(m.getMapKpa(), "%.0f", "kPa");
			case MAF:
				return plain(m.getMafGs(), "%.1f", "g/s");
			case RAIL_PRESSURE:
			{
				double rail = m.getRailBar();
				return new Reading(rail, fmt(rail, "%.0f"), "bar",
				                   noDataIf(rail, activity.getString(R.string.panel_sub_hpfp)), false);
			}
			case STFT:
				return plain(m.getStftPct(), "%+.1f", "%");
			case LTFT:
			{
				double ltft = m.getLtftPct();
				// a long term trim beyond 10 % points to a leak, an injector or a sensor
				boolean alert = !Double.isNaN(ltft) && Math.abs(ltft) > 10;
				return new Reading(ltft, fmt(ltft, "%+.1f"), "%", noDataIf(ltft, ""), alert);
			}
			case TIMING:
				return plain(m.getTimingDeg(), "%.1f", "°");
			case BATTERY:
			{
				BatteryMonitor battery = metrics.getBattery();
				double volts = Double.isNaN(m.getVoltage()) ? Double.NaN : battery.getVoltage();
				String sub;
				switch (battery.getState())
				{
					case ENGINE_OFF:
						sub = activity.getString(R.string.dash_sub_engine_off);
						break;
					case CRANKING:
						sub = activity.getString(R.string.dash_sub_cranking);
						break;
					case RUNNING:
						sub = activity.getString(R.string.dash_sub_running);
						break;
					default:
						sub = "";
						break;
				}
				boolean alert = battery.getAlert() != BatteryMonitor.Alert.NONE;
				if (alert)
				{
					sub = activity.getString(R.string.dash_sub_alert);
				}
				return new Reading(volts, fmt(volts, "%.1f"), "V",
				                   Double.isNaN(volts) ? activity.getString(R.string.dash_sub_no_data) : sub,
				                   alert);
			}
			case TRIP_DISTANCE:
				return new Reading(fuelEngine.getTripDistanceKm(),
				                   fmt(fuelEngine.getTripDistanceKm(), "%.1f"), "km", "", false);
			case TRIP_FUEL:
				return new Reading(fuelEngine.getTripFuelL(),
				                   fmt(fuelEngine.getTripFuelL(), "%.2f"), "L", "", false);
			default:
				return new Reading(Double.NaN, NO_VALUE, "", "", false);
		}
	}
}
