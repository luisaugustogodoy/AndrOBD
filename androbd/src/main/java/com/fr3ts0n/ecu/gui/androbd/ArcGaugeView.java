package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * Round gauge of the main panel: open arc (270 degrees) with the value in the middle,
 * the unit below it and the name of the value on top of the card.
 */
public class ArcGaugeView extends View
{
	private static final float START_ANGLE = 135f;
	private static final float SWEEP = 270f;

	private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint valueText = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint unitText = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint labelText = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF bounds = new RectF();

	private String label = "";
	private String valueString = "--";
	private String unit = "";
	private double min = 0;
	private double max = 100;
	private double value = Double.NaN;
	/** position where the range changes from vacuum to boost (NaN: none) */
	private double zero = Double.NaN;
	private boolean alert = false;

	public ArcGaugeView(Context context)
	{
		this(context, null);
	}

	public ArcGaugeView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		float density = getResources().getDisplayMetrics().density;
		track.setStyle(Paint.Style.STROKE);
		track.setStrokeCap(Paint.Cap.ROUND);
		track.setColor(0xFF2B3442);
		arc.setStyle(Paint.Style.STROKE);
		arc.setStrokeCap(Paint.Cap.ROUND);
		valueText.setColor(0xFFF2F4F7);
		valueText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
		valueText.setTextAlign(Paint.Align.CENTER);
		unitText.setColor(0xFF9AA4B2);
		unitText.setTextAlign(Paint.Align.CENTER);
		labelText.setColor(0xFF9AA4B2);
		labelText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
		labelText.setLetterSpacing(0.08f);
		labelText.setTextSize(11 * density);
		setContentDescription(label);
	}

	/**
	 * Set the range and the name of the gauge
	 *
	 * @param label name, shown on top
	 * @param min   value at the start of the arc
	 * @param max   value at the end of the arc
	 * @param zero  value where the color changes (vacuum / boost), NaN for none
	 */
	public void setup(String label, double min, double max, double zero)
	{
		this.label = label;
		this.min = min;
		this.max = max;
		this.zero = zero;
		setContentDescription(label);
		invalidate();
	}

	/**
	 * Show a value
	 *
	 * @param value       value for the arc, NaN if unknown
	 * @param valueString value as text
	 * @param unit        unit
	 * @param alert       show in alert color
	 */
	public void setValue(double value, String valueString, String unit, boolean alert)
	{
		if (Double.compare(value, this.value) == 0 && valueString.equals(this.valueString)
		    && unit.equals(this.unit) && alert == this.alert)
		{
			return;
		}
		this.value = value;
		this.valueString = valueString;
		this.unit = unit;
		this.alert = alert;
		invalidate();
	}

	public String getValueString()
	{
		return valueString;
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		super.onDraw(canvas);
		float density = getResources().getDisplayMetrics().density;
		float pad = 10 * density;
		float labelHeight = 18 * density;
		float w = getWidth() - 2 * pad;
		float h = getHeight() - 2 * pad - labelHeight;
		float size = Math.min(w, h * 1.15f);
		if (size <= 0)
		{
			return;
		}
		float stroke = Math.max(4 * density, size * 0.07f);
		track.setStrokeWidth(stroke);
		arc.setStrokeWidth(stroke);
		float cx = getWidth() / 2f;
		float top = pad + labelHeight + stroke / 2;
		float radius = size / 2 - stroke / 2;
		bounds.set(cx - radius, top, cx + radius, top + 2 * radius);

		// a long name: smaller, and shortened if it still does not fit
		String name = label.toUpperCase();
		float available = getWidth() - 2 * pad;
		labelText.setTextSize(11 * density);
		while (labelText.measureText(name) > available && labelText.getTextSize() > 8 * density)
		{
			labelText.setTextSize(labelText.getTextSize() - 0.5f * density);
		}
		while (name.length() > 3 && labelText.measureText(name + "…") > available)
		{
			name = name.substring(0, name.length() - 1);
		}
		if (!name.equals(label.toUpperCase()))
		{
			name = name.trim() + "…";
		}
		canvas.drawText(name, pad, pad + 11 * density, labelText);
		canvas.drawArc(bounds, START_ANGLE, SWEEP, false, track);

		if (!Double.isNaN(value))
		{
			double clamped = Math.max(min, Math.min(max, value));
			float fraction = (float) ((clamped - min) / (max - min));
			if (!Double.isNaN(zero))
			{
				// vacuum and boost: from the zero mark in either direction
				float zeroFraction = (float) ((zero - min) / (max - min));
				arc.setColor(alert ? 0xFFE5484D : (clamped >= zero ? 0xFFF5A524 : 0xFF5B8DEF));
				float from = Math.min(fraction, zeroFraction);
				float to = Math.max(fraction, zeroFraction);
				canvas.drawArc(bounds, START_ANGLE + SWEEP * from,
				               Math.max(0.5f, SWEEP * (to - from)), false, arc);
			} else
			{
				arc.setColor(alert ? 0xFFE5484D : 0xFF5B8DEF);
				canvas.drawArc(bounds, START_ANGLE, Math.max(0.5f, SWEEP * fraction), false, arc);
			}
		}

		float cy = top + radius;
		valueText.setTextSize(radius * 0.52f);
		unitText.setTextSize(Math.max(10 * density, radius * 0.2f));
		canvas.drawText(valueString, cx, cy + valueText.getTextSize() * 0.35f, valueText);
		canvas.drawText(unit, cx, cy + valueText.getTextSize() * 0.35f + unitText.getTextSize() * 1.5f,
		                unitText);
	}
}
