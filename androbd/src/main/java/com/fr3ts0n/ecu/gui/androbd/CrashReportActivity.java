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

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Shows the report of the last crash with buttons to copy or share it.
 * Runs in its own process (see manifest) and is built in code, so it does not depend on anything
 * that could be the reason of the crash.
 */
public class CrashReportActivity extends Activity
{
	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		final String report = CrashHandler.read(this);
		final int pad = (int) (12 * getResources().getDisplayMetrics().density);

		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(pad, pad, pad, pad);
		root.setFitsSystemWindows(true);

		TextView title = new TextView(this);
		title.setText(R.string.crash_report_title);
		title.setTextSize(20);
		title.setTypeface(null, Typeface.BOLD);
		root.addView(title);

		TextView hint = new TextView(this);
		hint.setText(R.string.crash_report_hint);
		hint.setPadding(0, pad / 2, 0, pad / 2);
		root.addView(hint);

		ScrollView scroll = new ScrollView(this);
		TextView text = new TextView(this);
		text.setText(report);
		text.setTypeface(Typeface.MONOSPACE);
		text.setTextSize(11);
		text.setTextIsSelectable(true);
		scroll.addView(text);
		root.addView(scroll, new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

		LinearLayout buttons = new LinearLayout(this);
		buttons.setOrientation(LinearLayout.HORIZONTAL);

		Button copy = new Button(this);
		copy.setText(R.string.crash_report_copy);
		copy.setOnClickListener(v ->
		{
			ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
			if (clipboard != null)
			{
				clipboard.setPrimaryClip(ClipData.newPlainText("AndrOBD crash report", report));
				Toast.makeText(this, R.string.crash_report_copied, Toast.LENGTH_SHORT).show();
			}
		});
		buttons.addView(copy, new LinearLayout.LayoutParams(
			0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

		Button share = new Button(this);
		share.setText(R.string.crash_report_share);
		share.setOnClickListener(v ->
		{
			Intent send = new Intent(Intent.ACTION_SEND);
			send.setType("text/plain");
			send.putExtra(Intent.EXTRA_TEXT, report);
			startActivity(Intent.createChooser(send, getString(R.string.crash_report_share)));
		});
		buttons.addView(share, new LinearLayout.LayoutParams(
			0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

		Button close = new Button(this);
		close.setText(R.string.crash_report_close);
		close.setOnClickListener(v -> finishAndRemoveTask());
		buttons.addView(close, new LinearLayout.LayoutParams(
			0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

		root.addView(buttons);
		setContentView(root);
	}
}
