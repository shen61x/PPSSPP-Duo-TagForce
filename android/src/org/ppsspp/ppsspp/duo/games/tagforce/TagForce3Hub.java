// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import static org.ppsspp.ppsspp.duo.games.tagforce.TagForce3View.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;
import org.ppsspp.ppsspp.R;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Icons.Shape;

/**
 * Main menu on the lower screen outside duels (Design_0.3.1_Hauptmenue): version and status, the
 * "Deck-Rezepte" card (card backs from the disc, the four areas, "Öffnen"), the four settings tabs
 * and the duel speed. Native views and one drawn background; nothing animates.
 */
final class TagForce3Hub extends LinearLayout {
	/** Areas of the deck recipes, in the order of TagForce3DeckView's tabs. */
	static final int CHARACTERS = 0, ARCHETYPES = 1, OWN = 2, FAVORITES = 3;
	private static final int CYAN = 0xFF3FA4F0, PILL = 0xFF0E2350;
	private final TextView title, status, speed;
	private final CardPanel card;
	private final View[] buttons;
	private String version = "", notice = "";

	/** settings: tab 0..3; decks: area 0..3 or -1 for the area shown last. */
	TagForce3Hub(Context c, IntConsumer settings, IntConsumer decks) {
		super(c);
		setOrientation(VERTICAL);
		int gap = dp(c, 4);
		setPadding(gap * 2, gap * 2, gap * 2, gap * 2);

		LinearLayout head = row(c);
		head.setGravity(Gravity.CENTER_VERTICAL);
		title = label(c, 20, TEXT, true);
		title.setSingleLine(true);
		title.setEllipsize(TextUtils.TruncateAt.END);
		// A found update (TagForce3Updater, automatic check) shows quietly after the version; it opens Settings → System.
		title.setOnClickListener(v -> { if (!notice.isEmpty()) settings.accept(3); });
		title.setClickable(false);
		head.addView(title, new LayoutParams(0, -2, 1));
		status = label(c, 14, TYPE, true);
		status.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
		status.setSingleLine(true);
		status.setEllipsize(TextUtils.TruncateAt.END);
		status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
		head.addView(status, new LayoutParams(0, -2, 1));
		addView(head, new LayoutParams(-1, -2));

		card = new CardPanel(c);
		LinearLayout text = column(c);
		text.setGravity(Gravity.CENTER_VERTICAL);
		TextView heading = label(c, 30, GOLD, true);
		heading.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
		heading.setText(R.string.tagforce_deck_db);
		heading.setSingleLine(true);
		heading.setShadowLayer(dp(c, 4), 0, 0, 0x99FFB000);
		text.addView(heading, new LayoutParams(-1, -2));
		TextView subtitle = label(c, 15, TEXT, false);
		subtitle.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
		subtitle.setText(R.string.tagforce_deck_db_hub);
		subtitle.setMaxLines(2);
		text.addView(subtitle, new LayoutParams(-1, -2));
		int[][] areas = {{R.string.tagforce_db_characters, CHARACTERS}, {R.string.tagforce_db_archetypes, ARCHETYPES},
			{R.string.tagforce_db_own, OWN}, {R.string.tagforce_db_favorites, FAVORITES}};
		Shape[] icons = {Shape.PERSON, Shape.GROUP, Shape.MY_DECK, Shape.STAR};
		View[] pills = new View[4];
		for (int line = 0; line < 2; line++) {
			LinearLayout pillRow = row(c);
			for (int i = line * 2; i < line * 2 + 2; i++) {
				int area = areas[i][1];
				View pill = pill(c, icons[i], areas[i][0], i == 3 ? GOLD : TEXT, () -> decks.accept(area));
				LayoutParams params = new LayoutParams(0, dp(c, 40), 1);
				params.leftMargin = i % 2 == 0 ? 0 : gap * 2;
				pillRow.addView(pill, params);
				pills[i] = pill;
			}
			LayoutParams rowParams = new LayoutParams(-1, -2);
			rowParams.topMargin = gap * 2;
			text.addView(pillRow, rowParams);
		}
		TextView open = label(c, 18, BACKGROUND, true);
		open.setText(c.getString(R.string.tagforce_db_open) + "  ›");
		open.setGravity(Gravity.CENTER);
		open.setPadding(dp(c, 22), 0, dp(c, 22), 0);
		open.setBackground(goldPill(c));
		open.setClickable(true);
		open.setFocusable(true);
		open.setContentDescription(c.getString(R.string.tagforce_deck_db) + ": " + c.getString(R.string.tagforce_db_open));
		open.setOnClickListener(v -> decks.accept(-1));
		LayoutParams openParams = new LayoutParams(-2, dp(c, 46));
		openParams.gravity = Gravity.END;
		openParams.topMargin = gap * 3;
		text.addView(open, openParams);
		FrameLayout.LayoutParams textParams = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
		card.addView(text, textParams);
		card.text = text;
		card.setClickable(true);
		card.setOnClickListener(v -> decks.accept(-1));
		card.setContentDescription(c.getString(R.string.tagforce_deck_db));
		LayoutParams cardParams = new LayoutParams(-1, 0, 1);
		cardParams.topMargin = gap * 2;
		addView(card, cardParams);

		LinearLayout tiles = row(c);
		int[] titles = {R.string.tagforce_tab_display, R.string.tagforce_tab_duel, R.string.tagforce_tab_progress, R.string.tagforce_tab_system};
		Shape[] tileIcons = {Shape.DISPLAY, Shape.DUEL, Shape.WAND, Shape.SETTINGS};
		View[] tileViews = new View[4];
		for (int i = 0; i < 4; i++) {
			int tab = i;
			LinearLayout tile = column(c);
			tile.setGravity(Gravity.CENTER);
			tile.setBackground(TagForce3SettingsView.box(c, 0xFF10285A, CYAN, 10));
			tile.addView(new TagForce3Icons.Glyph(c, tileIcons[i], i == 2 ? GOLD : TEXT), new LayoutParams(dp(c, 32), dp(c, 32)));
			TextView name = label(c, 16, TEXT, true);
			name.setText(titles[i]);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.END);
			name.setGravity(Gravity.CENTER);
			tile.addView(name, new LayoutParams(-1, -2));
			tile.setClickable(true);
			tile.setFocusable(true);
			tile.setContentDescription(c.getString(R.string.tagforce_settings) + ": " + c.getString(titles[i]));
			tile.setOnClickListener(v -> settings.accept(tab));
			LayoutParams params = new LayoutParams(0, dp(c, 76), 1);
			params.leftMargin = i == 0 ? 0 : gap * 2;
			tiles.addView(tile, params);
			tileViews[i] = tile;
		}
		LayoutParams tilesParams = new LayoutParams(-1, -2);
		tilesParams.topMargin = gap * 2;
		addView(tiles, tilesParams);

		speed = label(c, 16, TEXT, true);
		speed.setGravity(Gravity.CENTER);
		speed.setSingleLine(true);
		speed.setEllipsize(TextUtils.TruncateAt.END);
		speed.setBackground(TagForce3SettingsView.box(c, 0xFF14286A, CYAN, 10));
		speed.setPadding(gap * 2, 0, gap * 2, 0);
		speed.setClickable(true);
		speed.setOnClickListener(v -> settings.accept(1));
		LayoutParams speedParams = new LayoutParams(-1, dp(c, 46));
		speedParams.topMargin = gap * 2;
		addView(speed, speedParams);

		buttons = new View[] {card, open, pills[0], pills[1], pills[2], pills[3], tileViews[0], tileViews[1], tileViews[2], tileViews[3], speed};
	}

	void version(String version) {
		this.version = version;
		showTitle();
	}

	/** "Update 0.5.1" after the version in gold, or "" for none. */
	void update(String notice) {
		if (notice.equals(this.notice)) return;
		this.notice = notice;
		showTitle();
	}

	private void showTitle() {
		android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(getContext().getString(R.string.tagforce_hub_title, version));
		if (!notice.isEmpty()) {
			int start = text.length();
			text.append("  · ").append(notice);
			text.setSpan(new android.text.style.ForegroundColorSpan(GOLD), start, text.length(), 0);
		}
		if (!text.toString().contentEquals(title.getText())) title.setText(text);
		title.setClickable(!notice.isEmpty());
		title.setContentDescription(text.toString());
	}

	/** Ready: verified disc and catalog. Otherwise the status says why and the buttons stay off. */
	void state(boolean ready, String text, Runnable retry) {
		String value = "● " + text;
		if (!value.contentEquals(status.getText())) status.setText(value);
		status.setTextColor(ready ? TYPE : MUTED);
		status.setOnClickListener(retry == null ? null : v -> retry.run());
		status.setClickable(retry != null);
		for (View button : buttons) {
			if (button.isEnabled() != ready) {
				button.setEnabled(ready);
				button.setAlpha(ready ? 1f : 0.45f);
			}
		}
	}

	void speed(String text) {
		if (!text.contentEquals(speed.getText())) speed.setText(text);
	}

	/** The game's card back (database/cardalbum.ehp, dmy_card00.gim); null keeps the drawn backs. */
	void cardBack(Bitmap image) { card.setBack(image); }

	boolean hasCardBack() { return card.back != null; }

	private static View pill(Context c, Shape shape, int title, int iconColor, Runnable action) {
		LinearLayout pill = row(c);
		pill.setGravity(Gravity.CENTER);
		android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
		states.addState(new int[] {android.R.attr.state_pressed}, TagForce3SettingsView.box(c, 0xFF2A4F8E, GOLD, 20));
		states.addState(new int[] {}, TagForce3SettingsView.box(c, PILL, CYAN, 20));
		pill.setBackground(states);
		pill.setPadding(dp(c, 8), 0, dp(c, 8), 0);
		pill.addView(new TagForce3Icons.Glyph(c, shape, iconColor), new LayoutParams(dp(c, 20), dp(c, 20)));
		TextView text = label(c, 14, TEXT, true);
		text.setText(title);
		text.setSingleLine(true);
		text.setEllipsize(TextUtils.TruncateAt.END);
		LayoutParams textParams = new LayoutParams(-2, -2);
		textParams.leftMargin = dp(c, 6);
		pill.addView(text, textParams);
		pill.setClickable(true);
		pill.setFocusable(true);
		pill.setContentDescription(c.getString(title));
		pill.setOnClickListener(v -> action.run());
		return pill;
	}

	private static android.graphics.drawable.Drawable goldPill(Context c) {
		android.graphics.drawable.GradientDrawable normal = new android.graphics.drawable.GradientDrawable(
			android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xFFFFE27A, 0xFFF2B21C});
		normal.setCornerRadius(dp(c, 23));
		normal.setStroke(Math.max(1, dp(c, 1)), 0xFFFFF0B0);
		android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable(
			android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xFFF2B21C, 0xFFD08A00});
		pressed.setCornerRadius(dp(c, 23));
		android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
		states.addState(new int[] {android.R.attr.state_pressed}, pressed);
		states.addState(new int[] {}, normal);
		return states;
	}

	/**
	 * The deck recipe card: dark blue gradient with a few light streaks, a blue and gold frame, three
	 * stacked card backs on the left and the text column on the right. Drawn once per layout.
	 */
	private static final class CardPanel extends FrameLayout {
		private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
			glow = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
		private final RectF box = new RectF(), cardRect = new RectF();
		private final Path path = new Path();
		private final Rect source = new Rect();
		private Bitmap back;
		View text;

		CardPanel(Context c) {
			super(c);
			setWillNotDraw(false);
			stroke.setStyle(Paint.Style.STROKE);
		}

		void setBack(Bitmap bitmap) {
			if (bitmap == back) return;
			back = bitmap;
			invalidate();
		}

		@Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
			// The text column takes the right 58 %, the card stack the rest.
			int width = r - l, height = b - t;
			if (text != null) {
				int left = Math.round(width * 0.42f), pad = dp(getContext(), 12);
				int w = Math.max(0, width - left - pad);
				text.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height - 2 * pad, MeasureSpec.AT_MOST));
				int top = Math.max(pad, (height - text.getMeasuredHeight()) / 2);
				text.layout(left, top, left + w, top + text.getMeasuredHeight());
			}
		}

		@Override protected void onMeasure(int widthSpec, int heightSpec) {
			setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
		}

		@Override protected void onDraw(Canvas canvas) {
			Context c = getContext();
			float w = getWidth(), h = getHeight(), r = dp(c, 16), line = Math.max(1, dp(c, 2));
			box.set(line, line, w - line, h - line);
			fill.setShader(new LinearGradient(0, 0, w, h, new int[] {0xFF0B1A44, 0xFF123272, 0xFF0A1838}, null, Shader.TileMode.CLAMP));
			canvas.drawRoundRect(box, r, r, fill);
			fill.setShader(null);
			// Light streaks: a few soft arcs, no animation.
			stroke.setStrokeWidth(dp(c, 2));
			int[] alphas = {0x50, 0x30, 0x22};
			for (int i = 0; i < 3; i++) {
				stroke.setShader(new LinearGradient(0, h, w, h * 0.4f, new int[] {0x003FA4F0, (alphas[i] << 24) | 0x6FE8FF, 0x003FA4F0},
					null, Shader.TileMode.CLAMP));
				path.reset();
				path.moveTo(w * 0.05f, h * (0.98f - i * 0.06f));
				path.quadTo(w * 0.55f, h * (0.62f - i * 0.08f), w * 1.02f, h * (0.30f + i * 0.05f));
				canvas.drawPath(path, stroke);
			}
			stroke.setShader(null);
			// Frame: gold on the left, light blue on the right.
			stroke.setStrokeWidth(line * 1.5f);
			stroke.setShader(new LinearGradient(0, 0, w, 0, new int[] {0xFFFFD84A, 0xFFE8C060, 0xFF3FA4F0, 0xFF6FE8FF},
				new float[] {0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
			canvas.drawRoundRect(box, r, r, stroke);
			stroke.setShader(null);
			drawCards(canvas, w, h);
			// Divider between the stack and the text.
			stroke.setStrokeWidth(Math.max(1, dp(c, 1)));
			stroke.setColor(0x553FA4F0);
			canvas.drawLine(w * 0.41f, h * 0.2f, w * 0.41f, h * 0.8f, stroke);
		}

		private void drawCards(Canvas canvas, float w, float h) {
			Context c = getContext();
			float cardH = Math.min(h * 0.62f, w * 0.30f / 0.69f), cardW = cardH * 0.69f;
			float cx = w * 0.21f, cy = h * 0.47f;
			// Soft gold glow under the stack.
			glow.setShader(new RadialGradient(cx, cy + cardH * 0.52f, cardW * 1.4f, new int[] {0x66FFC840, 0x00FFC840}, null,
				Shader.TileMode.CLAMP));
			canvas.drawOval(cx - cardW * 1.4f, cy + cardH * 0.38f, cx + cardW * 1.4f, cy + cardH * 0.66f, glow);
			float[] angles = {-16, -7, 4};
			float[] dx = {-cardW * 0.42f, -cardW * 0.18f, cardW * 0.10f};
			for (int i = 0; i < 3; i++) {
				canvas.save();
				canvas.translate(cx + dx[i], cy);
				canvas.rotate(angles[i]);
				cardRect.set(-cardW / 2, -cardH / 2, cardW / 2, cardH / 2);
				float radius = dp(c, 4);
				if (back != null) {
					source.set(0, 0, back.getWidth(), back.getHeight());
					canvas.save();
					path.reset();
					path.addRoundRect(cardRect, radius, radius, Path.Direction.CW);
					canvas.clipPath(path);
					canvas.drawBitmap(back, source, cardRect, image);
					canvas.restore();
				} else {
					fill.setShader(new LinearGradient(0, -cardH / 2, 0, cardH / 2, new int[] {0xFF3A2414, 0xFF120804}, null,
						Shader.TileMode.CLAMP));
					canvas.drawRoundRect(cardRect, radius, radius, fill);
					fill.setShader(new RadialGradient(0, 0, cardW * 0.45f, new int[] {0xFF000000, 0xFF6A3A18, 0x00000000}, null,
						Shader.TileMode.CLAMP));
					canvas.drawCircle(0, 0, cardW * 0.45f, fill);
					fill.setShader(null);
				}
				stroke.setStrokeWidth(Math.max(1, dp(c, 2)));
				stroke.setColor(i == 2 ? 0xFFFFD84A : 0xFFB8C8E8);
				canvas.drawRoundRect(cardRect, radius, radius, stroke);
				canvas.restore();
			}
		}
	}
}
