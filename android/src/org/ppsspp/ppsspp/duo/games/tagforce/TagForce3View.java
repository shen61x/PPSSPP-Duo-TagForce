// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.ppsspp.ppsspp.R;

/** A single card sheet between the LP bar and fixed duel information. */
final class TagForce3View extends FrameLayout {
	// Dark blue Tag Force panels with a thin light blue frame.
	static final int BACKGROUND = 0xFF081226;
	static final int PANEL = 0xFF10224A;
	static final int INSET = 0xFF0B1834;
	static final int BORDER = 0xFF4F7FC0;
	static final int TEXT = 0xFFF2F5FC;
	static final int MUTED = 0xFFB3C3DD;
	static final int GOLD = 0xFFFFD84A;
	static final int NAME = 0xFFFFE15A;
	static final int TYPE = 0xFF7CE38A;
	static final int OWN = 0xFF4FE3D8;
	static final int OPPONENT = 0xFFFF6B88;
	static final int UP = 0xFF6FE8FF;
	static final int DOWN = 0xFFFF8A6A;
	private static final int[] PHASES = {
		R.string.tagforce_phase_draw, R.string.tagforce_phase_standby, R.string.tagforce_phase_main1,
		R.string.tagforce_phase_battle, R.string.tagforce_phase_main2, R.string.tagforce_phase_end
	};
	private final LinearLayout main;
	private final TagForce3Hub hub;
	private final FrameLayout pages, zoom;
	private boolean ready, inDuel;
	private final ImageView zoomArt;
	private final TagForce3CardView card;
	private final LinearLayout settings;
	private final TextView tempo;
	private final TextView own, opponent, turn, phase, active, banner;
	private int shownMessage = -1;

	/** openSettings opens the settings at a tab (-1: the last one); decks opens the deck database (area 0..3 of TagForce3Hub, -1: the last one). */
	TagForce3View(Context c, java.util.function.IntConsumer openSettings, java.util.function.IntConsumer decks, Runnable nextSpeed,
			boolean largeText) {
		super(c);
		setBackgroundColor(BACKGROUND);
		main = column(c);
		int gap = dp(c, 4);
		main.setPadding(gap, gap, gap, gap);
		addView(main, new LayoutParams(-1, -1));

		// LP bar with the two quick controls in the middle; the card sheet gets the rest of the height.
		LinearLayout lp = row(c);
		lp.setGravity(Gravity.CENTER_VERTICAL);
		lp.setBackground(surface(c, PANEL));
		lp.setPadding(dp(c, 10), dp(c, 2), dp(c, 6), dp(c, 2));
		own = lp(lp, R.string.tagforce_own_lp, OWN, Gravity.START);
		settings = row(c);
		settings.setGravity(Gravity.CENTER);
		settings.addView(new TagForce3Icons.Glyph(c, TagForce3Icons.Shape.SETTINGS, TEXT), new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)));
		settings.setBackground(TagForce3SettingsView.chip(c, "", () -> {}).getBackground());
		settings.setContentDescription(c.getString(R.string.tagforce_settings));
		settings.setClickable(true);
		settings.setFocusable(true);
		settings.setOnClickListener(v -> openSettings.accept(-1));
		lp.addView(settings, new LinearLayout.LayoutParams(dp(c, 52), dp(c, 46)));
		tempo = TagForce3SettingsView.chip(c, c.getString(R.string.tagforce_tempo), nextSpeed);
		tempo.setSingleLine(true);
		LinearLayout.LayoutParams tempoParams = new LinearLayout.LayoutParams(-2, dp(c, 46));
		tempoParams.leftMargin = gap;
		lp.addView(tempo, tempoParams);
		opponent = lp(lp, R.string.tagforce_opponent_lp, OPPONENT, Gravity.END);
		main.addView(lp, new LinearLayout.LayoutParams(-1, -2));

		banner = label(c, 14, MUTED, false);
		banner.setGravity(Gravity.CENTER);
		banner.setPadding(0, dp(c, 3), 0, 0);
		banner.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
		main.addView(banner, new LinearLayout.LayoutParams(-1, -2));
		card = new TagForce3CardView(c, this::showZoom, largeText);
		card.setBackground(surface(c, PANEL));
		LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, 0, 1);
		cardParams.topMargin = gap;
		main.addView(card, cardParams);

		LinearLayout footer = row(c);
		footer.setGravity(Gravity.CENTER_VERTICAL);
		footer.setBackground(surface(c, PANEL));
		footer.setPadding(dp(c, 10), dp(c, 5), dp(c, 10), dp(c, 5));
		turn = footer(footer, 1f, Gravity.START);
		phase = footer(footer, 1.3f, Gravity.CENTER);
		active = footer(footer, 1f, Gravity.END);
		LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
		footerParams.topMargin = gap;
		main.addView(footer, footerParams);

		// Main menu outside duels (TagForce3Hub, Design_0.3.1_Hauptmenue). A duel brings back the card sheet.
		hub = new TagForce3Hub(c, openSettings, decks);
		addView(hub, new LayoutParams(-1, -1));
		hub.setVisibility(GONE);

		pages = new FrameLayout(c);
		pages.setBackgroundColor(BACKGROUND);
		addView(pages, new LayoutParams(-1, -1));
		pages.setVisibility(GONE);

		zoom = new FrameLayout(c);
		zoom.setBackgroundColor(BACKGROUND);
		zoomArt = new ImageView(c);
		zoomArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
		zoomArt.setContentDescription(c.getString(R.string.tagforce_close_zoom));
		zoomArt.setOnClickListener(v -> closeZoom());
		zoom.addView(zoomArt, new FrameLayout.LayoutParams(-1, -1));
		Button close = button(c, R.string.tagforce_back, this::closeZoom);
		FrameLayout.LayoutParams back = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
		back.setMargins(gap, gap, gap, gap);
		zoom.addView(close, back);
		addView(zoom, new LayoutParams(-1, -1));
		zoom.setVisibility(GONE);

		available(false);
		message(0);
		duel(null, false);
	}

	private void hubState() {
		Context c = getContext();
		String text = c.getString(ready ? R.string.tagforce_hub_ready : shownMessage > 0 ? shownMessage : R.string.tagforce_disc_loading);
		hub.state(ready, text, null);
	}

	void cardBack(Bitmap image) { hub.cardBack(image); }

	boolean wantsCardBack() { return hub.getVisibility() == VISIBLE && !hub.hasCardBack(); }

	private TextView lp(LinearLayout bar, int heading, int color, int gravity) {
		Context c = getContext();
		LinearLayout block = column(c);
		TextView caption = label(c, 12, MUTED, false);
		caption.setText(heading);
		caption.setGravity(gravity);
		TextView value = label(c, 28, color, true);
		value.setGravity(gravity);
		value.setIncludeFontPadding(false);
		block.addView(caption, new LinearLayout.LayoutParams(-1, -2));
		block.addView(value, new LinearLayout.LayoutParams(-1, -2));
		bar.addView(block, new LinearLayout.LayoutParams(0, -2, 1));
		return value;
	}

	private TextView footer(LinearLayout line, float weight, int gravity) {
		TextView value = label(getContext(), 15, GOLD, true);
		value.setGravity(gravity | Gravity.CENTER_VERTICAL);
		value.setSingleLine(true);
		value.setEllipsize(android.text.TextUtils.TruncateAt.END);
		line.addView(value, new LinearLayout.LayoutParams(0, -2, weight));
		return value;
	}

	void available(boolean ready) {
		this.ready = ready;
		hubState();
		layoutScreens();
		if (settings.isEnabled() == ready) return;
		settings.setEnabled(ready);
		settings.setAlpha(ready ? 1f : 0.45f);
		tempo.setEnabled(ready);
	}

	/** Duel speed (and 60 fps) on the quick button; note: a string shown with it (why it does not apply) or 0. */
	void speed(int speed, boolean fps60, int note) {
		Context c = getContext();
		String text = c.getString(fps60 ? R.string.tagforce_tempo_short_60 : R.string.tagforce_tempo_short, speed);
		if (note != 0) text += " · " + c.getString(note);
		hub.speed(c.getString(R.string.tagforce_hub_speed, speed,
			c.getString(fps60 ? R.string.tagforce_fps_60 : R.string.tagforce_fps_original)) + (note != 0 ? " · " + c.getString(note) : ""));
		if (text.contentEquals(tempo.getText())) return;
		tempo.setText(text);
		tempo.setContentDescription(c.getString(R.string.tagforce_tempo_value, speed,
			c.getString(speed == 1 ? R.string.tagforce_tempo_original : R.string.tagforce_tempo_faster)));
	}

	void duel(TagForce3Profile.Duel duel, boolean paused) {
		Context c = getContext();
		inDuel = duel != null;
		layoutScreens();
		setText(own, duel == null ? "—" : Integer.toString(duel.ownLp));
		setText(opponent, duel == null ? "—" : Integer.toString(duel.opponentLp));
		setText(turn, duel == null || duel.turn == 0 ? c.getString(R.string.tagforce_turn_unknown)
			: c.getString(R.string.tagforce_turn, duel.turn));
		int phaseLabel = duel == null ? R.string.tagforce_ready : duel.finished() ? R.string.tagforce_duel_finished
			: duel.phase >= 0 && duel.phase < PHASES.length
			? PHASES[duel.phase] : R.string.tagforce_phase_unknown;
		String phaseText = c.getString(phaseLabel);
		if (paused) phaseText += " · " + c.getString(R.string.tagforce_paused);
		else if (duel != null && duel.cutscene) phaseText += " · " + c.getString(R.string.tagforce_sequence);
		setText(phase, phaseText);
		setText(active, duel == null || duel.finished() ? "" : c.getString(switch (duel.side) {
			case 0 -> R.string.tagforce_own_side;
			case 1 -> R.string.tagforce_opponent_side;
			default -> R.string.tagforce_unknown_side;
		}));
	}

	void message(int res) {
		if (res == shownMessage) return;
		shownMessage = res;
		hubState();
		banner.setOnClickListener(null);
		banner.setClickable(false);
		banner.setVisibility(res == 0 ? GONE : VISIBLE);
		if (res != 0) setText(banner, getContext().getString(res));
	}

	void retry(int res, Runnable action) {
		shownMessage = -1;
		banner.setVisibility(VISIBLE);
		setText(banner, getContext().getString(res));
		banner.setOnClickListener(v -> action.run());
		hub.state(false, getContext().getString(res), action);
	}

	void selection(int id) {
		card.select(id);
		if (pages.getVisibility() != VISIBLE) closeZoom();
	}
	void card(TagForce3Data.Card data) { card.bind(data); }
	void current(int id, int[] stats) { card.current(id, stats); }
	void cardUnavailable() { card.unavailable(); }
	void art(Bitmap image, int fallback) { card.art(image, fallback); }
	void setLargeText(boolean large) { card.setLargeText(large); }

	void showPage(View page) {
		closeZoom();
		pages.removeAllViews();
		if (page != null) pages.addView(page, new FrameLayout.LayoutParams(-1, -1));
		pages.setVisibility(page == null ? GONE : VISIBLE);
		layoutScreens();
	}

	View page() { return pages.getChildCount() > 0 ? pages.getChildAt(0) : null; }

	void hubVersion(String version) {
		hub.version(version);
	}

	void hubUpdate(String notice) {
		hub.update(notice);
	}

	/** A page covers everything; outside duels the start screen replaces the card sheet. */
	private void layoutScreens() {
		boolean page = pages.getVisibility() == VISIBLE;
		boolean showHub = !page && !inDuel;
		int hubState = showHub ? VISIBLE : GONE, mainState = page || showHub ? GONE : VISIBLE;
		if (hub.getVisibility() != hubState) hub.setVisibility(hubState);
		if (main.getVisibility() != mainState) main.setVisibility(mainState);
	}

	void showZoom(Bitmap image, String name) {
		zoomArt.setImageBitmap(image);
		zoomArt.setContentDescription(name + " · " + getContext().getString(R.string.tagforce_close_zoom));
		zoom.setVisibility(VISIBLE);
	}

	private void closeZoom() {
		zoom.setVisibility(GONE);
		zoomArt.setImageDrawable(null);
	}

	static LinearLayout column(Context c) {
		LinearLayout layout = new LinearLayout(c);
		layout.setOrientation(LinearLayout.VERTICAL);
		return layout;
	}

	static LinearLayout row(Context c) { return new LinearLayout(c); }

	static TextView label(Context c, int sp, int color, boolean bold) {
		TextView view = new TextView(c);
		view.setTextSize(sp);
		view.setTextColor(color);
		if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		return view;
	}

	static Button button(Context c, int title, Runnable action) {
		Button button = new Button(c);
		button.setAllCaps(false);
		button.setText(title);
		button.setTextSize(15);
		button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		button.setMinHeight(dp(c, 44));
		button.setMinimumHeight(dp(c, 44));
		button.setMinWidth(0);
		button.setMinimumWidth(0);
		button.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
		button.setStateListAnimator(null);
		android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
		states.addState(new int[] {-android.R.attr.state_enabled}, surface(c, INSET));
		states.addState(new int[] {android.R.attr.state_pressed}, surface(c, 0xFF2A4F8E));
		states.addState(new int[] {android.R.attr.state_focused}, surface(c, 0xFF1E3D73));
		states.addState(new int[] {}, surface(c, 0xFF17346A));
		button.setBackground(states);
		button.setTextColor(new android.content.res.ColorStateList(
			new int[][] {{-android.R.attr.state_enabled}, {}}, new int[] {0xFF6F82A3, TEXT}));
		button.setOnClickListener(v -> action.run());
		return button;
	}

	/** Visible, slim scroll bars in the frame colour (they stay on the lower screen, never fade out). */
	static void scrollbars(View view) {
		view.setVerticalScrollBarEnabled(true);
		view.setScrollbarFadingEnabled(false);
		view.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
		if (android.os.Build.VERSION.SDK_INT >= 29) {
			GradientDrawable thumb = new GradientDrawable();
			thumb.setColor(0xCC4F7FC0);
			thumb.setCornerRadius(dp(view.getContext(), 3));
			GradientDrawable track = new GradientDrawable();
			track.setColor(0x330B1834);
			track.setCornerRadius(dp(view.getContext(), 3));
			view.setVerticalScrollbarThumbDrawable(thumb);
			view.setVerticalScrollbarTrackDrawable(track);
			view.setScrollBarSize(dp(view.getContext(), 4));
		}
	}

	static int dp(Context c, int value) { return Math.round(c.getResources().getDisplayMetrics().density * value); }

	static GradientDrawable surface(Context c, int color) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(color);
		drawable.setCornerRadius(dp(c, 8));
		drawable.setStroke(Math.max(1, dp(c, 1)), BORDER);
		return drawable;
	}

	private static void setText(TextView view, String value) {
		if (!value.contentEquals(view.getText())) view.setText(value);
	}
}
