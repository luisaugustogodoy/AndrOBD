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

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * Makes a crash visible: when the app dies from an uncaught exception, the stack trace is stored
 * and shown on screen by {@link CrashReportActivity} (which runs in its own process, so it still
 * works when the main process is gone). Without this, a crash right after the start leaves no
 * trace the user could pass on, because the app's own log files are not reachable on a phone.
 *
 * Everything in here is guarded: the crash reporter must never be the cause of another crash.
 */
final class CrashHandler implements Thread.UncaughtExceptionHandler
{
	static final String FILE_NAME = "last_crash.txt";

	private static boolean installed = false;

	private final Context context;
	private final Thread.UncaughtExceptionHandler previous;
	private boolean handling = false;

	private CrashHandler(Context context, Thread.UncaughtExceptionHandler previous)
	{
		this.context = context;
		this.previous = previous;
	}

	/**
	 * Install the handler (once per process)
	 *
	 * @param context any context of the app
	 */
	static synchronized void install(Context context)
	{
		if (installed)
		{
			return;
		}
		installed = true;
		try
		{
			Context app = context.getApplicationContext();
			Thread.setDefaultUncaughtExceptionHandler(
				new CrashHandler(app != null ? app : context,
				                 Thread.getDefaultUncaughtExceptionHandler()));
		}
		catch (Throwable ignored)
		{
			// no crash reporting is better than a crash while setting it up
		}
	}

	@Override
	public void uncaughtException(Thread thread, Throwable throwable)
	{
		if (!handling)
		{
			handling = true;
			try
			{
				store(thread, throwable);
				Intent intent = new Intent(context, CrashReportActivity.class);
				intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
				context.startActivity(intent);
			}
			catch (Throwable ignored)
			{
				// nothing more we can do, let the system handle the crash
			}
		}
		if (previous != null)
		{
			// the system default: ends the process
			previous.uncaughtException(thread, throwable);
		}
		else
		{
			android.os.Process.killProcess(android.os.Process.myPid());
			System.exit(10);
		}
	}

	private void store(Thread thread, Throwable throwable) throws Exception
	{
		StringWriter text = new StringWriter();
		PrintWriter out = new PrintWriter(text);
		out.println(new Date());
		out.println("AndrOBD " + context.getString(R.string.app_version));
		out.println("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), "
		            + Build.MANUFACTURER + " " + Build.MODEL);
		out.println("Thread: " + thread.getName());
		out.println();
		throwable.printStackTrace(out);
		out.flush();

		try (FileOutputStream file = context.openFileOutput(FILE_NAME, Context.MODE_PRIVATE))
		{
			file.write(text.toString().getBytes(StandardCharsets.UTF_8));
		}
	}

	/**
	 * Read the stored crash report
	 *
	 * @param context any context of the app
	 * @return text of the last crash, or an explanation if there is none
	 */
	static String read(Context context)
	{
		try (FileInputStream file = context.openFileInput(FILE_NAME))
		{
			java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
			byte[] buffer = new byte[4096];
			int count;
			while ((count = file.read(buffer)) > 0)
			{
				data.write(buffer, 0, count);
			}
			return new String(data.toByteArray(), StandardCharsets.UTF_8);
		}
		catch (Exception ex)
		{
			return "(no crash report found: " + ex + ")";
		}
	}
}
