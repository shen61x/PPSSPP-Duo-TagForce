// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** Vector attribute badge, level stars and settings icons. No game art. */
final class TagForce3Icons {
	private TagForce3Icons() {}

	/** Circle with the attribute's kanji, as on Tag Force card frames. Spells and traps get 魔 and 罠. */
	static final class Attribute extends View {
		private static final int[] COLORS = {
			0, 0xFFE2B93B, 0xFF6A2C91, 0xFF2D7BD3, 0xFFD5352B, 0xFF8C5A2A, 0xFF3E9E4C, 0xFFC28A2C,
		};
		private static final String[] GLYPHS = {"", "光", "闇", "水", "炎", "地", "風", "神"};
		private static final int SPELL = 0xFF1C9C78, TRAP = 0xFFB8387F;
		private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
			glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
		private String text = "";
		private int color;

		Attribute(Context c) {
			super(c);
			ring.setStyle(Paint.Style.STROKE);
			ring.setColor(0xFFF2F5FC);
			glyph.setColor(0xFFFFFFFF);
			glyph.setTextAlign(Paint.Align.CENTER);
			glyph.setTypeface(Typeface.DEFAULT_BOLD);
			setVisibility(GONE);
		}

		void bind(TagForce3Data.Card card) {
			if (card == null) {
				setVisibility(GONE);
				return;
			}
			if (card.category == 2 || card.category == 3) {
				color = card.category == 2 ? SPELL : TRAP;
				text = card.category == 2 ? "魔" : "罠";
			} else if (card.attributeCode > 0 && card.attributeCode < COLORS.length) {
				color = COLORS[card.attributeCode];
				text = GLYPHS[card.attributeCode];
			} else {
				setVisibility(GONE);
				return;
			}
			setContentDescription(card.attribute.isEmpty() ? card.type : card.attribute);
			setVisibility(VISIBLE);
			invalidate();
		}

		@Override protected void onDraw(Canvas canvas) {
			float r = Math.min(getWidth(), getHeight()) / 2f;
			float cx = getWidth() / 2f, cy = getHeight() / 2f;
			fill.setColor(color);
			canvas.drawCircle(cx, cy, r * 0.94f, fill);
			ring.setStrokeWidth(Math.max(1f, r * 0.1f));
			canvas.drawCircle(cx, cy, r * 0.9f, ring);
			glyph.setTextSize(r * 1.15f);
			Paint.FontMetrics m = glyph.getFontMetrics();
			canvas.drawText(text, cx, cy - (m.ascent + m.descent) / 2f, glyph);
		}
	}

	/** One red disc with a gold star per level, as on the game's card frames. */
	static final class Level extends View {
		private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), star = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final android.graphics.Path path = new android.graphics.Path();
		private int level;

		Level(Context c) {
			super(c);
			disc.setColor(0xFFC8281E);
			star.setColor(0xFFFFD34A);
			setVisibility(GONE);
		}

		void bind(TagForce3Data.Card card, String description) {
			level = card != null && card.monster ? Math.max(0, Math.min(12, card.level)) : 0;
			setVisibility(level == 0 ? GONE : VISIBLE);
			setContentDescription(level == 0 ? null : description);
			requestLayout();
			invalidate();
		}

		@Override protected void onMeasure(int widthSpec, int heightSpec) {
			int h = getDefaultSize(getSuggestedMinimumHeight(), heightSpec);
			int size = MeasureSpec.getSize(heightSpec);
			if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) size = h;
			int want = level * size + Math.max(0, level - 1) * Math.max(1, size / 8);
			setMeasuredDimension(resolveSize(want, widthSpec), size);
		}

		@Override protected void onDraw(Canvas canvas) {
			if (level == 0) return;
			int h = getHeight();
			float gap = Math.max(1, h / 8);
			float size = Math.min(h, (getWidth() - gap * (level - 1)) / level);
			float r = size / 2f;
			for (int i = 0; i < level; i++) {
				float cx = getWidth() - r - i * (size + gap), cy = h / 2f;
				canvas.drawCircle(cx, cy, r, disc);
				drawStar(canvas, cx, cy, r * 0.72f);
			}
		}

		private void drawStar(Canvas canvas, float cx, float cy, float outer) {
			path.reset();
			float inner = outer * 0.42f;
			for (int i = 0; i < 10; i++) {
				double angle = -Math.PI / 2 + i * Math.PI / 5;
				float radius = i % 2 == 0 ? outer : inner;
				float x = cx + (float)(Math.cos(angle) * radius), y = cy + (float)(Math.sin(angle) * radius);
				if (i == 0) path.moveTo(x, y);
				else path.lineTo(x, y);
			}
			path.close();
			canvas.drawPath(path, star);
		}
	}

	/** Line icons for the settings, drawn on a 24-unit grid in one colour. */
	enum Shape {
		SETTINGS, DISPLAY, DUEL, FIELD, TEXT, FPS, SPEED, DRAW, ANIMATION, EFFECTS, MESSAGE,
		CONFIRM, PLACEMENT, DESTINY, DP, FRIEND, CARDS, BOOSTER, BANLIST, SAVE, RESET, INFO, CLOSE,
		DECKS, WAND, SEARCH, GRID, LIST, STAR, STAR_FILLED, PERSON, GROUP, MY_DECK, BACK, FILTER, LANGUAGE, UPDATE
	}

	static final class Glyph extends View {
		private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
			fill = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final android.graphics.Path path = new android.graphics.Path();
		private final android.graphics.RectF oval = new android.graphics.RectF();
		private Shape shape;

		void setShape(Shape next) {
			if (next == shape) return;
			shape = next;
			invalidate();
		}

		Glyph(Context c, Shape shape, int color) {
			super(c);
			this.shape = shape;
			line.setStyle(Paint.Style.STROKE);
			line.setStrokeCap(Paint.Cap.ROUND);
			line.setStrokeJoin(Paint.Join.ROUND);
			text.setTextAlign(Paint.Align.CENTER);
			text.setTypeface(Typeface.DEFAULT_BOLD);
			setColor(color);
			setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
		}

		void setColor(int color) {
			if (line.getColor() == color) return;
			line.setColor(color);
			text.setColor(color);
			fill.setColor(color);
			invalidate();
		}

		@Override protected void onDraw(Canvas canvas) {
			float u = Math.min(getWidth(), getHeight()) / 24f;
			canvas.save();
			canvas.translate((getWidth() - 24 * u) / 2f, (getHeight() - 24 * u) / 2f);
			line.setStrokeWidth(Math.max(1f, 1.8f * u));
			switch (shape) {
				case SETTINGS -> {
					circle(canvas, u, 12, 12, 3.2f);
					for (int i = 0; i < 8; i++) {
						double a = i * Math.PI / 4;
						seg(canvas, u, 12 + 6.2f * (float)Math.cos(a), 12 + 6.2f * (float)Math.sin(a),
							12 + 9.2f * (float)Math.cos(a), 12 + 9.2f * (float)Math.sin(a));
					}
					circle(canvas, u, 12, 12, 6.4f);
				}
				case DISPLAY -> {
					rect(canvas, u, 3, 4, 21, 16);
					seg(canvas, u, 9, 20, 15, 20);
					seg(canvas, u, 12, 16, 12, 20);
				}
				case DUEL -> {
					seg(canvas, u, 5, 5, 18, 18);
					seg(canvas, u, 19, 5, 6, 18);
					seg(canvas, u, 15, 19, 19, 15);
					seg(canvas, u, 9, 19, 5, 15);
				}
				case FIELD -> {
					rect(canvas, u, 4, 4, 11, 11);
					rect(canvas, u, 13, 4, 20, 11);
					rect(canvas, u, 4, 13, 11, 20);
					rect(canvas, u, 13, 13, 20, 20);
				}
				case TEXT -> label(canvas, u, "Aa", 15);
				case FPS -> {
					rect(canvas, u, 2.5f, 6, 21.5f, 18);
					label(canvas, u, "FPS", 8);
				}
				case SPEED -> {
					oval.set(3 * u, 4 * u, 21 * u, 22 * u);
					canvas.drawArc(oval, 150, 240, false, line);
					seg(canvas, u, 12, 13, 17, 8);
				}
				case DRAW -> {
					rect(canvas, u, 5, 9, 15, 21);
					seg(canvas, u, 17, 3, 17, 11);
					seg(canvas, u, 14, 6, 17, 3);
					seg(canvas, u, 20, 6, 17, 3);
				}
				case ANIMATION -> {
					rect(canvas, u, 9, 5, 18, 19);
					seg(canvas, u, 3, 8, 6, 8);
					seg(canvas, u, 2, 12, 6, 12);
					seg(canvas, u, 3, 16, 6, 16);
				}
				case EFFECTS -> {
					star(canvas, u, 10, 13, 7, 2.6f);
					star(canvas, u, 18.5f, 6, 3.5f, 1.3f);
				}
				case MESSAGE -> {
					path.reset();
					path.moveTo(4 * u, 5 * u);
					path.lineTo(20 * u, 5 * u);
					path.lineTo(20 * u, 16 * u);
					path.lineTo(11 * u, 16 * u);
					path.lineTo(7 * u, 20 * u);
					path.lineTo(7 * u, 16 * u);
					path.lineTo(4 * u, 16 * u);
					path.close();
					canvas.drawPath(path, line);
				}
				case CONFIRM -> {
					circle(canvas, u, 12, 12, 9);
					seg(canvas, u, 7.5f, 12.5f, 10.5f, 15.5f);
					seg(canvas, u, 10.5f, 15.5f, 16.5f, 9);
				}
				case PLACEMENT -> {
					rect(canvas, u, 4, 4, 20, 20);
					seg(canvas, u, 12, 4, 12, 20);
					seg(canvas, u, 4, 12, 20, 12);
					circle(canvas, u, 16, 16, 1.6f);
				}
				case DESTINY -> star(canvas, u, 12, 12.5f, 9.5f, 4);
				case DP -> {
					circle(canvas, u, 12, 12, 9);
					label(canvas, u, "DP", 8);
				}
				case FRIEND -> {
					path.reset();
					path.moveTo(12 * u, 20 * u);
					path.cubicTo(2 * u, 13 * u, 3 * u, 4 * u, 12 * u, 8 * u);
					path.cubicTo(21 * u, 4 * u, 22 * u, 13 * u, 12 * u, 20 * u);
					canvas.drawPath(path, line);
				}
				case CARDS -> {
					rect(canvas, u, 4, 7, 14, 21);
					seg(canvas, u, 8, 3, 18, 3);
					seg(canvas, u, 18, 3, 18, 17);
				}
				case BOOSTER -> {
					rect(canvas, u, 5, 6, 19, 21);
					seg(canvas, u, 5, 6, 8, 3);
					seg(canvas, u, 8, 3, 16, 3);
					seg(canvas, u, 16, 3, 19, 6);
					star(canvas, u, 12, 13.5f, 3.5f, 1.4f);
				}
				case BANLIST -> {
					circle(canvas, u, 12, 12, 8.5f);
					seg(canvas, u, 6, 18, 18, 6);
				}
				case SAVE -> {
					seg(canvas, u, 8, 4, 8, 16);
					seg(canvas, u, 4, 12, 8, 16);
					seg(canvas, u, 12, 12, 8, 16);
					seg(canvas, u, 16, 20, 16, 8);
					seg(canvas, u, 12, 12, 16, 8);
					seg(canvas, u, 20, 12, 16, 8);
				}
				case RESET -> {
					oval.set(4 * u, 4 * u, 20 * u, 20 * u);
					canvas.drawArc(oval, 300, 300, false, line);
					seg(canvas, u, 18, 3.5f, 18, 7.5f);
					seg(canvas, u, 18, 7.5f, 14, 7.5f);
				}
				case LANGUAGE -> {
					// Globe: outline, equator, two parallels and a meridian ellipse.
					circle(canvas, u, 12, 12, 9.5f);
					seg(canvas, u, 2.5f, 12, 21.5f, 12);
					seg(canvas, u, 4.5f, 7.5f, 19.5f, 7.5f);
					seg(canvas, u, 4.5f, 16.5f, 19.5f, 16.5f);
					oval.set(8 * u, 2.5f * u, 16 * u, 21.5f * u);
					canvas.drawOval(oval, line);
				}
				case UPDATE -> {
					// Download: arrow into a tray (the updater, same strokes as SAVE and RESET).
					seg(canvas, u, 12, 3.5f, 12, 15);
					seg(canvas, u, 7.5f, 10.5f, 12, 15);
					seg(canvas, u, 16.5f, 10.5f, 12, 15);
					seg(canvas, u, 4, 15.5f, 4, 20);
					seg(canvas, u, 4, 20, 20, 20);
					seg(canvas, u, 20, 20, 20, 15.5f);
				}
				case INFO -> {
					circle(canvas, u, 12, 12, 9.5f);
					seg(canvas, u, 12, 11, 12, 17);
					circle(canvas, u, 12, 7.5f, 0.4f);
				}
				case CLOSE -> {
					seg(canvas, u, 6, 6, 18, 18);
					seg(canvas, u, 18, 6, 6, 18);
				}
				case DECKS -> {
					canvas.save();
					canvas.rotate(-14, 9 * u, 14 * u);
					rect(canvas, u, 3, 6, 12, 19);
					canvas.restore();
					canvas.save();
					canvas.rotate(10, 15 * u, 13 * u);
					rect(canvas, u, 10, 5, 20, 19);
					canvas.restore();
				}
				case WAND -> {
					seg(canvas, u, 4, 20, 14, 10);
					star(canvas, u, 17, 7, 4.5f, 1.8f);
					seg(canvas, u, 7, 5, 7, 8);
					seg(canvas, u, 5.5f, 6.5f, 8.5f, 6.5f);
					seg(canvas, u, 20, 14, 20, 17);
					seg(canvas, u, 18.5f, 15.5f, 21.5f, 15.5f);
				}
				case SEARCH -> {
					circle(canvas, u, 10, 10, 6);
					seg(canvas, u, 14.5f, 14.5f, 20, 20);
				}
				case GRID -> {
					for (int y = 0; y < 2; y++) {
						for (int x = 0; x < 3; x++) rect(canvas, u, 3 + 6.5f * x, 4 + 8.5f * y, 7.5f + 6.5f * x, 11 + 8.5f * y);
					}
				}
				case LIST -> {
					for (int i = 0; i < 3; i++) {
						circle(canvas, u, 5, 6 + 6 * i, 0.6f);
						seg(canvas, u, 9, 6 + 6 * i, 20, 6 + 6 * i);
					}
				}
				case STAR -> star(canvas, u, 12, 12.5f, 9.5f, 4);
				case STAR_FILLED -> {
					star(canvas, u, 12, 12.5f, 9.5f, 4);
					canvas.drawPath(path, fill);
				}
				case PERSON -> {
					circle(canvas, u, 12, 8, 4);
					oval.set(4 * u, 14 * u, 20 * u, 30 * u);
					canvas.drawArc(oval, 180, 180, false, line);
				}
				case GROUP -> {
					circle(canvas, u, 8, 9, 3);
					circle(canvas, u, 16, 9, 3);
					oval.set(2 * u, 14 * u, 14 * u, 26 * u);
					canvas.drawArc(oval, 180, 180, false, line);
					oval.set(10 * u, 14 * u, 22 * u, 26 * u);
					canvas.drawArc(oval, 180, 180, false, line);
				}
				case MY_DECK -> {
					rect(canvas, u, 5, 3, 17, 21);
					circle(canvas, u, 11, 10, 2.5f);
					seg(canvas, u, 7.5f, 17, 14.5f, 17);
				}
				case BACK -> {
					seg(canvas, u, 15, 5, 8, 12);
					seg(canvas, u, 8, 12, 15, 19);
				}
				case FILTER -> {
					path.reset();
					path.moveTo(4 * u, 5 * u);
					path.lineTo(20 * u, 5 * u);
					path.lineTo(14 * u, 12 * u);
					path.lineTo(14 * u, 19 * u);
					path.lineTo(10 * u, 21 * u);
					path.lineTo(10 * u, 12 * u);
					path.close();
					canvas.drawPath(path, line);
				}
			}
			canvas.restore();
		}

		private void seg(Canvas c, float u, float x1, float y1, float x2, float y2) {
			c.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, line);
		}

		private void rect(Canvas c, float u, float l, float t, float r, float b) {
			c.drawRoundRect(l * u, t * u, r * u, b * u, 1.5f * u, 1.5f * u, line);
		}

		private void circle(Canvas c, float u, float x, float y, float r) {
			c.drawCircle(x * u, y * u, r * u, line);
		}

		private void label(Canvas c, float u, String value, float size) {
			text.setTextSize(size * u);
			c.drawText(value, 12 * u, 12 * u - (text.descent() + text.ascent()) / 2, text);
		}

		private void star(Canvas c, float u, float cx, float cy, float outer, float inner) {
			path.reset();
			for (int i = 0; i < 10; i++) {
				double angle = -Math.PI / 2 + i * Math.PI / 5;
				float radius = i % 2 == 0 ? outer : inner;
				float x = (cx + (float)(Math.cos(angle) * radius)) * u, y = (cy + (float)(Math.sin(angle) * radius)) * u;
				if (i == 0) path.moveTo(x, y);
				else path.lineTo(x, y);
			}
			path.close();
			c.drawPath(path, line);
		}
	}
}
