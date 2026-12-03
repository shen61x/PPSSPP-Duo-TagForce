// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Answers of Android's package installer for the updater's session (not exported; only the
 * PendingIntent of TagForce3Updater.install reaches it). Declared in the Duo manifest only.
 */
public final class TagForce3UpdateReceiver extends BroadcastReceiver {
	@Override public void onReceive(Context context, Intent intent) {
		if (intent != null && TagForce3Updater.ACTION_STATUS.equals(intent.getAction())) TagForce3Updater.onStatus(context, intent);
	}
}
