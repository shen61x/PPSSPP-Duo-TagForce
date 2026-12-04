// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import static org.ppsspp.ppsspp.duo.games.tagforce.TagForce3View.*;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import org.ppsspp.ppsspp.R;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Icons.Shape;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Save.Option;

/**
 * Settings on the lower screen (Design_0.2.7): categories as tabs, one row per setting with its icon
 * and control, and an info box that explains the row touched last. Game options and progress
 * functions act on the loaded save in RAM only; the game keeps them when the player saves.
 */
final class TagForce3SettingsView extends LinearLayout {
	static final String LARGE_TEXT = "largeCardText";
	static final String DP_FACTOR = "dpFactor";
	static final String LIFT_BANLIST = "liftBanlist";
	static final String FRIEND_FACTOR = "friendFactor";
	static final String FAST_BOOSTERS = "fastBoosters";
	static final String DUO_FIELD = "duoField";
	static final String DUEL_SPEED = "duelSpeed";
	static final String FPS60 = "fps60";
	/** Language choice ("auto", "de", "en", "es", "fr", "it") and the game language seen last (kept for the next start). */
	static final String LANGUAGE = "language";
	static final String GAME_LANGUAGE = "gameLanguage";
	/** Keys of 0.2.6 and before that are gone (the "fast duels" preset); removed on start. */
	static final String[] OBSOLETE = {"fastDuels", "rememberedDuelOptions"};
	private static final int[] FACTORS = {1, 2, 3, 5, 10};
	private static final long CONFIRM_MS = 4000;
	private static final boolean GX = TagForce3Gx.ENABLED;
	private static final int FRAME = GX ? TagForce3Gx.CYAN : 0xFF3FA4F0, SELECTED_ROW = GX ? TagForce3Gx.NAVY_HI : 0xFF15305E,
		ON = GX ? TagForce3Gx.GOLD : 0xFFFFD84A, ROW = GX ? 0xFF08173A : 0xFF0C1C40;

	interface Features {
		boolean ready();
		boolean busy();
		String result();
		boolean duoField();
		void setDuoField(boolean on);
		boolean largeText();
		void setLargeText(boolean on);
		int duelSpeed();
		void setDuelSpeed(int speed);
		boolean fps60();
		void setFps60(boolean on);
		/** Index into TagForce3Data.Language.CHOICES: 0 automatic, then Deutsch, English, Español, Français, Italiano. */
		int languageChoice();
		void setLanguageChoice(int choice);
		/** The game's language and the shown one, and a note when a damaged archive made it English. */
		String languageStatus();
		/** The option's value in the loaded save, or -1 while no save is loaded. */
		int gameOption(Option option);
		void setGameOption(Option option, int value);
		int dpFactor();
		void setDpFactor(int factor);
		void maxDp();
		/** Missing cards up to three copies each (ban list limits apply). */
		void fillMissing();
		boolean banlistLifted();
		void setBanlistLifted(boolean on);
		int friendFactor();
		void setFriendFactor(int factor);
		void maxFriendshipAll();
		void unlockBoosters();
		boolean fastBoosters();
		void setFastBoosters(boolean on);
		void resetSettings();
		String versionInfo();
		/** Updater (TagForce3Updater): installed and available version, state text, release notes, actions. */
		String updateVersions();
		String updateMessage();
		String updateNotes();
		/** TagForce3Updater.CHECK … ALLOW for the current state. */
		int updateActions();
		/** False during a duel: no check, download or installation then. */
		boolean updateAllowed();
		void updateAction(int action);
		boolean autoUpdate();
		void setAutoUpdate(boolean on);
	}

	private enum Tab {
		DISPLAY(R.string.tagforce_tab_display, Shape.DISPLAY), DUEL(R.string.tagforce_tab_duel, Shape.DUEL),
		PROGRESS(R.string.tagforce_tab_progress, Shape.WAND), SYSTEM(R.string.tagforce_tab_system, Shape.SETTINGS);

		final int title;
		final Shape icon;

		Tab(int title, Shape icon) {
			this.title = title;
			this.icon = icon;
		}
	}

	private static Tab lastTab = Tab.DISPLAY;
	private final Features features;
	private final LinearLayout tabs, rows;
	private final ScrollView scroll;
	private final TextView infoText, status;
	/** Scroll position and chosen row per tab, kept while the app runs (reopening shows the same place). */
	private static final int[] tabScroll = new int[Tab.values().length], tabRow = new int[Tab.values().length];
	private final List<Runnable> refreshers = new ArrayList<>();
	private Row selected;
	private Tab tab;

	/** tab: index of the tab to show first, or -1 for the one shown last. */
	TagForce3SettingsView(Context c, Features features, Runnable close, int tab) {
		super(c);
		this.features = features;
		setOrientation(VERTICAL);
		setBackground(TagForce3Gx.page(c));
		int pad = dp(c, 8);
		setPadding(pad, pad, pad, pad);

		LinearLayout header = row(c);
		header.setGravity(Gravity.CENTER_VERTICAL);
		header.addView(new TagForce3Icons.Glyph(c, Shape.SETTINGS, TEXT), new LayoutParams(dp(c, 30), dp(c, 30)));
		TextView title = label(c, GX ? 24 : 22, TEXT, true);
		title.setText(R.string.tagforce_settings);
		TagForce3Gx.heading(title, true);
		LayoutParams titleParams = new LayoutParams(0, -2, 1);
		titleParams.leftMargin = dp(c, 8);
		header.addView(title, titleParams);
		TextView back = chip(c, (GX ? "‹  " : "") + c.getString(R.string.tagforce_back), close);
		back.setContentDescription(c.getString(R.string.tagforce_back));
		header.addView(back, new LayoutParams(-2, dp(c, 44)));
		addView(header, new LayoutParams(-1, -2));

		tabs = row(c);
		LayoutParams tabsParams = new LayoutParams(-1, dp(c, 46));
		tabsParams.topMargin = dp(c, 6);
		addView(tabs, tabsParams);
		for (Tab t : Tab.values()) {
			LinearLayout button = row(c);
			button.setGravity(Gravity.CENTER);
			button.setTag(t);
			TagForce3Icons.Glyph icon = new TagForce3Icons.Glyph(c, t.icon, TEXT);
			button.addView(icon, new LayoutParams(dp(c, 20), dp(c, 20)));
			TextView text = label(c, 14, TEXT, true);
			text.setText(t.title);
			text.setSingleLine(true);
			text.setEllipsize(TextUtils.TruncateAt.END);
			LayoutParams textParams = new LayoutParams(-2, -2);
			textParams.leftMargin = dp(c, 5);
			button.addView(text, textParams);
			button.setContentDescription(c.getString(t.title));
			button.setOnClickListener(v -> show(t));
			LayoutParams params = new LayoutParams(0, -1, 1);
			params.leftMargin = t.ordinal() == 0 ? 0 : dp(c, 4);
			tabs.addView(button, params);
		}

		status = label(c, 13, MUTED, false);
		status.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), 0);
		status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
		addView(status, new LayoutParams(-1, -2));

		scroll = new ScrollView(c);
		scroll.setFillViewport(true);
		TagForce3View.scrollbars(scroll);
		rows = column(c);
		scroll.addView(rows, new FrameLayout.LayoutParams(-1, -2));
		LayoutParams scrollParams = new LayoutParams(-1, 0, 1);
		scrollParams.topMargin = dp(c, 4);
		addView(scroll, scrollParams);

		LinearLayout info = row(c);
		info.setGravity(Gravity.CENTER_VERTICAL);
		info.setBackground(box(c, INSET, FRAME, 10));
		int inner = dp(c, 8);
		info.setPadding(inner, inner, inner, inner);
		info.addView(new TagForce3Icons.Glyph(c, Shape.INFO, FRAME), new LayoutParams(dp(c, 26), dp(c, 26)));
		// One paragraph as in Design_0.3.1_Spielhilfen: title in gold, a dash, then the explanation.
		infoText = label(c, 14, TEXT, false);
		infoText.setLineSpacing(0, 1.05f);
		infoText.setMaxLines(4);
		infoText.setEllipsize(TextUtils.TruncateAt.END);
		LayoutParams infoTextParams = new LayoutParams(0, -2, 1);
		infoTextParams.leftMargin = dp(c, 8);
		info.addView(infoText, infoTextParams);
		info.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
		LayoutParams infoParams = new LayoutParams(-1, -2);
		infoParams.topMargin = dp(c, 6);
		addView(info, infoParams);

		show(tab >= 0 && tab < Tab.values().length ? Tab.values()[tab] : lastTab);
	}

	/** Called by the mod when the save, a setting or an edit result changed. */
	void refresh() {
		boolean ready = features.ready();
		String result = features.result();
		String state = tab == Tab.DUEL || tab == Tab.PROGRESS ? getContext().getString(!ready ? R.string.tagforce_functions_waiting
			: features.busy() ? R.string.tagforce_edit_queued : R.string.tagforce_functions_ready) : "";
		String text = result.isEmpty() ? state : state.isEmpty() ? result : state + " · " + result;
		if (!text.contentEquals(status.getText())) status.setText(text);
		status.setVisibility(text.isEmpty() ? GONE : VISIBLE);
		for (Runnable refresher : refreshers) refresher.run();
	}

	private void show(Tab next) {
		if (tab != null) {
			tabScroll[tab.ordinal()] = scroll.getScrollY();
			tabRow[tab.ordinal()] = selected == null ? 0 : Math.max(0, rows.indexOfChild(selected));
		}
		tab = next;
		lastTab = next;
		Context c = getContext();
		for (int i = 0; i < tabs.getChildCount(); i++) {
			View button = tabs.getChildAt(i);
			boolean active = button.getTag() == next;
			button.setBackground(box(c, active ? GOLD : PANEL, active ? GOLD : FRAME, 8));
			button.setSelected(active);
			int color = active ? BACKGROUND : TEXT;
			((TagForce3Icons.Glyph)((LinearLayout)button).getChildAt(0)).setColor(color);
			((TextView)((LinearLayout)button).getChildAt(1)).setTextColor(color);
		}
		rows.removeAllViews();
		refreshers.clear();
		selected = null;
		switch (next) {
			case DISPLAY -> display();
			case DUEL -> duel();
			case PROGRESS -> progress();
			case SYSTEM -> system();
		}
		int row = Math.min(tabRow[next.ordinal()], rows.getChildCount() - 1);
		if (row >= 0) select((Row)rows.getChildAt(row), false);
		int y = tabScroll[next.ordinal()];
		scroll.scrollTo(0, 0);
		scroll.post(() -> scroll.scrollTo(0, y));
		refresh();
	}

	private void display() {
		toggle(Shape.FIELD, R.string.tagforce_duo_field, R.string.tagforce_duo_field_help, features::duoField, features::setDuoField, () -> true);
		segments(Shape.TEXT, R.string.tagforce_text_size, R.string.tagforce_text_size_help,
			new int[] {R.string.tagforce_text_normal, R.string.tagforce_text_large},
			() -> features.largeText() ? 1 : 0, v -> features.setLargeText(v == 1), v -> true);
		segments(Shape.FPS, R.string.tagforce_fps, R.string.tagforce_fps_help,
			new int[] {R.string.tagforce_fps_original, R.string.tagforce_fps_60},
			() -> features.fps60() && TagForce3Profile.fps60Supported(features.duelSpeed()) ? 1 : 0, v -> features.setFps60(v == 1),
			v -> v == 0 || TagForce3Profile.fps60Supported(features.duelSpeed()));
		language();
	}

	/** Automatic (the game's own language) or one of the five languages of the disc, named in their own language. */
	private void language() {
		Context c = getContext();
		TagForce3Data.Language[] choices = TagForce3Data.Language.CHOICES;
		String[] labels = new String[choices.length];
		for (int i = 0; i < choices.length; i++) labels[i] = choices[i] == null ? c.getString(R.string.tagforce_language_auto) : choices[i].name;
		Row row = segmentsText(Shape.LANGUAGE, R.string.tagforce_language, R.string.tagforce_language_help, labels,
			features::languageChoice, features::setLanguageChoice, v -> true);
		TextView value = label(c, 13, TEXT, false);
		value.setLineSpacing(0, 1.1f);
		value.setPadding(dp(c, 36), dp(c, 4), 0, 0);
		row.addView(value, new LayoutParams(-1, -2));
		refreshers.add(() -> {
			String text = features.languageStatus();
			if (!text.contentEquals(value.getText())) value.setText(text);
		});
	}

	private void duel() {
		segments(Shape.SPEED, R.string.tagforce_tempo, R.string.tagforce_tempo_help,
			new int[] {R.string.tagforce_speed_1, R.string.tagforce_speed_2, R.string.tagforce_speed_4},
			() -> switch (features.duelSpeed()) { case 2 -> 1; case 4 -> 2; default -> 0; },
			v -> features.setDuelSpeed(v == 2 ? 4 : v == 1 ? 2 : 1), v -> true);
		option(Shape.DRAW, Option.AUTO_DRAW, R.string.tagforce_option_auto_draw, R.string.tagforce_option_auto_draw_help, null);
		option(Shape.ANIMATION, Option.CARD_ANIMATION, R.string.tagforce_option_animation, R.string.tagforce_option_animation_help,
			new int[] {R.string.tagforce_value_slow, R.string.tagforce_value_normal, R.string.tagforce_value_fast,
				R.string.tagforce_value_very_fast});
		option(Shape.EFFECTS, Option.DUEL_EFFECTS, R.string.tagforce_option_effects, R.string.tagforce_option_effects_help, null);
		option(Shape.MESSAGE, Option.MESSAGE_SPEED, R.string.tagforce_option_messages, R.string.tagforce_option_messages_help,
			new int[] {R.string.tagforce_value_slow, R.string.tagforce_value_normal, R.string.tagforce_value_fast});
		option(Shape.CONFIRM, Option.CONFIRM_ACTIVATION, R.string.tagforce_option_confirm, R.string.tagforce_option_confirm_help, null);
		option(Shape.PLACEMENT, Option.MANUAL_PLACEMENT, R.string.tagforce_option_placement, R.string.tagforce_option_placement_help,
			new int[] {R.string.tagforce_value_auto, R.string.tagforce_value_manual});
		option(Shape.DESTINY, Option.DESTINY_DRAW, R.string.tagforce_option_destiny, R.string.tagforce_option_destiny_help, null);
	}

	/** Order of Design_0.3.1_Spielhilfen: one-shot functions and switches first, then the multipliers. */
	private void progress() {
		String[] factorText = new String[FACTORS.length];
		for (int i = 0; i < FACTORS.length; i++) factorText[i] = "×" + FACTORS[i];
		action(Shape.FRIEND, R.string.tagforce_friend_all, R.string.tagforce_friend_all_help, R.string.tagforce_run,
			features::maxFriendshipAll, true);
		action(Shape.CARDS, R.string.tagforce_collect_three, R.string.tagforce_collect_help, R.string.tagforce_run,
			features::fillMissing, true);
		toggle(Shape.BANLIST, R.string.tagforce_banlist, R.string.tagforce_banlist_help, features::banlistLifted,
			features::setBanlistLifted, features::ready);
		action(Shape.BOOSTER, R.string.tagforce_booster_unlock, R.string.tagforce_booster_help, R.string.tagforce_run,
			features::unlockBoosters, true);
		toggle(Shape.BOOSTER, R.string.tagforce_booster_speed, R.string.tagforce_booster_speed_help, features::fastBoosters,
			features::setFastBoosters, () -> true);
		segmentsText(Shape.DP, R.string.tagforce_dp_multiplier, R.string.tagforce_dp_multiplier_help, factorText,
			() -> index(FACTORS, features.dpFactor()), v -> features.setDpFactor(FACTORS[v]), v -> true);
		action(Shape.DP, R.string.tagforce_max_dp, R.string.tagforce_max_dp_help, R.string.tagforce_run, features::maxDp, true);
		segmentsText(Shape.FRIEND, R.string.tagforce_friend_multiplier, R.string.tagforce_friend_help, factorText,
			() -> index(FACTORS, features.friendFactor()), v -> features.setFriendFactor(FACTORS[v]), v -> true);
	}

	private void system() {
		Context c = getContext();
		info(Shape.SAVE, R.string.tagforce_savedata, R.string.tagforce_savedata_help, R.string.tagforce_savedata_where);
		action(Shape.RESET, R.string.tagforce_reset_settings, R.string.tagforce_reset_settings_help, R.string.tagforce_reset,
			features::resetSettings, false);
		Row version = new Row(Shape.INFO, R.string.tagforce_version, R.string.tagforce_version_help, true);
		TextView value = label(c, 14, TEXT, false);
		value.setLineSpacing(0, 1.1f);
		version.control.addView(value, new LayoutParams(-1, -2));
		refreshers.add(() -> {
			String text = features.versionInfo();
			if (!text.contentEquals(value.getText())) value.setText(text);
		});
		updater();
		toggle(Shape.UPDATE, R.string.tagforce_update_auto, R.string.tagforce_update_auto_help, features::autoUpdate,
			features::setAutoUpdate, () -> true);
	}

	/**
	 * The updater in one row: versions, state (progress in percent while downloading), the buttons that fit
	 * the state, and the release notes below on request. Installing needs a second tap within four seconds,
	 * after the reminder to save in the game.
	 */
	private void updater() {
		Context c = getContext();
		Row row = new Row(Shape.UPDATE, R.string.tagforce_update, R.string.tagforce_update_help, true);
		TextView versions = label(c, 14, TEXT, false);
		row.control.setOrientation(VERTICAL);
		row.control.setGravity(Gravity.START);
		row.control.addView(versions, new LayoutParams(-1, -2));
		TextView message = label(c, 13, MUTED, false);
		message.setLineSpacing(0, 1.1f);
		message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
		LayoutParams messageParams = new LayoutParams(-1, -2);
		messageParams.topMargin = dp(c, 2);
		row.control.addView(message, messageParams);
		LinearLayout buttons = row(c);
		LayoutParams buttonsParams = new LayoutParams(-1, -2);
		buttonsParams.topMargin = dp(c, 6);
		row.control.addView(buttons, buttonsParams);
		TextView notes = label(c, 13, TEXT, false);
		notes.setLineSpacing(0, 1.1f);
		notes.setVisibility(GONE);
		LayoutParams notesParams = new LayoutParams(-1, -2);
		notesParams.topMargin = dp(c, 6);
		row.control.addView(notes, notesParams);
		long[] armed = {0};
		int[] bits = {TagForce3Updater.CHECK, TagForce3Updater.DOWNLOAD, TagForce3Updater.CANCEL, TagForce3Updater.INSTALL,
			TagForce3Updater.ALLOW, TagForce3Updater.NOTES, TagForce3Updater.LATER};
		int[] texts = {R.string.tagforce_update_check, R.string.tagforce_update_download, R.string.tagforce_cancel,
			R.string.tagforce_update_install, R.string.tagforce_update_allow, R.string.tagforce_update_notes, R.string.tagforce_update_later};
		TextView[] chips = new TextView[bits.length];
		for (int i = 0; i < bits.length; i++) {
			int bit = bits[i], text = texts[i];
			TextView chip = chip(c, c.getString(text), () -> {});
			chip.setSingleLine(true);
			chip.setOnClickListener(v -> {
				select(row);
				if (bit == TagForce3Updater.NOTES) {
					notes.setVisibility(notes.getVisibility() == VISIBLE ? GONE : VISIBLE);
				} else if (bit == TagForce3Updater.INSTALL && SystemClock.uptimeMillis() - armed[0] > CONFIRM_MS) {
					armed[0] = SystemClock.uptimeMillis();
					chip.postDelayed(this::refresh, CONFIRM_MS + 50);
				} else {
					armed[0] = 0;
					features.updateAction(bit);
				}
				refresh();
			});
			LayoutParams params = new LayoutParams(-2, dp(c, 40));
			params.rightMargin = dp(c, 8);
			buttons.addView(chip, params);
			chips[i] = chip;
		}
		refreshers.add(() -> {
			String installed = features.updateVersions();
			if (!installed.contentEquals(versions.getText())) versions.setText(installed);
			int actions = features.updateActions();
			boolean allowed = features.updateAllowed();
			boolean confirming = (actions & TagForce3Updater.INSTALL) != 0 && SystemClock.uptimeMillis() - armed[0] <= CONFIRM_MS;
			String state = !allowed && (actions & (TagForce3Updater.CHECK | TagForce3Updater.DOWNLOAD | TagForce3Updater.INSTALL)) != 0
				? c.getString(R.string.tagforce_update_duel) : confirming ? c.getString(R.string.tagforce_update_confirm) : features.updateMessage();
			if (!state.contentEquals(message.getText())) message.setText(state);
			String notesText = features.updateNotes();
			if (!notesText.contentEquals(notes.getText())) notes.setText(notesText);
			if ((actions & TagForce3Updater.NOTES) == 0) notes.setVisibility(GONE);
			for (int i = 0; i < chips.length; i++) {
				boolean shown = (actions & bits[i]) != 0;
				chips[i].setVisibility(shown ? VISIBLE : GONE);
				boolean needsCalm = bits[i] == TagForce3Updater.CHECK || bits[i] == TagForce3Updater.DOWNLOAD || bits[i] == TagForce3Updater.INSTALL;
				chips[i].setEnabled(!needsCalm || allowed);
				String label = c.getString(bits[i] == TagForce3Updater.INSTALL && confirming ? R.string.tagforce_confirm_short
					: bits[i] == TagForce3Updater.NOTES && notes.getVisibility() == VISIBLE ? R.string.tagforce_update_notes_hide : texts[i]);
				if (!label.contentEquals(chips[i].getText())) chips[i].setText(label);
			}
			buttons.setVisibility(actions == 0 ? GONE : VISIBLE);
		});
	}

	// --- Rows ---

	/**
	 * One setting: icon, title and the control on the right, or below the title for wide controls (four
	 * or more choices). Touching it shows its help below.
	 */
	private final class Row extends LinearLayout {
		final int title, help;
		final TagForce3Icons.Glyph icon;
		final TextView label;
		final LinearLayout control;

		Row(Shape shape, int title, int help) {
			this(shape, title, help, false);
		}

		Row(Shape shape, int title, int help, boolean stacked) {
			super(TagForce3SettingsView.this.getContext());
			Context c = getContext();
			this.title = title;
			this.help = help;
			setOrientation(VERTICAL);
			setMinimumHeight(dp(c, 54));
			setGravity(Gravity.CENTER_VERTICAL);
			int pad = dp(c, 8);
			setPadding(pad, dp(c, 4), pad, dp(c, stacked ? 8 : 4));
			LinearLayout line = row(c);
			line.setGravity(Gravity.CENTER_VERTICAL);
			line.setMinimumHeight(dp(c, 46));
			icon = new TagForce3Icons.Glyph(c, shape, FRAME);
			line.addView(icon, new LayoutParams(dp(c, 26), dp(c, 26)));
			label = label(c, 16, TEXT, true);
			label.setText(title);
			label.setMaxLines(3);
			label.setEllipsize(TextUtils.TruncateAt.END);
			LayoutParams labelParams = new LayoutParams(0, -2, 1);
			labelParams.leftMargin = dp(c, 10);
			labelParams.rightMargin = dp(c, 8);
			line.addView(label, labelParams);
			control = row(c);
			control.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
			addView(line, new LayoutParams(-1, -2));
			if (stacked) {
				LayoutParams below = new LayoutParams(-1, -2);
				below.leftMargin = dp(c, 36);
				addView(control, below);
			} else {
				line.addView(control, new LayoutParams(-2, -2));
			}
			setOnClickListener(v -> select(this));
			setBackground(box(c, ROW, FRAME, 8));
			LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
			params.bottomMargin = dp(c, 5);
			rows.addView(this, params);
		}
	}

	private void select(Row row) { select(row, true); }

	/** Highlights the row and explains it below; reveal scrolls it fully into view (a touch, not a restore). */
	private void select(Row row, boolean reveal) {
		Context c = getContext();
		if (selected != null && selected != row) {
			selected.setBackground(box(c, ROW, FRAME, 8));
			selected.icon.setColor(FRAME);
		}
		selected = row;
		row.setBackground(box(c, SELECTED_ROW, GOLD, 8));
		tabRow[tab.ordinal()] = Math.max(0, rows.indexOfChild(row));
		row.icon.setColor(GOLD);
		android.text.SpannableStringBuilder info = new android.text.SpannableStringBuilder(c.getString(row.title));
		info.setSpan(new android.text.style.ForegroundColorSpan(GOLD), 0, info.length(), 0);
		info.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, info.length(), 0);
		info.append(" – ").append(c.getString(row.help));
		infoText.setText(info);
		infoText.setContentDescription(info.toString());
		if (reveal) {
			row.post(() -> scroll.requestChildRectangleOnScreen(row, new android.graphics.Rect(0, 0, row.getWidth(), row.getHeight()), false));
		}
	}

	private void toggle(Shape shape, int title, int help, java.util.function.BooleanSupplier get,
			java.util.function.Consumer<Boolean> set, java.util.function.BooleanSupplier enabled) {
		Row row = new Row(shape, title, help);
		Context c = getContext();
		Switch control = new Switch(c);
		control.setOnClickListener(v -> {
			select(row);
			if (!control.isEnabled()) return;
			set.accept(!get.getAsBoolean());
			refresh();
		});
		row.control.addView(control, new LayoutParams(dp(c, 104), dp(c, 40)));
		refreshers.add(() -> {
			control.setState(get.getAsBoolean());
			control.setEnabled(enabled.getAsBoolean());
			control.setContentDescription(c.getString(title) + ": " + c.getString(get.getAsBoolean() ? R.string.tagforce_on : R.string.tagforce_off));
		});
	}

	private void segments(Shape shape, int title, int help, int[] labels, IntSupplier get, IntConsumer set, IntPredicate enabled) {
		String[] text = new String[labels.length];
		for (int i = 0; i < labels.length; i++) text[i] = getContext().getString(labels[i]);
		segmentsText(shape, title, help, text, get, set, enabled);
	}

	private Row segmentsText(Shape shape, int title, int help, String[] labels, IntSupplier get, IntConsumer set, IntPredicate enabled) {
		boolean stacked = labels.length >= 4;
		Row row = new Row(shape, title, help, stacked);
		Context c = getContext();
		LinearLayout group = row(c);
		group.setBackground(box(c, INSET, FRAME, 8));
		int pad = dp(c, 2);
		group.setPadding(pad, pad, pad, pad);
		TextView[] cells = new TextView[labels.length];
		for (int i = 0; i < labels.length; i++) {
			int value = i;
			TextView cell = label(c, 14, TEXT, true);
			cell.setText(labels[i]);
			cell.setGravity(Gravity.CENTER);
			cell.setMinWidth(dp(c, stacked ? 0 : 58));
			if (stacked) {
				// Equal cells: long names (Français, Italiano) shrink to fit one line (needs maxLines, not singleLine).
				cell.setMaxLines(1);
				cell.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
			} else {
				cell.setSingleLine(true);
			}
			cell.setPadding(dp(c, 8), 0, dp(c, 8), 0);
			cell.setOnClickListener(v -> {
				select(row);
				if (!enabled.test(value) || value == get.getAsInt()) return;
				set.accept(value);
				refresh();
			});
			group.addView(cell, stacked ? new LayoutParams(0, dp(c, 38), 1) : new LayoutParams(-2, dp(c, 38)));
			cells[i] = cell;
		}
		row.control.addView(group, stacked ? new LayoutParams(-1, -2) : new LayoutParams(-2, -2));
		refreshers.add(() -> {
			int current = get.getAsInt();
			for (int i = 0; i < cells.length; i++) {
				boolean on = i == current, allowed = enabled.test(i);
				cells[i].setBackground(on ? box(c, GOLD, GOLD, 6) : null);
				cells[i].setTextColor(on ? BACKGROUND : allowed ? TEXT : 0xFF5D6F8E);
				cells[i].setEnabled(allowed);
				cells[i].setSelected(on);
				cells[i].setContentDescription(c.getString(title) + ": " + labels[i]
					+ (allowed ? "" : " · " + c.getString(R.string.tagforce_not_available)));
			}
		});
		return row;
	}

	/** A game option of the loaded save: two values as a switch, more as segments. */
	private void option(Shape shape, Option option, int title, int help, int[] labels) {
		if (labels == null) {
			toggle(shape, title, help, () -> features.gameOption(option) == 1,
				on -> features.setGameOption(option, on ? 1 : 0), () -> features.gameOption(option) >= 0);
		} else {
			segments(shape, title, help, labels, () -> features.gameOption(option), v -> features.setGameOption(option, v),
				v -> features.gameOption(option) >= 0);
		}
	}

	/** A one-shot action. Actions that change the save need a second tap within four seconds. */
	private void action(Shape shape, int title, int help, int buttonText, Runnable run, boolean needsSave) {
		Row row = new Row(shape, title, help);
		Context c = getContext();
		long[] armed = {0};
		TextView button = chip(c, c.getString(buttonText), () -> {});
		// "Ausführen" as in the design: gold edge on navy (also in the fallback the chip stays as it was).
		if (GX) button.setBackground(TagForce3Gx.states(c, TagForce3Gx.outline(c, GOLD, 8), 8));
		button.setOnClickListener(v -> {
			select(row);
			long now = SystemClock.uptimeMillis();
			if (now - armed[0] <= CONFIRM_MS) {
				armed[0] = 0;
				button.setText(buttonText);
				run.run();
				refresh();
			} else {
				armed[0] = now;
				button.setText(R.string.tagforce_confirm_short);
				button.postDelayed(() -> {
					if (SystemClock.uptimeMillis() - armed[0] >= CONFIRM_MS) button.setText(buttonText);
				}, CONFIRM_MS + 50);
			}
		});
		row.control.addView(button, new LayoutParams(-2, dp(c, 40)));
		if (needsSave) refreshers.add(() -> button.setEnabled(features.ready() && !features.busy()));
	}

	/** A line of information with an optional value on the right. */
	private Row info(Shape shape, int title, int help, int value) {
		Row row = new Row(shape, title, help, true);
		TextView text = label(getContext(), 14, MUTED, false);
		if (value != 0) text.setText(value);
		row.control.addView(text, new LayoutParams(-1, -2));
		return row;
	}

	private static int index(int[] values, int value) {
		for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
		return 0;
	}

	static TextView chip(Context c, String text, Runnable action) {
		TextView chip = label(c, 15, TEXT, true);
		chip.setText(text);
		chip.setGravity(Gravity.CENTER);
		chip.setPadding(dp(c, 12), 0, dp(c, 12), 0);
		chip.setMinWidth(dp(c, 44));
		chip.setBackground(TagForce3Gx.states(c, box(c, GX ? TagForce3Gx.NAVY : 0xFF17346A, FRAME, 8), 8));
		chip.setTextColor(new android.content.res.ColorStateList(new int[][] {{-android.R.attr.state_enabled}, {}},
			new int[] {GX ? TagForce3Gx.OFF : 0xFF6F82A3, TEXT}));
		chip.setClickable(true);
		chip.setFocusable(true);
		chip.setOnClickListener(v -> action.run());
		return chip;
	}

	/** The shared frame of all panels, rows and buttons (TagForce3Gx.box: GX frame or the old rounded box). */
	static android.graphics.drawable.Drawable box(Context c, int fill, int stroke, int radius) {
		return TagForce3Gx.box(c, fill, stroke, radius);
	}

	/** On/off switch drawn like the design: state text on the track, round knob at the side. */
	private static final class Switch extends View {
		private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG),
			text = new Paint(Paint.ANTI_ALIAS_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final RectF bounds = new RectF();
		private final String on, off;
		private boolean state;

		Switch(Context c) {
			super(c);
			on = c.getString(R.string.tagforce_on);
			off = c.getString(R.string.tagforce_off);
			frame.setStyle(Paint.Style.STROKE);
			frame.setColor(FRAME);
			frame.setStrokeWidth(Math.max(1, dp(c, 1)));
			text.setTextAlign(Paint.Align.CENTER);
			text.setTypeface(GX ? TagForce3Gx.strongFace() : Typeface.DEFAULT_BOLD);
			text.setTextSize(dp(c, 14));
			glow.setStyle(Paint.Style.STROKE);
			glow.setStrokeWidth(dp(c, 4));
			setClickable(true);
			setFocusable(true);
		}

		void setState(boolean value) {
			if (value == state) return;
			state = value;
			invalidate();
		}

		@Override public void setEnabled(boolean enabled) {
			if (enabled == isEnabled()) return;
			super.setEnabled(enabled);
			invalidate();
		}

		@Override protected void onDraw(Canvas canvas) {
			// Compact track (twice its height) on the left, the state text to its right.
			Context c = getContext();
			float h = getHeight(), trackH = Math.min(h, dp(c, 28)), trackW = trackH * 2f;
			float top = (h - trackH) / 2f, r = trackH / 2f;
			bounds.set(0, top, trackW, top + trackH);
			bounds.inset(1, 1);
			if (GX) {
				// GX: gold gradient track with a faint halo when on; dark track with a cyan edge when off.
				if (isEnabled() && state) {
					glow.setColor(0x40FFCC3E);
					canvas.drawRoundRect(bounds, r, r, glow);
					track.setShader(new android.graphics.LinearGradient(0, bounds.top, 0, bounds.bottom, TagForce3Gx.GOLD_HI,
						TagForce3Gx.GOLD_LO, android.graphics.Shader.TileMode.CLAMP));
				} else {
					track.setShader(null);
					track.setColor(isEnabled() ? 0xFF0B1A3C : 0xFF060D1E);
				}
				canvas.drawRoundRect(bounds, r, r, track);
				frame.setColor(!isEnabled() ? 0xFF22385C : state ? TagForce3Gx.GOLD_EDGE : FRAME);
				canvas.drawRoundRect(bounds, r, r, frame);
			} else {
				track.setColor(!isEnabled() ? 0xFF0A1428 : state ? ON : 0xFF5A6A88);
				canvas.drawRoundRect(bounds, r, r, track);
				if (!state) canvas.drawRoundRect(bounds, r, r, frame);
			}
			float knobRadius = r - dp(c, 4);
			float cx = state ? trackW - r : r;
			knob.setColor(isEnabled() ? 0xFFFFFFFF : 0xFF6F82A3);
			canvas.drawCircle(cx, top + r, knobRadius, knob);
			text.setColor(isEnabled() ? (GX && state ? TagForce3Gx.GOLD_HI : TEXT) : 0xFF5D6F8E);
			text.setTextAlign(Paint.Align.LEFT);
			canvas.drawText(state ? on : off, trackW + dp(c, 10), h / 2f - (text.descent() + text.ascent()) / 2, text);
		}
	}
}
