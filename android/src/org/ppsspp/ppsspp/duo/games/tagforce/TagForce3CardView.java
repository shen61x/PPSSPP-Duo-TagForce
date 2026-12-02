// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.ppsspp.ppsspp.R;

/**
 * Card sheet without page scrolling: name with attribute and level on top, type and printed ATK/DEF
 * below, then the square HD art on the left (about 45 %) and the text on the right. The text size
 * follows the text length; only an exceptionally long text scrolls inside its own column.
 */
final class TagForce3CardView extends LinearLayout {
	interface Zoom { void show(Bitmap bitmap, String name); }

	private final TextView title, type, stats, description, imageStatus;
	private final TagForce3Icons.Attribute attribute;
	private final TagForce3Icons.Level stars;
	private final FrameLayout imagePanel;
	private final ImageView art;
	private final FitText text;
	private int cardId = -1;
	private Bitmap bitmap;
	private TagForce3Data.Card bound;
	private int currentId;
	private int[] current;

	TagForce3CardView(Context context, Zoom zoom, boolean largeText) {
		super(context);
		setOrientation(VERTICAL);
		int pad = TagForce3View.dp(context, 6);
		setPadding(pad, pad, pad, pad);

		LinearLayout head = TagForce3View.row(context);
		head.setGravity(Gravity.CENTER_VERTICAL);
		title = TagForce3View.label(context, 20, TagForce3View.NAME, true);
		title.setMaxLines(2);
		title.setEllipsize(TextUtils.TruncateAt.END);
		head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
		stars = new TagForce3Icons.Level(context);
		LinearLayout.LayoutParams starParams = new LinearLayout.LayoutParams(-2, TagForce3View.dp(context, 18));
		starParams.leftMargin = TagForce3View.dp(context, 6);
		head.addView(stars, starParams);
		attribute = new TagForce3Icons.Attribute(context);
		int badge = TagForce3View.dp(context, 30);
		LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(badge, badge);
		badgeParams.leftMargin = TagForce3View.dp(context, 6);
		head.addView(attribute, badgeParams);
		addView(head, new LayoutParams(-1, -2));

		LinearLayout sub = TagForce3View.row(context);
		sub.setGravity(Gravity.CENTER_VERTICAL);
		type = TagForce3View.label(context, 14, TagForce3View.TYPE, true);
		type.setSingleLine(true);
		type.setEllipsize(TextUtils.TruncateAt.END);
		sub.addView(type, new LinearLayout.LayoutParams(0, -2, 1));
		stats = TagForce3View.label(context, 16, TagForce3View.TEXT, true);
		stats.setGravity(Gravity.END);
		LinearLayout.LayoutParams statParams = new LinearLayout.LayoutParams(-2, -2);
		statParams.leftMargin = TagForce3View.dp(context, 8);
		sub.addView(stats, statParams);
		addView(sub, new LayoutParams(-1, -2));

		imagePanel = new FrameLayout(context);
		imagePanel.setBackground(TagForce3View.surface(context, TagForce3View.INSET));
		art = new ImageView(context);
		art.setScaleType(ImageView.ScaleType.FIT_CENTER);
		art.setOnClickListener(v -> {
			if (bitmap != null && bound != null) zoom.show(bitmap, bound.name);
		});
		imagePanel.addView(art, new FrameLayout.LayoutParams(-1, -1));
		imageStatus = TagForce3View.label(context, 14, TagForce3View.MUTED, false);
		imageStatus.setGravity(Gravity.CENTER);
		imagePanel.addView(imageStatus, new FrameLayout.LayoutParams(-1, -1));

		description = TagForce3View.label(context, 16, TagForce3View.TEXT, false);
		description.setLineSpacing(0, 1.08f);
		text = new FitText(context, description, largeText);
		text.setBackground(TagForce3View.surface(context, TagForce3View.INSET));
		int inner = TagForce3View.dp(context, 6);
		text.setPadding(inner, inner / 2, inner, inner / 2);

		Body body = new Body(context, imagePanel, text);
		LayoutParams bodyParams = new LayoutParams(-1, 0, 1);
		bodyParams.topMargin = TagForce3View.dp(context, 4);
		addView(body, bodyParams);
		select(0);
	}

	void setLargeText(boolean large) { text.setLarge(large); }

	void select(int id) {
		if (id == cardId) return;
		cardId = id;
		bound = null;
		current = null;
		currentId = 0;
		title.setText(id == 0 ? R.string.tagforce_no_selection : R.string.tagforce_card_loading);
		type.setText("");
		stats.setText("");
		attribute.bind(null);
		stars.bind(null, null);
		text.setText("");
		art.setContentDescription(null);
		imagePanel.setVisibility(id == 0 ? View.INVISIBLE : View.VISIBLE);
		art(null, R.string.tagforce_art_loading);
	}

	void bind(TagForce3Data.Card card) {
		if (card.id != cardId || card == bound) return;
		bound = card;
		Context c = getContext();
		title.setText(card.name);
		type.setText(card.type);
		showStats();
		attribute.bind(card);
		stars.bind(card, card.monster && card.level > 0 ? c.getString(R.string.tagforce_level, card.level) : null);
		text.setText(card.description);
		art.setContentDescription(c.getString(R.string.tagforce_zoom_art, card.name));
	}

	/** Current duel values of the panel card. Null or another card shows the printed values. */
	void current(int id, int[] stats) {
		int[] next = stats != null && id == cardId ? stats : null;
		if (id == currentId && java.util.Arrays.equals(next, current)) return;
		currentId = id;
		current = next;
		showStats();
	}

	private void showStats() {
		Context c = getContext();
		TagForce3Data.Card card = bound;
		if (card == null || !card.monster) {
			stats.setText("");
			stats.setContentDescription(null);
			return;
		}
		String printed = c.getString(R.string.tagforce_card_values, value(card.attack), value(card.defense));
		if (current == null) {
			stats.setText(c.getString(R.string.tagforce_atk_def, value(card.attack), value(card.defense)));
			stats.setContentDescription(printed);
			return;
		}
		android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
		text.append("ATK ");
		append(text, current[0], card.attack);
		text.append(" · DEF ");
		append(text, current[1], card.defense);
		stats.setText(text);
		stats.setContentDescription(c.getString(R.string.tagforce_current_values, current[0], current[1]) + " · " + printed);
	}

	private static void append(android.text.SpannableStringBuilder text, int value, int printed) {
		int start = text.length();
		text.append(Integer.toString(value));
		int color = printed < 0 || value == printed ? TagForce3View.TEXT : value > printed ? TagForce3View.UP : TagForce3View.DOWN;
		text.setSpan(new android.text.style.ForegroundColorSpan(color), start, text.length(), 0);
	}

	void unavailable() { title.setText(R.string.tagforce_card_failed); }

	void art(Bitmap image, int fallback) {
		if (bitmap != image) {
			bitmap = image;
			art.setImageBitmap(image);
		}
		art.setEnabled(image != null);
		imageStatus.setVisibility(image == null ? View.VISIBLE : View.GONE);
		if (fallback != 0) imageStatus.setText(fallback);
	}

	private static String value(int number) { return number < 0 ? "?" : Integer.toString(number); }

	/** Square art at up to 45 % of the width (never taller than the body), text in the rest. */
	private static final class Body extends ViewGroup {
		private final View image, text;
		private final int gap;

		Body(Context c, View image, View text) {
			super(c);
			this.image = image;
			this.text = text;
			gap = TagForce3View.dp(c, 6);
			addView(image);
			addView(text);
		}

		private int side(int width, int height) { return Math.max(0, Math.min(Math.round(width * 0.45f), height)); }

		@Override protected void onMeasure(int widthSpec, int heightSpec) {
			int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
			int side = side(width, height);
			image.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
			text.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width - side - gap), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
			setMeasuredDimension(width, height);
		}

		@Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
			int side = image.getMeasuredWidth();
			image.layout(0, 0, side, side);
			text.layout(side + gap, 0, r - l, b - t);
		}
	}

	/** Picks the largest text size that fits the column; scrolls only if even the smallest does not. */
	private static final class FitText extends ScrollView {
		private final TextView view;
		private float max, min;

		FitText(Context c, TextView view, boolean large) {
			super(c);
			this.view = view;
			setFillViewport(true);
			TagForce3View.scrollbars(this);
			addView(view, new ScrollView.LayoutParams(-1, -2));
			setLarge(large);
		}

		void setLarge(boolean large) {
			max = sp(large ? 26 : 22);
			min = sp(large ? 15 : 12);
			fit();
		}

		void setText(CharSequence value) {
			view.setText(value);
			scrollTo(0, 0);
			fit();
		}

		private float sp(int value) {
			return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, getResources().getDisplayMetrics());
		}

		@Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
			super.onSizeChanged(w, h, oldw, oldh);
			post(this::fit);
		}

		private void fit() {
			int width = getWidth() - getPaddingLeft() - getPaddingRight() - view.getPaddingLeft() - view.getPaddingRight();
			int height = getHeight() - getPaddingTop() - getPaddingBottom() - view.getPaddingTop() - view.getPaddingBottom();
			if (width <= 0 || height <= 0) return;
			CharSequence value = view.getText();
			float best = min;
			float low = min, high = max;
			android.text.TextPaint paint = new android.text.TextPaint(view.getPaint());
			for (int i = 0; i < 12 && high - low > 0.5f; i++) {
				float size = (low + high) / 2;
				paint.setTextSize(size);
				StaticLayout layout = StaticLayout.Builder.obtain(value, 0, value.length(), paint, width)
					.setAlignment(Layout.Alignment.ALIGN_NORMAL)
					.setLineSpacing(view.getLineSpacingExtra(), view.getLineSpacingMultiplier())
					.setIncludePad(view.getIncludeFontPadding()).build();
				if (layout.getHeight() <= height) {
					best = size;
					low = size;
				} else {
					high = size;
				}
			}
			paint.setTextSize(max);
			if (StaticLayout.Builder.obtain(value, 0, value.length(), paint, width)
					.setLineSpacing(view.getLineSpacingExtra(), view.getLineSpacingMultiplier())
					.setIncludePad(view.getIncludeFontPadding()).build().getHeight() <= height) {
				best = max;
			}
			if (Math.abs(view.getTextSize() - best) > 0.25f) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, best);
		}
	}
}
