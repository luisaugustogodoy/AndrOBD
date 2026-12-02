package com.fr3ts0n.ecu.gui.androbd;

import android.content.SharedPreferences;

/**
 * The vehicles the main panel is set up for: title, the values of the three gauges and of the
 * tiles, and what the calculations need to know about the engine.
 */
enum VehicleProfile
{
	/** Honda Civic G8 1.8 (R18A), automatic, naturally aspirated, flex fuel */
	CIVIC_G8("civic_g8", R.string.profile_civic_title, R.string.profile_civic_subtitle, "H",
	         false, 1.8, 4,
	         new PanelMetric[]{PanelMetric.RPM, PanelMetric.SPEED, PanelMetric.INSTANT_CONSUMPTION},
	         new PanelMetric[]{PanelMetric.AVG_CONSUMPTION, PanelMetric.AIR_FUEL_RATIO,
	                           PanelMetric.COOLANT, PanelMetric.BATTERY, PanelMetric.INTAKE_TEMP,
	                           PanelMetric.ENGINE_LOAD, PanelMetric.STFT, PanelMetric.LTFT}),

	/** VW Tiguan 5N, PQ35 platform, 2.0 TSI EA888 (CCTA), Aisin 09M automatic */
	TIGUAN_CCTA("tiguan_ccta", R.string.profile_tiguan_title, R.string.profile_tiguan_subtitle, "VW",
	            true, 2.0, 4,
	            new PanelMetric[]{PanelMetric.RPM, PanelMetric.SPEED, PanelMetric.BOOST},
	            new PanelMetric[]{PanelMetric.COOLANT, PanelMetric.INTAKE_TEMP,
	                              PanelMetric.ENGINE_LOAD, PanelMetric.RAIL_PRESSURE,
	                              PanelMetric.STFT, PanelMetric.LTFT, PanelMetric.THROTTLE,
	                              PanelMetric.BATTERY});

	/** preference: the vehicle */
	static final String KEY_PROFILE = "vehicle_profile";

	final String id;
	final int titleRes;
	final int subtitleRes;
	/** short text of the round badge (brand) */
	final String badge;
	/** turbo engine: boost instead of vacuum, simulated as such by the demo */
	final boolean turbo;
	/** default engine displacement [l] for the consumption */
	final double displacementL;
	final int cylinders;
	final PanelMetric[] gauges;
	final PanelMetric[] tiles;

	VehicleProfile(String id, int titleRes, int subtitleRes, String badge, boolean turbo,
	               double displacementL, int cylinders, PanelMetric[] gauges, PanelMetric[] tiles)
	{
		this.id = id;
		this.titleRes = titleRes;
		this.subtitleRes = subtitleRes;
		this.badge = badge;
		this.turbo = turbo;
		this.displacementL = displacementL;
		this.cylinders = cylinders;
		this.gauges = gauges;
		this.tiles = tiles;
	}

	/** @return the vehicle selected in the settings (the Civic if nothing is selected) */
	static VehicleProfile from(SharedPreferences prefs)
	{
		return byId(prefs.getString(KEY_PROFILE, CIVIC_G8.id));
	}

	static VehicleProfile byId(String id)
	{
		for (VehicleProfile profile : values())
		{
			if (profile.id.equals(id))
			{
				return profile;
			}
		}
		return CIVIC_G8;
	}
}
