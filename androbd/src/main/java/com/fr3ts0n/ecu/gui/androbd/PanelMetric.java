package com.fr3ts0n.ecu.gui.androbd;

/**
 * The values which can be shown on the main panel, as gauge or as tile
 */
enum PanelMetric
{
	RPM("rpm", R.string.dash_rpm, 0, 7000),
	SPEED("speed", R.string.dash_speed, 0, 220),
	BOOST("boost", R.string.panel_boost, -1.0, 1.5),
	INSTANT_CONSUMPTION("instant_consumption", R.string.dash_instant_consumption, 0, 30),
	AVG_CONSUMPTION("avg_consumption", R.string.dash_avg_consumption, 0, 30),
	FUEL_RATE("fuel_rate", R.string.dash_fuel_rate, 0, 30),
	AIR_FUEL_RATIO("air_fuel_ratio", R.string.dash_air_fuel_ratio, 8, 22),
	LAMBDA("lambda", R.string.dash_lambda, 0.6, 1.6),
	COOLANT("coolant", R.string.dash_coolant, 40, 130),
	INTAKE_TEMP("intake_temp", R.string.dash_iat, 0, 80),
	ENGINE_LOAD("engine_load", R.string.dash_load, 0, 100),
	THROTTLE("throttle", R.string.panel_throttle_maf, 0, 100),
	MAP("map", R.string.dash_map, 0, 250),
	MAF("maf", R.string.dash_maf, 0, 200),
	RAIL_PRESSURE("rail_pressure", R.string.panel_rail_pressure, 0, 150),
	STFT("stft", R.string.panel_stft, -25, 25),
	LTFT("ltft", R.string.panel_ltft, -25, 25),
	TIMING("timing", R.string.panel_timing, -10, 50),
	BATTERY("battery", R.string.dash_battery, 10, 16),
	TRIP_DISTANCE("trip_distance", R.string.dash_trip_distance, 0, 1000),
	TRIP_FUEL("trip_fuel", R.string.dash_trip_fuel, 0, 100);

	final String id;
	final int labelRes;
	/** range of a gauge */
	final double min;
	final double max;

	PanelMetric(String id, int labelRes, double min, double max)
	{
		this.id = id;
		this.labelRes = labelRes;
		this.min = min;
		this.max = max;
	}

	static PanelMetric byId(String id)
	{
		for (PanelMetric metric : values())
		{
			if (metric.id.equals(id))
			{
				return metric;
			}
		}
		return null;
	}
}
