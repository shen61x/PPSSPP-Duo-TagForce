// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;

/** Resolve resources in the emulator's language while keeping the display configuration. */
public final class TagForce3Localization {
	private TagForce3Localization() {}

	public static Context context(Context base, String emulatorLanguage) {
		return context(base, TagForce3Data.Language.fromEmulator(emulatorLanguage));
	}

	static Context context(Context base, TagForce3Data.Language language) {
		Configuration configuration = new Configuration(base.getResources().getConfiguration());
		configuration.setLocale(language == TagForce3Data.Language.DE ? Locale.GERMAN : Locale.ENGLISH);
		return base.createConfigurationContext(configuration);
	}
}
