// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;

/** Resolve resources in one of the five languages while keeping the display configuration. */
public final class TagForce3Localization {
	private TagForce3Localization() {}

	public static Context context(Context base, String emulatorLanguage) {
		return context(base, TagForce3Data.Language.fromEmulator(emulatorLanguage));
	}

	static Context context(Context base, TagForce3Data.Language language) {
		Configuration configuration = new Configuration(base.getResources().getConfiguration());
		configuration.setLocale(Locale.forLanguageTag(language.tag));
		return base.createConfigurationContext(configuration);
	}
}
