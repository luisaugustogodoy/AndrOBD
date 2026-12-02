package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;

import com.fr3ts0n.pvs.PvList;

import java.util.ArrayList;
import java.util.Collection;

/**
 * List of the misfire counts per cylinder (Mode 06): every count is shown, also zero
 */
class MisfireItemAdapter extends ObdItemAdapter
{
	MisfireItemAdapter(Context context, int resource, PvList pvs)
	{
		super(context, resource, pvs);
	}

	@Override
	Collection getPreferredItems(PvList pvs)
	{
		return new ArrayList<Object>(pvs.values());
	}
}
