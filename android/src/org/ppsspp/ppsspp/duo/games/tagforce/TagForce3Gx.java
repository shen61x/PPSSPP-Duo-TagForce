// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.TextView;

/**
 * GX design system of the lower screen (design/TagForce-Duo-GX-Design.png): one place for colours,
 * typography, frames, states and the page background. Every view of the mod takes its look from here
 * (through TagForce3View.surface, TagForce3SettingsView.box and .chip), so a frame, a colour or a
 * state changes in one spot.
 *
 * Frames are chamfered polygons (large cuts top left and bottom right, small cuts at the other two
 * corners) with a vertical gradient, a thin bright edge, on large panels a metal rim, and on
 * highlighted elements a soft halo. Everything is drawn with plain Canvas paths and gradients that
 * are built once per size: no bitmaps, no blur filters, no animation, nothing drawn per frame.
 * Backgrounds stay nearly black (OLED); light comes only from frames and a few faint streaks.
 *
 * Fallback: ENABLED = false restores the 0.5.0 look (rounded GradientDrawables, flat background)
 * without touching any view code.
 */
final class TagForce3Gx {
	private TagForce3Gx() {}

	/** false: the previous design (0.5.0) everywhere; the switch for a fallback build. */
	static final boolean ENABLED = true;

	// --- Palette ---
	/** Page background: nearly black with a trace of blue (OLED pixels stay mostly off). */
	static final int VOID = 0xFF01040B;
	static final int DEEP = 0xFF040C22;
	static final int NAVY = 0xFF0A1C45;
	static final int NAVY_HI = 0xFF143270;
	static final int CYAN = 0xFF38C4FF;
	static final int CYAN_SOFT = 0xFF2C8DD6;
	static final int GOLD = 0xFFFFCC3E;
	static final int GOLD_HI = 0xFFFFEB9E;
	static final int GOLD_LO = 0xFFE59C00;
	static final int GOLD_EDGE = 0xFFFFF5CC;
	static final int METAL_HI = 0xFFDCE6F6, METAL_LO = 0xFF2E3D57;
	/** Text on gold surfaces. */
	static final int INK = 0xFF07101F;
	static final int TEXT = 0xFFF3F6FD, MUTED = 0xFFA9BAD7, OFF = 0xFF55678A;
	static final int READY = 0xFF5CEB7C;

	// --- Typography (system fonts only: Roboto and Roboto Condensed ship with Android) ---
	private static Typeface heading, strong;

	/** Condensed bold italic for titles, like the game's menu headings. */
	static Typeface headingFace() {
		if (heading == null) heading = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC);
		return heading;
	}

	/** Condensed bold for buttons, tabs and values. */
	static Typeface strongFace() {
		if (strong == null) strong = Typeface.create("sans-serif-condensed", Typeface.BOLD);
		return strong;
	}

	/** A title: condensed bold italic; glow adds a faint halo in the text colour (one shadow layer, static). */
	static void heading(TextView view, boolean glow) {
		if (!ENABLED) {
			view.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
			return;
		}
		view.setTypeface(headingFace());
		if (glow) {
			int color = view.getCurrentTextColor();
			view.setShadowLayer(px(view.getContext(), 6), 0, 0, (color & 0x00FFFFFF) | 0x66000000);
		}
	}

	/** Buttons, tabs, values: condensed bold (the old bold sans in the fallback). */
	static void strong(TextView view) {
		view.setTypeface(ENABLED ? strongFace() : Typeface.DEFAULT_BOLD);
	}

	static float px(Context c, float dp) { return c.getResources().getDisplayMetrics().density * dp; }

	// --- Frames ---

	static boolean isGold(int color) {
		int a = color >>> 24, r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
		return a > 0x80 && r > 220 && g > 170 && b < 150;
	}

	/**
	 * The one frame factory (TagForce3SettingsView.box and TagForce3View.surface call it). Roles follow
	 * the colours the views already pass: a gold fill is an active element (gold gradient, dark text),
	 * a gold edge is a selection (navy with a gold edge and halo), anything else a navy panel with its
	 * edge colour; radius ≥ 10 marks a large panel and gets the metal rim.
	 */
	static Drawable box(Context c, int fill, int stroke, int radius) {
		if (!ENABLED) {
			GradientDrawable drawable = new GradientDrawable();
			drawable.setColor(fill);
			drawable.setCornerRadius(px(c, radius));
			drawable.setStroke(Math.max(1, Math.round(px(c, 1))), stroke);
			return drawable;
		}
		float cut = px(c, radius <= 4 ? 3 : Math.min(14, radius + 2)), line = Math.max(1f, px(c, 1));
		if (isGold(fill)) return new Frame(GOLD_HI, GOLD_LO, GOLD_EDGE, cut, line, false, GOLD_HI);
		// A solid colour label (fill = edge, e.g. "Monster", "Zauber", "Fallen"): stays light so dark text reads on it.
		if (fill == stroke) return new Frame(mix(fill, 0xFFFFFFFF, 0.22f), shade(fill, -0.1f), mix(fill, 0xFFFFFFFF, 0.4f), cut, line, false, 0);
		boolean selected = isGold(stroke);
		return new Frame(mix(fill, LIFT, 0.2f), shade(fill, -0.35f), stroke, cut, line, radius >= 10 && !selected,
			selected ? GOLD : 0);
	}

	/** Pressed, focused, selected and disabled states of a tappable element over one normal frame. */
	static StateListDrawable states(Context c, Drawable normal, int radius) {
		StateListDrawable states = new StateListDrawable();
		states.addState(new int[] {-android.R.attr.state_enabled}, box(c, ENABLED ? DEEP : 0xFF0B1834,
			ENABLED ? 0xFF22385C : 0xFF2B4268, radius));
		states.addState(new int[] {android.R.attr.state_pressed}, box(c, ENABLED ? NAVY_HI : 0xFF2A4F8E, GOLD, radius));
		if (ENABLED) states.addState(new int[] {android.R.attr.state_focused}, box(c, NAVY, GOLD, radius));
		states.addState(new int[] {}, normal);
		return states;
	}

	/** Gold call to action ("Öffnen"): gold gradient, pressed slightly darker. */
	static Drawable goldButton(Context c, int radius) {
		if (!ENABLED) {
			GradientDrawable normal = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xFFFFE27A, 0xFFF2B21C});
			normal.setCornerRadius(px(c, 23));
			normal.setStroke(Math.max(1, Math.round(px(c, 1))), 0xFFFFF0B0);
			GradientDrawable pressed = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xFFF2B21C, 0xFFD08A00});
			pressed.setCornerRadius(px(c, 23));
			StateListDrawable states = new StateListDrawable();
			states.addState(new int[] {android.R.attr.state_pressed}, pressed);
			states.addState(new int[] {}, normal);
			return states;
		}
		float cut = px(c, Math.max(4, radius)), line = Math.max(1f, px(c, 1));
		StateListDrawable states = new StateListDrawable();
		states.addState(new int[] {android.R.attr.state_pressed}, new Frame(GOLD, 0xFFC07F00, GOLD_EDGE, cut, line, false, 0));
		states.addState(new int[] {android.R.attr.state_focused}, new Frame(GOLD_HI, GOLD_LO, 0xFFFFFFFF, cut, line * 1.6f, false, GOLD_HI));
		states.addState(new int[] {}, new Frame(GOLD_HI, GOLD_LO, GOLD_EDGE, cut, line, false, GOLD_HI));
		return states;
	}

	/** Outlined button with an edge of its own colour and no halo ("Ausführen" with a gold edge). */
	static Drawable outline(Context c, int edge, int radius) {
		if (!ENABLED) return box(c, 0xFF17346A, 0xFF3FA4F0, radius);
		float cut = px(c, Math.max(4, Math.min(14, radius + 2))), line = Math.max(1f, px(c, 1));
		return new Frame(mix(NAVY, LIFT, 0.12f), DEEP, edge, cut, line, false, 0);
	}

	/** Blue that panel gradients lift towards at the top (keeps them saturated instead of greying). */
	static final int LIFT = 0xFF2F68D2;

	/** Mixes the colour with another by amount (0..1); the alpha of the first stays. */
	static int mix(int color, int other, float amount) {
		int a = color >>> 24;
		int r = Math.round(((color >> 16) & 0xFF) * (1 - amount) + ((other >> 16) & 0xFF) * amount);
		int g = Math.round(((color >> 8) & 0xFF) * (1 - amount) + ((other >> 8) & 0xFF) * amount);
		int b = Math.round((color & 0xFF) * (1 - amount) + (other & 0xFF) * amount);
		return a << 24 | r << 16 | g << 8 | b;
	}

	/** Moves a colour towards white (amount > 0) or black (amount < 0); alpha stays. */
	static int shade(int color, float amount) {
		int a = color >>> 24, r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
		if (amount >= 0) {
			r += Math.round((255 - r) * amount);
			g += Math.round((255 - g) * amount);
			b += Math.round((255 - b) * amount);
		} else {
			r = Math.round(r * (1 + amount));
			g = Math.round(g * (1 + amount));
			b = Math.round(b * (1 + amount));
		}
		return a << 24 | r << 16 | g << 8 | b;
	}

	/** The chamfered outline: cut at top left and bottom right, a quarter of it at the other corners. */
	static void chamfer(Path path, float l, float t, float r, float b, float cut) {
		float c = Math.max(0, Math.min(cut, Math.min(r - l, b - t) / 2.4f)), s = c * 0.4f;
		path.reset();
		path.moveTo(l + c, t);
		path.lineTo(r - s, t);
		path.lineTo(r, t + s);
		path.lineTo(r, b - c);
		path.lineTo(r - c, b);
		path.lineTo(l + s, b);
		path.lineTo(l, b - s);
		path.lineTo(l, t + c);
		path.close();
	}

	/**
	 * A chamfered frame. Paths and gradients are rebuilt only when the bounds change; draw() is a few
	 * path fills and strokes. halo: colour of a soft outer glow (0 = none).
	 */
	static final class Frame extends Drawable {
		private final int top, bottom, edge, halo;
		private final float cut, line;
		private final boolean metal;
		private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
			glow = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), sheen = new Paint(Paint.ANTI_ALIAS_FLAG),
			tick = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path outer = new Path(), inner = new Path(), ticks = new Path();
		private int alpha = 255;

		Frame(int top, int bottom, int edge, float cut, float line, boolean metal, int halo) {
			this.top = top;
			this.bottom = bottom;
			this.edge = edge;
			this.cut = cut;
			this.line = line;
			this.metal = metal;
			this.halo = halo;
			for (Paint p : new Paint[] {stroke, glow, rim, sheen, tick}) {
				p.setStyle(Paint.Style.STROKE);
				p.setStrokeJoin(Paint.Join.MITER);
			}
			stroke.setStrokeWidth(line);
			rim.setStrokeWidth(line);
			sheen.setStrokeWidth(Math.max(1f, line * 0.8f));
			tick.setStrokeWidth(line * 2.2f);
			tick.setStrokeCap(Paint.Cap.BUTT);
		}

		@Override protected void onBoundsChange(Rect bounds) {
			super.onBoundsChange(bounds);
			float h = halo != 0 ? line * 2.5f : line / 2;
			float l = bounds.left + h, t = bounds.top + h, r = bounds.right - h, b = bounds.bottom - h;
			if (r <= l || b <= t) {
				outer.reset();
				inner.reset();
				ticks.reset();
				return;
			}
			chamfer(outer, l, t, r, b, cut);
			float in = metal ? line * 2f : line * 1.2f;
			chamfer(inner, l + in, t + in, r - in, b - in, Math.max(0, cut - in * 0.6f));
			fill.setShader(new LinearGradient(0, t, 0, b, top, bottom, Shader.TileMode.CLAMP));
			if (metal) {
				rim.setShader(new LinearGradient(l, t, r, b, new int[] {METAL_HI, METAL_LO, 0xFF8FA2C2, METAL_LO, METAL_HI},
					null, Shader.TileMode.CLAMP));
			}
			// The light catches the upper edge: a fading line along the top inside the frame.
			sheen.setShader(new LinearGradient(l, t, r, t, new int[] {0x00FFFFFF, 0x30FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
			// Accents on the two large cuts, in the edge colour at full strength.
			float c = Math.max(0, Math.min(cut, Math.min(r - l, b - t) / 2.4f));
			ticks.reset();
			if (c >= line * 3) {
				ticks.moveTo(l, t + c);
				ticks.lineTo(l + c, t);
				ticks.moveTo(r, b - c);
				ticks.lineTo(r - c, b);
			}
		}

		@Override public void draw(Canvas canvas) {
			if (outer.isEmpty()) return;
			if (halo != 0) {
				// Two bands instead of a blur: a wide faint one and a narrow brighter one hugging the edge.
				glow.setStrokeWidth(line * 5);
				glow.setColor((halo & 0x00FFFFFF) | (0x1C * alpha / 255) << 24);
				canvas.drawPath(outer, glow);
				glow.setStrokeWidth(line * 2.4f);
				glow.setColor((halo & 0x00FFFFFF) | (0x50 * alpha / 255) << 24);
				canvas.drawPath(outer, glow);
			}
			fill.setAlpha(alpha);
			canvas.drawPath(outer, fill);
			sheen.setAlpha(alpha);
			canvas.drawPath(inner, sheen);
			if (metal) {
				rim.setAlpha(alpha);
				canvas.drawPath(outer, rim);
				stroke.setColor(edge);
				stroke.setAlpha((edge >>> 24) * alpha / 255);
				canvas.drawPath(inner, stroke);
			} else {
				stroke.setColor(edge);
				stroke.setAlpha((edge >>> 24) * alpha / 255);
				canvas.drawPath(outer, stroke);
			}
			if (!ticks.isEmpty()) {
				tick.setColor(shade(edge | 0xFF000000, 0.35f));
				tick.setAlpha((edge >>> 24) * alpha / 255);
				canvas.drawPath(ticks, tick);
			}
		}

		@Override public void setAlpha(int value) {
			if (alpha == value) return;
			alpha = value;
			invalidateSelf();
		}

		@Override public void setColorFilter(ColorFilter filter) {
			for (Paint p : new Paint[] {fill, stroke, glow, rim, sheen, tick}) p.setColorFilter(filter);
			invalidateSelf();
		}

		@SuppressWarnings("deprecation")
		@Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
	}

	// --- Page background ---

	/** The page background: nearly black, a faint blue light from the top, a few diagonal streaks, a small emblem. */
	static Drawable page(Context c) {
		if (!ENABLED) return new android.graphics.drawable.ColorDrawable(0xFF081226);
		return new Backdrop(px(c, 1));
	}

	static final class Backdrop extends Drawable {
		private final float unit;
		private final Paint base = new Paint(), light = new Paint(Paint.ANTI_ALIAS_FLAG), streak = new Paint(Paint.ANTI_ALIAS_FLAG),
			mark = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path streaks = new Path(), emblem = new Path();

		Backdrop(float unit) {
			this.unit = unit;
			base.setColor(VOID);
			streak.setStyle(Paint.Style.STROKE);
			streak.setStrokeWidth(Math.max(1f, unit * 1.5f));
			mark.setStyle(Paint.Style.STROKE);
			mark.setStrokeWidth(Math.max(1f, unit * 1.5f));
			mark.setStrokeJoin(Paint.Join.MITER);
		}

		@Override protected void onBoundsChange(Rect b) {
			super.onBoundsChange(b);
			float w = b.width(), h = b.height();
			if (w <= 0 || h <= 0) return;
			light.setShader(new RadialGradient(b.left + w * 0.3f, b.top - h * 0.1f, Math.max(w, h) * 0.9f,
				new int[] {0x3A1A4C9A, 0x140A2456, 0x00000000}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
			streak.setShader(new LinearGradient(b.left, b.bottom, b.right, b.top, new int[] {0x0038C4FF, 0x2238C4FF, 0x0038C4FF},
				null, Shader.TileMode.CLAMP));
			streaks.reset();
			for (int i = 0; i < 3; i++) {
				streaks.moveTo(b.left - w * 0.05f, b.top + h * (0.92f - i * 0.07f));
				streaks.quadTo(b.left + w * 0.5f, b.top + h * (0.70f - i * 0.09f), b.right + w * 0.05f, b.top + h * (0.18f + i * 0.06f));
			}
			// Own emblem (not a logo of the game): two interlocked chamfered diamonds, the "Duo" of two screens.
			float s = unit * 22, cx = b.right - unit * 30, cy = b.bottom - unit * 24;
			emblem.reset();
			for (int i = 0; i < 2; i++) {
				float x = cx + (i == 0 ? -s * 0.38f : s * 0.38f);
				emblem.moveTo(x, cy - s * 0.6f);
				emblem.lineTo(x + s * 0.6f, cy);
				emblem.lineTo(x, cy + s * 0.6f);
				emblem.lineTo(x - s * 0.6f, cy);
				emblem.close();
			}
			mark.setShader(new LinearGradient(cx - s, cy, cx + s, cy, new int[] {0x40FFCC3E, 0x3038C4FF}, null, Shader.TileMode.CLAMP));
		}

		@Override public void draw(Canvas canvas) {
			Rect b = getBounds();
			canvas.drawRect(b, base);
			canvas.drawRect(b, light);
			canvas.drawPath(streaks, streak);
			canvas.drawPath(emblem, mark);
		}

		@Override public void setAlpha(int alpha) {}
		@Override public void setColorFilter(ColorFilter filter) {}
		@SuppressWarnings("deprecation")
		@Override public int getOpacity() { return PixelFormat.OPAQUE; }
	}

	// --- Disc art ---

	/**
	 * Prepares the main menu portrait (main_title00018.gim of the disc's title_menu archive, 256 × 256):
	 * a copy whose lower third and side edges fade out, so it melts into the panel instead of ending in
	 * a hard edge. Once per disc; the source is not changed.
	 */
	static Bitmap portrait(Bitmap source) {
		if (source == null) return null;
		int w = source.getWidth(), h = source.getHeight();
		int[] pixels = new int[w * h];
		source.getPixels(pixels, 0, w, 0, 0, w, h);
		for (int y = 0; y < h; y++) {
			float fy = y < h * 0.62f ? 1f : Math.max(0f, 1f - (y - h * 0.62f) / (h * 0.36f));
			fy *= fy;
			for (int x = 0; x < w; x++) {
				float f = fy * Math.min(1f, x / (w * 0.08f)) * Math.min(1f, (w - 1 - x) / (w * 0.16f));
				int i = y * w + x, a = pixels[i] >>> 24;
				pixels[i] = (pixels[i] & 0x00FFFFFF) | Math.round(a * f) << 24;
			}
		}
		return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
	}

	// --- Scroll bars ---

	/** Scroll bar thumb: a slim cyan bar with a lighter core. */
	static Drawable thumb(Context c) {
		GradientDrawable thumb = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
			ENABLED ? new int[] {CYAN_SOFT, CYAN, CYAN_SOFT} : new int[] {0xCC4F7FC0, 0xCC4F7FC0});
		thumb.setCornerRadius(ENABLED ? px(c, 1) : px(c, 3));
		return thumb;
	}

	static Drawable track(Context c) {
		GradientDrawable track = new GradientDrawable();
		track.setColor(ENABLED ? 0x4412306A : 0x330B1834);
		track.setCornerRadius(ENABLED ? px(c, 1) : px(c, 3));
		if (ENABLED) track.setStroke(Math.max(1, Math.round(px(c, 1) / 2)), 0x3338C4FF);
		return track;
	}
}
