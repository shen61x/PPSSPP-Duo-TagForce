// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import static org.ppsspp.ppsspp.duo.games.tagforce.TagForce3View.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.ppsspp.ppsspp.R;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Data.Language;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Decks.Deck;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Decks.Summary;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Icons.Shape;

/**
 * Offline deck database on the lower screen (Design_0.3.0): tabs for characters, archetypes, own decks
 * and favourites; a framed panel with the list on the left and a preview on the right; three levels
 * (characters or groups, decks, deck with its cards). Recipes come from BOOT.BIN, own decks and the
 * collection from the loaded save in RAM, card data and art from the disc. Writing (0.3.2): a deck can
 * become the player's current deck after a confirmation, and missing cards can be added; the source
 * does that only where it is proven safe (TagForce3Mod) and the player keeps it by saving in the game.
 */
final class TagForce3DeckView extends FrameLayout {
	static final int MONSTER = 0xFFE0862E, SPELL = 0xFF23A56F, TRAP = 0xFFA455D6;
	private static final boolean GX = TagForce3Gx.ENABLED;
	private static final int FRAME = GX ? TagForce3Gx.CYAN : 0xFF3FA4F0, SELECTED_ROW = GX ? TagForce3Gx.NAVY_HI : 0xFF15305E,
		MISSING = 0xFFFF6B6B, OWNED = 0xFF7CE38A;
	private static final int FUSION = 0xFF8E5BD8, SYNCHRO = 0xFFE8EEF8, RITUAL = 0xFF4F86E0;

	/** Data the database shows. Everything is read-only; null means "not there yet" and requests it. */
	interface Source {
		Language language();
		TagForce3Decks.Database database();
		/** Summaries; null while they are built (the source builds them on request). */
		TagForce3Decks.Index index();
		/** Own decks of the loaded save: null while unread or without a save. */
		List<Deck> ownDecks();
		boolean saveLoaded();
		/** Copies in the collection, -1 while unknown. */
		int copies(int card);
		boolean collectionKnown();
		boolean favorite(int key);
		void setFavorite(int key, boolean on);
		TagForce3Data.Brief brief(int card);
		TagForce3Data.Card card(int card);
		Bitmap thumb(int card);
		Bitmap art(int card);
		/** Neutral face of a character whose portrait file is on the disc, else null. */
		Bitmap portrait(int owner);
		void zoom(Bitmap image, String name);
		/** Reads own decks and the collection again (on opening and when the tab is shown). */
		void refreshSave();
		/** 0 while deck actions may write now, else a string resource saying why not. */
		int writeBlock();
		/** What taking the deck over needs; null while the collection is unknown. */
		TagForce3Decks.Plan plan(Deck deck);
		/** Where the current deck would be kept; null while own decks are unread or damaged. */
		TagForce3Decks.Backup backup();
		/** Adds the missing cards and makes the deck the current deck (after the player confirmed). */
		void takeOver(Deck deck, String name, boolean withoutBackup);
		/** Raises the given cards (id to copies) to at least that many copies; nothing else changes. */
		void addCards(Map<Integer, Integer> needed, String label);
		/** The last deck action's result line (null: none); busy while one waits or runs. */
		String actionResult();
		boolean actionBusy();
		boolean actionFailed();
	}

	private enum Tab {
		CHARACTERS(R.string.tagforce_db_characters, Shape.PERSON), ARCHETYPES(R.string.tagforce_db_archetypes, Shape.GROUP),
		OWN(R.string.tagforce_db_own, Shape.MY_DECK), FAVORITES(R.string.tagforce_db_favorites, Shape.STAR);

		final int title;
		final Shape icon;

		Tab(int title, Shape icon) {
			this.title = title;
			this.icon = icon;
		}
	}

	enum Dimension { TYPE, ATTRIBUTE, STRATEGY, SERIES }
	enum Filter { ALL, FUSION, SYNCHRO, RITUAL, COMPLETE }
	enum Section { MAIN, EXTRA, SIDE, MISSING }

	/** Where the database was left; it opens there again (also after a duel). */
	private static final class State {
		Tab tab = Tab.CHARACTERS;
		int level;
		int owner = 2;
		Dimension dimension = Dimension.TYPE;
		String group = "";
		int deck = -1;
		Section section = Section.MAIN;
		int card;
		String query = "";
		Filter filter = Filter.ALL;
		boolean grid = true;
	}

	private static State state = new State();

	/** The main menu's area buttons (TagForce3Hub.CHARACTERS … FAVORITES = tab order): open there, without a search. */
	static void startAt(int area) {
		if (area < 0 || area >= Tab.values().length) return;
		state.tab = Tab.values()[area];
		state.level = firstLevel(state.tab);
		state.query = "";
		state.deck = -1;
		state.card = 0;
	}
	/**
	 * Archetype groups are named in the shown language ("Krieger", "Guerriero"); after a language change
	 * the remembered group would match nothing, so that tab goes back to its group list.
	 */
	static void languageChanged() {
		if (state.tab == Tab.ARCHETYPES) state.level = 0;
		state.group = "";
	}

	private final Source source;
	private final LinearLayout tabs, panel, left, right;
	private final TextView panelTitle, position;
	private final TagForce3Icons.Glyph panelIcon, filterIcon, viewIcon;
	private final LinearLayout panelBack, chips, barActions;
	private final ListView list;
	private final GridView grid;
	private final Adapter adapter = new Adapter();
	private final FrameLayout overlay;
	private final List<Item> items = new ArrayList<>();
	/** Copies the open deck needs per card, all sections together (the stock compares against these). */
	private final Map<Integer, Integer> deckNeed = new HashMap<>();
	private final TextView status;
	/** The open takeover dialog (null: none) and what it showed, so it is rebuilt only when that changes. */
	private Deck dialogDeck;
	private String dialogKey = "";
	private int selected = -1;
	private boolean bound;

	TagForce3DeckView(Context c, Source source, Runnable close) {
		super(c);
		this.source = source;
		setBackground(TagForce3Gx.page(c));
		LinearLayout column = column(c);
		int pad = dp(c, 6);
		column.setPadding(pad, pad, pad, pad);
		addView(column, new LayoutParams(-1, -1));

		LinearLayout header = row(c);
		header.setGravity(Gravity.CENTER_VERTICAL);
		header.addView(new TagForce3Icons.Glyph(c, Shape.DECKS, GOLD), new LinearLayout.LayoutParams(dp(c, 28), dp(c, 28)));
		TextView title = label(c, GX ? 22 : 20, GOLD, true);
		TagForce3Gx.heading(title, GX);
		title.setText(R.string.tagforce_deck_db);
		title.setSingleLine(true);
		title.setEllipsize(TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
		titleParams.leftMargin = dp(c, 6);
		header.addView(title, titleParams);
		header.addView(iconChip(c, Shape.SEARCH, R.string.tagforce_db_search, this::openSearch), chipParams(c));
		filterIcon = new TagForce3Icons.Glyph(c, Shape.FILTER, TEXT);
		header.addView(iconChip(c, filterIcon, R.string.tagforce_db_filter, this::openFilter), chipParams(c));
		viewIcon = new TagForce3Icons.Glyph(c, Shape.LIST, TEXT);
		header.addView(iconChip(c, viewIcon, R.string.tagforce_db_view, this::toggleView), chipParams(c));
		header.addView(iconChip(c, Shape.CLOSE, R.string.tagforce_back, close), chipParams(c));
		column.addView(header, new LinearLayout.LayoutParams(-1, -2));

		tabs = row(c);
		LinearLayout.LayoutParams tabsParams = new LinearLayout.LayoutParams(-1, dp(c, 40));
		tabsParams.topMargin = dp(c, 4);
		tabs.setBackground(TagForce3SettingsView.box(c, PANEL, FRAME, 8));
		column.addView(tabs, tabsParams);
		for (Tab t : Tab.values()) {
			LinearLayout button = row(c);
			button.setGravity(Gravity.CENTER);
			button.setTag(t);
			button.addView(new TagForce3Icons.Glyph(c, t.icon, TEXT), new LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)));
			TextView text = label(c, 14, TEXT, true);
			text.setText(t.title);
			text.setSingleLine(true);
			text.setEllipsize(TextUtils.TruncateAt.END);
			LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-2, -2);
			textParams.leftMargin = dp(c, 4);
			button.addView(text, textParams);
			button.setContentDescription(c.getString(t.title));
			button.setOnClickListener(v -> showTab(t));
			tabs.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
		}

		panel = column(c);
		panel.setBackground(TagForce3SettingsView.box(c, PANEL, FRAME, 10));
		panel.setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 6));
		LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, 0, 1);
		panelParams.topMargin = dp(c, 5);
		column.addView(panel, panelParams);

		LinearLayout bar = row(c);
		bar.setGravity(Gravity.CENTER_VERTICAL);
		bar.setMinimumHeight(dp(c, 36));
		panelBack = row(c);
		panelBack.setGravity(Gravity.CENTER_VERTICAL);
		panelBack.setClickable(true);
		panelBack.setContentDescription(c.getString(R.string.tagforce_back));
		panelBack.setOnClickListener(v -> back());
		panelIcon = new TagForce3Icons.Glyph(c, Shape.BACK, GOLD);
		panelBack.addView(panelIcon, new LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)));
		panelTitle = label(c, 17, GOLD, true);
		panelTitle.setSingleLine(true);
		panelTitle.setEllipsize(TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams panelTitleParams = new LinearLayout.LayoutParams(0, -2, 1);
		panelTitleParams.leftMargin = dp(c, 4);
		panelBack.addView(panelTitle, panelTitleParams);
		bar.addView(panelBack, new LinearLayout.LayoutParams(0, dp(c, 36), 1));
		barActions = row(c);
		barActions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
		bar.addView(barActions, new LinearLayout.LayoutParams(-2, -2));
		panel.addView(bar, new LinearLayout.LayoutParams(-1, -2));

		chips = row(c);
		panel.addView(chips, new LinearLayout.LayoutParams(-1, -2));
		LinearLayout body = row(c);
		LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, 0, 1);
		bodyParams.topMargin = dp(c, 3);
		panel.addView(body, bodyParams);
		left = column(c);
		body.addView(left, new LinearLayout.LayoutParams(0, -1, 58));
		FrameLayout lists = new FrameLayout(c);
		list = new ListView(c);
		list.setDivider(new android.graphics.drawable.ColorDrawable(0));
		list.setDividerHeight(dp(c, 4));
		list.setSelector(android.R.color.transparent);
		list.setOnItemClickListener((parent, view, index, id) -> tap(index));
		scrollbars(list);
		lists.addView(list, new LayoutParams(-1, -1));
		grid = new GridView(c);
		grid.setColumnWidth(dp(c, 60));
		grid.setNumColumns(GridView.AUTO_FIT);
		grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
		grid.setHorizontalSpacing(dp(c, 4));
		grid.setVerticalSpacing(dp(c, 4));
		grid.setSelector(android.R.color.transparent);
		grid.setOnItemClickListener((parent, view, index, id) -> tap(index));
		scrollbars(grid);
		lists.addView(grid, new LayoutParams(-1, -1));
		left.addView(lists, new LinearLayout.LayoutParams(-1, 0, 1));
		position = label(c, 12, MUTED, false);
		position.setGravity(Gravity.CENTER);
		left.addView(position, new LinearLayout.LayoutParams(-1, -2));

		right = column(c);
		right.setBackground(TagForce3SettingsView.box(c, INSET, FRAME, 8));
		int inner = dp(c, 6);
		right.setPadding(inner, inner, inner, inner);
		LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(0, -1, 42);
		rightParams.leftMargin = dp(c, 6);
		body.addView(right, rightParams);

		status = label(c, 13, TEXT, true);
		status.setGravity(Gravity.CENTER_VERTICAL);
		status.setMaxLines(2);
		status.setEllipsize(TextUtils.TruncateAt.END);
		status.setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2));
		status.setVisibility(GONE);
		LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
		statusParams.topMargin = dp(c, 4);
		column.addView(status, statusParams);

		overlay = new FrameLayout(c);
		overlay.setBackgroundColor(GX ? 0xE601040B : 0xE6081226);
		overlay.setClickable(true);
		overlay.setVisibility(GONE);
		addView(overlay, new LayoutParams(-1, -1));

		bound = true;
		source.refreshSave();
		rebuild();
	}

	private static LinearLayout.LayoutParams chipParams(Context c) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(c, 46), dp(c, 40));
		params.leftMargin = dp(c, 4);
		return params;
	}

	private static View iconChip(Context c, Shape shape, int description, Runnable action) {
		return iconChip(c, new TagForce3Icons.Glyph(c, shape, TEXT), description, action);
	}

	private static View iconChip(Context c, TagForce3Icons.Glyph glyph, int description, Runnable action) {
		FrameLayout chip = new FrameLayout(c);
		chip.setBackground(TagForce3SettingsView.chip(c, "", () -> {}).getBackground());
		int inset = dp(c, 9);
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -1);
		params.setMargins(inset, inset, inset, inset);
		chip.addView(glyph, params);
		chip.setClickable(true);
		chip.setFocusable(true);
		chip.setContentDescription(c.getString(description));
		chip.setOnClickListener(v -> action.run());
		return chip;
	}

	/** New data from the source (art, card text, save, summaries): rebinds what is shown. */
	void dataChanged() {
		if (!bound) return;
		showStatus();
		if (dialogDeck != null && !dialogKey.equals(takeoverKey(dialogDeck))) openTakeover(dialogDeck);
		if (items.isEmpty() || needsRebuild) {
			rebuild();
			return;
		}
		adapter.notifyDataSetChanged();
		if (!previewKey().equals(shownPreview)) preview();
	}

	private boolean needsRebuild;
	private String shownPreview = "";

	/** What the preview shows: rebuilt only when this changes, so a scrolled card text stays where it is. */
	private String previewKey() {
		Item item = selected >= 0 && selected < items.size() ? items.get(selected) : null;
		if (item == null) return "-";
		return switch (item.kind) {
			case Item.OWNER -> "o" + item.owner + (source.portrait(item.owner) != null);
			case Item.GROUP -> "g" + state.dimension + item.group;
			case Item.DECK -> "d" + item.deck.key + (source.thumb(source.index().summary(item.deck, source::brief).cover) != null)
				+ source.collectionKnown() + source.favorite(item.deck.key);
			case Item.CARD -> "c" + selected + item.card + (source.card(item.card) != null) + (source.art(item.card) != null)
				+ (source.thumb(item.card) != null) + source.copies(item.card) + source.writeBlock() + source.actionBusy();
			default -> "m" + selected;
		};
	}

	/** Called when the save or the summaries changed: lists may have new entries. */
	void listsChanged() {
		needsRebuild = true;
		dataChanged();
	}

	// --- Navigation ---

	private void showTab(Tab tab) {
		if (state.tab == tab && state.level == firstLevel(tab)) return;
		state.tab = tab;
		state.level = firstLevel(tab);
		state.deck = -1;
		state.card = 0;
		if (tab == Tab.OWN) source.refreshSave();
		rebuild();
	}

	private static int firstLevel(Tab tab) { return tab == Tab.OWN || tab == Tab.FAVORITES ? 1 : 0; }

	private void back() {
		if (!state.query.isEmpty() && state.level <= 1) {
			state.query = "";
		} else if (state.level > firstLevel(state.tab)) {
			state.level--;
			if (state.level < 2) state.card = 0;
		} else {
			return;
		}
		rebuild();
	}

	private void tap(int index) {
		if (index < 0 || index >= items.size()) return;
		Item item = items.get(index);
		if (item.kind == Item.MESSAGE) return;
		if (index != selected) {
			select(index);
			return;
		}
		switch (item.kind) {
			case Item.OWNER -> {
				state.owner = item.owner;
				state.level = 1;
				state.deck = -1;
				rebuild();
			}
			case Item.GROUP -> {
				state.group = item.group;
				state.level = 1;
				state.deck = -1;
				rebuild();
			}
			case Item.DECK -> open(item.deck);
			case Item.CARD -> {
				Bitmap art = source.art(item.card);
				TagForce3Data.Card card = source.card(item.card);
				if (art != null && card != null) source.zoom(art, card.name);
			}
			default -> {}
		}
	}

	private void open(Deck deck) {
		state.deck = deck.key;
		state.level = 2;
		state.card = 0;
		Section first = deck.main.length > 0 ? Section.MAIN : deck.extra.length > 0 ? Section.EXTRA : Section.SIDE;
		state.section = first;
		rebuild();
	}

	private void select(int index) {
		selected = index;
		Item item = index >= 0 && index < items.size() ? items.get(index) : null;
		if (item != null) {
			switch (item.kind) {
				case Item.OWNER -> state.owner = item.owner;
				case Item.GROUP -> state.group = item.group;
				case Item.DECK -> state.deck = item.deck.key;
				case Item.CARD -> state.card = index;
				default -> {}
			}
		}
		adapter.notifyDataSetChanged();
		preview();
	}

	// --- Lists ---

	private void rebuild() {
		needsRebuild = false;
		Context c = getContext();
		for (int i = 0; i < tabs.getChildCount(); i++) {
			LinearLayout button = (LinearLayout)tabs.getChildAt(i);
			boolean active = button.getTag() == state.tab;
			// GX: the active tab is gold like the settings tabs; the old design framed it in gold.
			button.setBackground(active ? TagForce3SettingsView.box(c, GX ? GOLD : SELECTED_ROW, GOLD, 8) : null);
			button.setSelected(active);
			int color = active ? (GX ? TagForce3Gx.INK : GOLD) : TEXT;
			((TagForce3Icons.Glyph)button.getChildAt(0)).setColor(color);
			((TextView)button.getChildAt(1)).setTextColor(color);
		}
		filterIcon.setColor(state.filter == Filter.ALL ? TEXT : GOLD);
		viewIcon.setShape(state.grid ? Shape.LIST : Shape.GRID);
		items.clear();
		chips.removeAllViews();
		barActions.removeAllViews();
		selected = -1;
		TagForce3Decks.Database database = source.database();
		TagForce3Decks.Index index = source.index();
		Language language = source.language();
		String title;
		int preselect = 0;
		if (database == null || index == null) {
			title = c.getString(R.string.tagforce_deck_db);
			items.add(Item.message(c.getString(database == null ? R.string.tagforce_db_unavailable : R.string.tagforce_db_loading)));
			state.level = Math.min(state.level, firstLevel(state.tab));
		} else if (!state.query.isEmpty() && state.level <= 1) {
			title = c.getString(R.string.tagforce_db_results, state.query);
			state.level = 1;
			addDecks(searchDecks(database, index));
		} else if (state.level == 2 && deck(database) != null) {
			Deck deck = deck(database);
			title = database.deckName(language, deck) + " (" + deck.size() + ")";
			deckNeed.clear();
			for (int[] entry : TagForce3Decks.counted(deck.all())) deckNeed.put(entry[0], entry[1]);
			if (state.section == Section.MISSING && missing(deck) <= 0) state.section = Section.MAIN;
			sections(deck);
			if (state.section == Section.MISSING) {
				for (int[] entry : TagForce3Decks.counted(deck.all())) {
					if (source.copies(entry[0]) < entry[1]) items.add(Item.card(entry[0], entry[1]));
				}
			} else {
				for (int[] entry : TagForce3Decks.counted(section(deck))) items.add(Item.card(entry[0], entry[1]));
			}
			if (items.isEmpty()) items.add(Item.message(c.getString(R.string.tagforce_db_no_results)));
			preselect = Math.min(state.card, Math.max(0, items.size() - 1));
		} else {
			if (state.level == 2) state.level = 1;
			switch (state.tab) {
				case CHARACTERS -> {
					if (state.level == 0) {
						title = c.getString(R.string.tagforce_db_characters);
						for (int row = 0; row < database.owners.length; row += 3) {
							int owner = database.owners[row];
							items.add(Item.owner(owner, ownerName(owner), database.owners[row + 2]));
							if (owner == state.owner) preselect = items.size() - 1;
						}
					} else {
						title = c.getString(R.string.tagforce_db_owner_decks, ownerName(state.owner));
						List<Deck> decks = new ArrayList<>();
						for (int r : database.recipesOf(state.owner)) decks.add(database.recipes[r]);
						preselect = addDecks(decks);
					}
				}
				case ARCHETYPES -> {
					dimensionChips();
					Map<String, List<Deck>> groups = groups(database, index);
					if (state.level == 0) {
						title = c.getString(R.string.tagforce_db_archetypes);
						for (Map.Entry<String, List<Deck>> entry : groups.entrySet()) {
							items.add(Item.group(entry.getKey(), entry.getValue().size()));
							if (entry.getKey().equals(state.group)) preselect = items.size() - 1;
						}
						if (items.isEmpty()) items.add(Item.message(c.getString(R.string.tagforce_db_no_results)));
					} else {
						title = state.group;
						List<Deck> decks = groups.get(state.group);
						preselect = addDecks(decks == null ? Collections.emptyList() : decks);
					}
				}
				case OWN -> {
					title = c.getString(R.string.tagforce_db_own);
					List<Deck> own = source.ownDecks();
					if (own == null) {
						items.add(Item.message(c.getString(source.saveLoaded() ? R.string.tagforce_db_own_reading : R.string.tagforce_db_no_save)));
					} else if (own.isEmpty()) {
						items.add(Item.message(c.getString(R.string.tagforce_db_own_none)));
					} else {
						preselect = addDecks(own);
					}
				}
				default -> {
					title = c.getString(R.string.tagforce_db_favorites);
					List<Deck> favorites = new ArrayList<>();
					for (Deck deck : database.recipes) if (source.favorite(deck.key)) favorites.add(deck);
					List<Deck> own = source.ownDecks();
					if (own != null) for (Deck deck : own) if (source.favorite(deck.key)) favorites.add(deck);
					if (favorites.isEmpty()) items.add(Item.message(c.getString(R.string.tagforce_db_favorites_none)));
					else preselect = addDecks(favorites);
				}
			}
		}
		if (state.level != 2) deckNeed.clear();
		panelTitle.setText(title);
		showStatus();
		boolean canGoBack = state.level > firstLevel(state.tab) || !state.query.isEmpty();
		panelIcon.setShape(canGoBack ? Shape.BACK : state.tab.icon);
		panelBack.setEnabled(canGoBack);
		boolean tiles = state.grid && hasTiles();
		list.setVisibility(tiles ? GONE : VISIBLE);
		grid.setVisibility(tiles ? VISIBLE : GONE);
		list.setAdapter(tiles ? null : adapter);
		grid.setAdapter(tiles ? adapter : null);
		adapter.notifyDataSetChanged();
		int first = items.isEmpty() || items.get(0).kind == Item.MESSAGE ? -1 : Math.max(0, preselect);
		selected = first;
		if (first >= 0) {
			Item item = items.get(first);
			if (item.kind == Item.DECK) state.deck = item.deck.key;
			if (item.kind == Item.CARD) state.card = first;
			AbsListView view = tiles ? grid : list;
			view.setSelection(first);
		}
		preview();
	}

	private boolean hasTiles() {
		for (Item item : items) if (item.kind == Item.DECK || item.kind == Item.CARD) return true;
		return false;
	}

	private String ownerName(int owner) {
		if (owner == TagForce3Decks.PLAYER) return getContext().getString(R.string.tagforce_db_player);
		TagForce3Decks.Database database = source.database();
		return database == null ? "" : database.ownerName(source.language(), owner);
	}

	private Deck deck(TagForce3Decks.Database database) {
		if (state.deck < 0) return null;
		if (state.deck < database.recipes.length) return database.recipes[state.deck];
		List<Deck> own = source.ownDecks();
		if (own != null) for (Deck deck : own) if (deck.key == state.deck) return deck;
		return null;
	}

	private int[] section(Deck deck) {
		return switch (state.section) {
			case EXTRA -> deck.extra;
			case SIDE -> deck.side;
			default -> deck.main;
		};
	}

	/** Deck rows filtered by the filter; returns the row of the last chosen deck. */
	private int addDecks(List<Deck> decks) {
		int preselect = 0;
		TagForce3Decks.Index index = source.index();
		for (Deck deck : decks) {
			if (!matches(deck, index)) continue;
			items.add(Item.deck(deck));
			if (deck.key == state.deck) preselect = items.size() - 1;
		}
		if (items.isEmpty()) items.add(Item.message(getContext().getString(R.string.tagforce_db_no_results)));
		return preselect;
	}

	private boolean matches(Deck deck, TagForce3Decks.Index index) {
		if (state.filter == Filter.ALL || index == null) return true;
		if (state.filter == Filter.COMPLETE) return missing(deck) == 0;
		Summary summary = index.summary(deck, source::brief);
		return switch (state.filter) {
			case FUSION -> summary.extraFusion > 0;
			case SYNCHRO -> summary.extraSynchro > 0;
			case RITUAL -> summary.rituals > 0;
			default -> true;
		};
	}

	/** Cards of the deck the collection lacks; -1 while the collection is unknown. */
	private int missing(Deck deck) {
		if (!source.collectionKnown()) return -1;
		int missing = 0;
		for (int[] entry : TagForce3Decks.counted(deck.all())) {
			int copies = source.copies(entry[0]);
			missing += Math.max(0, entry[1] - Math.max(0, copies));
		}
		return missing;
	}

	private List<Deck> searchDecks(TagForce3Decks.Database database, TagForce3Decks.Index index) {
		String query = TagForce3Decks.fold(state.query);
		Language language = source.language();
		List<Deck> result = new ArrayList<>();
		List<Deck> all = new ArrayList<>();
		List<Deck> own = source.ownDecks();
		if (own != null) all.addAll(own);
		Collections.addAll(all, database.recipes);
		for (Deck deck : all) {
			boolean hit = TagForce3Decks.fold(database.deckName(language, deck)).contains(query)
				|| (!deck.own() && TagForce3Decks.fold(ownerName(deck.owner)).contains(query));
			if (!hit) {
				for (int id : deck.all()) {
					String name = index.names.get(id);
					if (name == null) {
						TagForce3Data.Brief brief = source.brief(id);
						name = brief == null ? "" : TagForce3Decks.fold(brief.name);
					}
					if (name.contains(query)) {
						hit = true;
						break;
					}
				}
			}
			if (hit) result.add(deck);
		}
		return result;
	}

	/** Archetype groups of the chosen dimension, largest first; mixed decks last. */
	private Map<String, List<Deck>> groups(TagForce3Decks.Database database, TagForce3Decks.Index index) {
		Context c = getContext();
		Language language = source.language();
		Map<String, List<Deck>> groups = new LinkedHashMap<>();
		String mixed = c.getString(R.string.tagforce_db_mixed);
		for (Deck deck : database.recipes) {
			Summary summary = index.summaries[deck.key];
			List<String> keys = new ArrayList<>();
			switch (state.dimension) {
				case TYPE -> keys.add(summary.race == 0 ? mixed : TagForce3Terms.race(language, summary.race));
				case ATTRIBUTE -> keys.add(summary.attribute == 0 ? mixed : TagForce3Terms.attribute(language, summary.attribute));
				case STRATEGY -> {
					for (TagForce3Decks.Strategy strategy : summary.strategies()) keys.add(strategyName(strategy));
				}
				case SERIES -> {
					if (!summary.series.isEmpty()) keys.add(summary.series);
				}
			}
			for (String key : keys) groups.computeIfAbsent(key, k -> new ArrayList<>()).add(deck);
		}
		List<Map.Entry<String, List<Deck>>> entries = new ArrayList<>(groups.entrySet());
		entries.sort((a, b) -> a.getKey().equals(mixed) ? 1 : b.getKey().equals(mixed) ? -1
			: a.getValue().size() != b.getValue().size() ? b.getValue().size() - a.getValue().size() : a.getKey().compareTo(b.getKey()));
		Map<String, List<Deck>> sorted = new LinkedHashMap<>();
		for (Map.Entry<String, List<Deck>> entry : entries) sorted.put(entry.getKey(), entry.getValue());
		return sorted;
	}

	private String strategyName(TagForce3Decks.Strategy strategy) {
		return getContext().getString(switch (strategy) {
			case FUSION -> R.string.tagforce_db_fusion;
			case SYNCHRO -> R.string.tagforce_db_synchro;
			case RITUAL -> R.string.tagforce_db_ritual;
			default -> R.string.tagforce_db_no_extra;
		});
	}

	private void dimensionChips() {
		if (state.level != 0) return;
		Context c = getContext();
		int[] labels = {R.string.tagforce_db_by_type, R.string.tagforce_db_by_attribute, R.string.tagforce_db_by_strategy,
			R.string.tagforce_db_by_series};
		for (Dimension dimension : Dimension.values()) {
			TextView chip = TagForce3SettingsView.chip(c, c.getString(labels[dimension.ordinal()]), () -> {
				state.dimension = dimension;
				state.group = "";
				rebuild();
			});
			chip.setTextSize(12);
			chip.setPadding(dp(c, 2), 0, dp(c, 2), 0);
			chip.setMinWidth(0);
			chip.setSingleLine(true);
			chip.setEllipsize(TextUtils.TruncateAt.END);
			if (dimension == state.dimension) {
				chip.setBackground(TagForce3SettingsView.box(c, GOLD, GOLD, 8));
				chip.setTextColor(GX ? TagForce3Gx.INK : BACKGROUND);
			}
			LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(c, 34), 1);
			params.leftMargin = chips.getChildCount() == 0 ? 0 : dp(c, 3);
			params.bottomMargin = dp(c, 4);
			chips.addView(chip, params);
		}
	}

	private void sections(Deck deck) {
		Context c = getContext();
		int[] labels = {R.string.tagforce_db_main, R.string.tagforce_db_extra, R.string.tagforce_db_side, R.string.tagforce_db_missing};
		int[] counts = {deck.main.length, deck.extra.length, deck.side.length, Math.max(0, missing(deck))};
		for (Section section : Section.values()) {
			int count = counts[section.ordinal()];
			TextView chip = TagForce3SettingsView.chip(c, c.getString(labels[section.ordinal()]) + " (" + count + ")", () -> {
				state.section = section;
				state.card = 0;
				rebuild();
			});
			chip.setTextSize(12);
			chip.setPadding(dp(c, 2), 0, dp(c, 2), 0);
			chip.setMinWidth(0);
			chip.setSingleLine(true);
			chip.setEllipsize(TextUtils.TruncateAt.END);
			chip.setEnabled(count > 0);
			if (section == state.section) {
				chip.setBackground(TagForce3SettingsView.box(c, GOLD, GOLD, 8));
				chip.setTextColor(GX ? TagForce3Gx.INK : BACKGROUND);
			} else if (section == Section.MISSING && count > 0) {
				chip.setTextColor(MISSING);
			}
			LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(c, 34), 1);
			params.leftMargin = chips.getChildCount() == 0 ? 0 : dp(c, 3);
			params.bottomMargin = dp(c, 4);
			chips.addView(chip, params);
		}
		TagForce3Icons.Glyph star = new TagForce3Icons.Glyph(c, source.favorite(deck.key) ? Shape.STAR_FILLED : Shape.STAR, GOLD);
		View favorite = iconChip(c, star, R.string.tagforce_db_favorite, () -> {
			source.setFavorite(deck.key, !source.favorite(deck.key));
			star.setShape(source.favorite(deck.key) ? Shape.STAR_FILLED : Shape.STAR);
		});
		barActions.addView(favorite, new LinearLayout.LayoutParams(dp(c, 40), dp(c, 34)));
		if (deck.key != TagForce3Decks.CURRENT_KEY) {
			TextView take = TagForce3SettingsView.chip(c, c.getString(R.string.tagforce_db_take), () -> openTakeover(deck));
			take.setTextSize(13);
			take.setTextColor(GOLD);
			take.setBackground(GX ? TagForce3Gx.states(c, TagForce3Gx.outline(c, GOLD, 8), 8)
				: TagForce3SettingsView.box(c, SELECTED_ROW, GOLD, 8));
			take.setPadding(dp(c, 10), 0, dp(c, 10), 0);
			take.setMinWidth(0);
			take.setSingleLine(true);
			LinearLayout.LayoutParams takeParams = new LinearLayout.LayoutParams(-2, dp(c, 34));
			takeParams.leftMargin = dp(c, 4);
			barActions.addView(take, takeParams);
		}
	}

	// --- Preview (right side) ---

	private void preview() {
		shownPreview = previewKey();
		right.removeAllViews();
		Context c = getContext();
		Item item = selected >= 0 && selected < items.size() ? items.get(selected) : null;
		position.setVisibility(item != null && item.kind == Item.CARD ? VISIBLE : GONE);
		if (item == null || item.kind == Item.MESSAGE) {
			TextView hint = label(c, 14, MUTED, false);
			hint.setText(R.string.tagforce_db_hint);
			right.addView(hint, new LinearLayout.LayoutParams(-1, -2));
			return;
		}
		switch (item.kind) {
			case Item.OWNER -> ownerPreview(item);
			case Item.GROUP -> groupPreview(item);
			case Item.DECK -> deckPreview(item.deck);
			case Item.CARD -> cardPreview(item);
			default -> {}
		}
	}

	private void ownerPreview(Item item) {
		Context c = getContext();
		TagForce3Decks.Database database = source.database();
		TagForce3Decks.Index index = source.index();
		Bitmap face = source.portrait(item.owner);
		FrameLayout picture = new FrameLayout(c);
		if (face != null) {
			ImageView image = new ImageView(c);
			image.setScaleType(ImageView.ScaleType.FIT_CENTER);
			image.setImageBitmap(face);
			picture.addView(image, new LayoutParams(-1, -1));
		} else {
			picture.addView(initials(c, item.title, 36), new LayoutParams(-1, -1));
		}
		right.addView(picture, new LinearLayout.LayoutParams(-1, 0, 1));
		TextView name = label(c, 17, GOLD, true);
		name.setText(item.title);
		name.setMaxLines(2);
		right.addView(name, new LinearLayout.LayoutParams(-1, -2));
		int[] recipes = database.recipesOf(item.owner);
		Map<String, Integer> themes = new LinkedHashMap<>();
		Set<String> styles = new LinkedHashSet<>();
		for (int r : recipes) {
			Summary summary = index.summaries[r];
			String theme = !summary.series.isEmpty() ? summary.series
				: summary.race != 0 ? TagForce3Terms.race(source.language(), summary.race) : "";
			if (!theme.isEmpty()) themes.merge(theme, 1, Integer::sum);
			for (TagForce3Decks.Strategy strategy : summary.strategies()) styles.add(strategyName(strategy));
		}
		String theme = c.getString(R.string.tagforce_db_mixed);
		int best = 0;
		for (Map.Entry<String, Integer> entry : themes.entrySet()) {
			if (entry.getValue() > best) {
				best = entry.getValue();
				theme = entry.getKey();
			}
		}
		LinearLayout facts = factBox(c);
		fact(facts, R.string.tagforce_db_decks_label, Integer.toString(recipes.length));
		fact(facts, R.string.tagforce_db_theme, theme);
		fact(facts, R.string.tagforce_db_style, TextUtils.join(" / ", styles));
		right.addView(facts, new LinearLayout.LayoutParams(-1, -2));
		right.addView(openButton(c, R.string.tagforce_db_show_decks), openParams(c));
	}

	private void groupPreview(Item item) {
		Context c = getContext();
		TagForce3Decks.Database database = source.database();
		Map<String, List<Deck>> groups = groups(database, source.index());
		List<Deck> decks = groups.get(item.group);
		TextView name = label(c, 18, GOLD, true);
		name.setText(item.group);
		right.addView(name, new LinearLayout.LayoutParams(-1, -2));
		LinearLayout facts = factBox(c);
		fact(facts, R.string.tagforce_db_decks_label, Integer.toString(decks == null ? 0 : decks.size()));
		Set<String> owners = new LinkedHashSet<>();
		if (decks != null) for (Deck deck : decks) if (owners.size() < 6) owners.add(ownerName(deck.owner));
		fact(facts, R.string.tagforce_db_characters, TextUtils.join(", ", owners) + (decks != null && owners.size() >= 6 ? " …" : ""));
		right.addView(facts, new LinearLayout.LayoutParams(-1, -2));
		TextView basis = label(c, 12, MUTED, false);
		basis.setText(switch (state.dimension) {
			case TYPE -> R.string.tagforce_db_basis_type;
			case ATTRIBUTE -> R.string.tagforce_db_basis_attribute;
			case STRATEGY -> R.string.tagforce_db_basis_strategy;
			case SERIES -> R.string.tagforce_db_basis_series;
		});
		LinearLayout.LayoutParams basisParams = new LinearLayout.LayoutParams(-1, 0, 1);
		basisParams.topMargin = dp(c, 6);
		right.addView(basis, basisParams);
		right.addView(openButton(c, R.string.tagforce_db_show_decks), openParams(c));
	}

	private void deckPreview(Deck deck) {
		Context c = getContext();
		TagForce3Decks.Database database = source.database();
		Summary summary = source.index().summary(deck, source::brief);
		TextView name = label(c, 16, GOLD, true);
		name.setText(database.deckName(source.language(), deck));
		name.setMaxLines(2);
		name.setEllipsize(TextUtils.TruncateAt.END);
		right.addView(name, new LinearLayout.LayoutParams(-1, -2));
		TextView owner = label(c, 12, MUTED, false);
		owner.setText(deck.own() ? c.getString(deck.key == TagForce3Decks.CURRENT_KEY ? R.string.tagforce_db_current
			: R.string.tagforce_db_user_recipe) : ownerName(deck.owner));
		right.addView(owner, new LinearLayout.LayoutParams(-1, -2));

		LinearLayout top = row(c);
		top.setGravity(Gravity.CENTER_VERTICAL);
		ImageView cover = new ImageView(c);
		cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
		Bitmap thumb = source.thumb(summary.cover);
		cover.setImageBitmap(thumb);
		cover.setBackground(TagForce3SettingsView.box(c, BACKGROUND, GOLD, 4));
		int pad = dp(c, 2);
		cover.setPadding(pad, pad, pad, pad);
		top.addView(cover, new LinearLayout.LayoutParams(dp(c, 64), dp(c, 64)));
		LinearLayout counts = column(c);
		counts.addView(count(c, R.string.tagforce_db_main, deck.main.length));
		counts.addView(count(c, R.string.tagforce_db_extra, deck.extra.length));
		counts.addView(count(c, R.string.tagforce_db_side, deck.side.length));
		LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(0, -2, 1);
		countParams.leftMargin = dp(c, 8);
		top.addView(counts, countParams);
		LinearLayout.LayoutParams topParams = new LinearLayout.LayoutParams(-1, -2);
		topParams.topMargin = dp(c, 4);
		right.addView(top, topParams);

		LinearLayout kinds = row(c);
		kinds.addView(kindBox(c, R.string.tagforce_db_monsters, summary.monsters, MONSTER), new LinearLayout.LayoutParams(0, -2, 1));
		kinds.addView(kindBox(c, R.string.tagforce_db_spells, summary.spells, SPELL), kindParams(c));
		kinds.addView(kindBox(c, R.string.tagforce_db_traps, summary.traps, TRAP), kindParams(c));
		LinearLayout.LayoutParams kindsParams = new LinearLayout.LayoutParams(-1, -2);
		kindsParams.topMargin = dp(c, 6);
		right.addView(kinds, kindsParams);

		TextView owned = label(c, 12, TEXT, false);
		int missing = missing(deck);
		owned.setText(missing < 0 ? c.getString(R.string.tagforce_db_collection_unknown)
			: c.getString(R.string.tagforce_db_owned, deck.size() - missing, deck.size()));
		owned.setTextColor(missing < 0 ? MUTED : missing == 0 ? OWNED : TEXT);
		LinearLayout.LayoutParams ownedParams = new LinearLayout.LayoutParams(-1, 0, 1);
		ownedParams.topMargin = dp(c, 6);
		right.addView(owned, ownedParams);

		LinearLayout actions = row(c);
		TagForce3Icons.Glyph star = new TagForce3Icons.Glyph(c, source.favorite(deck.key) ? Shape.STAR_FILLED : Shape.STAR, GOLD);
		actions.addView(iconChip(c, star, R.string.tagforce_db_favorite, () -> {
			source.setFavorite(deck.key, !source.favorite(deck.key));
			star.setShape(source.favorite(deck.key) ? Shape.STAR_FILLED : Shape.STAR);
			adapter.notifyDataSetChanged();
		}), new LinearLayout.LayoutParams(dp(c, 44), dp(c, 40)));
		LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(0, dp(c, 40), 1);
		openParams.leftMargin = dp(c, 6);
		actions.addView(openButton(c, R.string.tagforce_db_open), openParams);
		right.addView(actions, new LinearLayout.LayoutParams(-1, -2));
	}

	private void cardPreview(Item item) {
		Context c = getContext();
		int cardCount = 0;
		for (Item i : items) if (i.kind == Item.CARD) cardCount++;
		position.setText(c.getString(R.string.tagforce_db_position, selected + 1, cardCount));
		TagForce3Data.Card card = source.card(item.card);
		TextView name = label(c, 15, GX ? TagForce3Gx.INK : BACKGROUND, true);
		name.setBackground(TagForce3SettingsView.box(c, GOLD, GOLD, 6));
		name.setPadding(dp(c, 6), dp(c, 2), dp(c, 6), dp(c, 2));
		name.setMaxLines(2);
		name.setEllipsize(TextUtils.TruncateAt.END);
		name.setText(card != null ? card.name : c.getString(R.string.tagforce_card_loading));
		right.addView(name, new LinearLayout.LayoutParams(-1, -2));

		LinearLayout top = row(c);
		ImageView art = new ImageView(c);
		art.setScaleType(ImageView.ScaleType.FIT_CENTER);
		Bitmap image = source.art(item.card);
		art.setImageBitmap(image != null ? image : source.thumb(item.card));
		art.setBackground(TagForce3SettingsView.box(c, BACKGROUND, frameColor(source.brief(item.card)), 4));
		int pad = dp(c, 2);
		art.setPadding(pad, pad, pad, pad);
		art.setOnClickListener(v -> {
			Bitmap full = source.art(item.card);
			if (full != null && card != null) source.zoom(full, card.name);
		});
		art.setContentDescription(card == null ? null : c.getString(R.string.tagforce_zoom_art, card.name));
		top.addView(art, new LinearLayout.LayoutParams(dp(c, 82), dp(c, 82)));
		LinearLayout facts = column(c);
		if (card != null) {
			if (card.monster) {
				TagForce3Icons.Level stars = new TagForce3Icons.Level(c);
				stars.bind(card, card.level > 0 ? c.getString(R.string.tagforce_level, card.level) : null);
				facts.addView(stars, new LinearLayout.LayoutParams(-2, dp(c, 16)));
				LinearLayout attribute = row(c);
				attribute.setGravity(Gravity.CENTER_VERTICAL);
				TagForce3Icons.Attribute badge = new TagForce3Icons.Attribute(c);
				badge.bind(card);
				attribute.addView(badge, new LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)));
				TextView attributeName = label(c, 12, TEXT, true);
				attributeName.setText(card.attribute);
				LinearLayout.LayoutParams attrParams = new LinearLayout.LayoutParams(-2, -2);
				attrParams.leftMargin = dp(c, 4);
				attribute.addView(attributeName, attrParams);
				facts.addView(attribute, new LinearLayout.LayoutParams(-2, -2));
			}
			TextView type = label(c, 11, TYPE, true);
			type.setText("[" + card.type + "]");
			type.setMaxLines(2);
			facts.addView(type, new LinearLayout.LayoutParams(-1, -2));
			if (card.monster) {
				TextView values = label(c, 13, TEXT, true);
				values.setText(c.getString(R.string.tagforce_db_atk_def, value(card.attack), value(card.defense)));
				facts.addView(values, new LinearLayout.LayoutParams(-1, -2));
			}
		}
		LinearLayout.LayoutParams factsParams = new LinearLayout.LayoutParams(0, -2, 1);
		factsParams.leftMargin = dp(c, 6);
		top.addView(facts, factsParams);
		LinearLayout.LayoutParams topParams = new LinearLayout.LayoutParams(-1, -2);
		topParams.topMargin = dp(c, 4);
		right.addView(top, topParams);

		int copies = source.copies(item.card);
		int need = deckNeed.getOrDefault(item.card, item.count);
		TextView owned = label(c, 12, TEXT, true);
		owned.setText(copies < 0 ? c.getString(R.string.tagforce_db_in_deck, need)
			: c.getString(R.string.tagforce_db_stock, need, copies, Math.max(0, need - copies)));
		owned.setTextColor(copies < 0 ? MUTED : copies >= need ? OWNED : MISSING);
		right.addView(owned, new LinearLayout.LayoutParams(-1, -2));
		TagForce3Decks.Database database = source.database();
		Deck deck = deck(database);
		if (copies >= 0 && copies < need && card != null) {
			boolean can = source.writeBlock() == 0 && !source.actionBusy();
			int lacking = need - copies;
			TextView add = TagForce3SettingsView.chip(c, c.getString(R.string.tagforce_db_add_card, lacking), () -> {
				Map<Integer, Integer> wanted = new LinkedHashMap<>();
				wanted.put(item.card, need);
				source.addCards(wanted, card.name);
			});
			add.setTextSize(13);
			add.setTextColor(can ? GOLD : MUTED);
			add.setEnabled(can);
			add.setSingleLine(true);
			add.setEllipsize(TextUtils.TruncateAt.END);
			LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-1, dp(c, 40));
			addParams.topMargin = dp(c, 4);
			right.addView(add, addParams);
			if (!can && source.writeBlock() != 0) {
				TextView why = label(c, 11, MUTED, false);
				why.setText(source.writeBlock());
				why.setMaxLines(2);
				right.addView(why, new LinearLayout.LayoutParams(-1, -2));
			}
		}
		if (deck != null) {
			for (int id : deck.destiny) {
				if (id == item.card) {
					TextView favorite = label(c, 12, GOLD, false);
					favorite.setText(R.string.tagforce_db_favorite_card);
					right.addView(favorite, new LinearLayout.LayoutParams(-1, -2));
					break;
				}
			}
		}
		if (copies >= 0 && copies < item.count) {
			int[] packs = database.packsFor(item.card);
			List<String> names = new ArrayList<>();
			for (int p : packs) {
				for (TagForce3Decks.Pack pack : database.packs) if (pack.index == p) names.add(database.packName(source.language(), pack));
			}
			TextView boosters = label(c, 12, MUTED, false);
			boosters.setText(names.isEmpty() ? c.getString(R.string.tagforce_db_packs_none)
				: c.getString(R.string.tagforce_db_packs, TextUtils.join(", ", names)));
			right.addView(boosters, new LinearLayout.LayoutParams(-1, -2));
		}

		ScrollView scroll = new ScrollView(c);
		scrollbars(scroll);
		TextView text = label(c, 13, TEXT, false);
		text.setLineSpacing(0, 1.05f);
		text.setText(card != null ? card.description : "");
		scroll.addView(text, new FrameLayout.LayoutParams(-1, -2));
		LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1);
		scrollParams.topMargin = dp(c, 4);
		right.addView(scroll, scrollParams);
	}

	private static String value(int number) { return number < 0 ? "?" : Integer.toString(number); }

	private TextView openButton(Context c, int title) {
		TextView open = TagForce3SettingsView.chip(c, c.getString(title) + "  ›", () -> {
			if (selected < 0 || selected >= items.size()) return;
			Item item = items.get(selected);
			if (item.kind == Item.DECK) open(item.deck);
			else tap(selected);
		});
		if (GX) {
			// The call to action of a preview: gold like "Öffnen" in the main menu.
			open.setBackground(TagForce3Gx.goldButton(c, 8));
			open.setTextColor(TagForce3Gx.INK);
		} else {
			open.setTextColor(GOLD);
		}
		return open;
	}

	private static LinearLayout.LayoutParams openParams(Context c) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(c, 40));
		params.topMargin = dp(c, 6);
		return params;
	}

	private static LinearLayout factBox(Context c) {
		LinearLayout facts = column(c);
		facts.setBackground(TagForce3SettingsView.box(c, PANEL, FRAME, 6));
		int pad = dp(c, 6);
		facts.setPadding(pad, pad / 2, pad, pad / 2);
		return facts;
	}

	private static void fact(LinearLayout box, int label, String value) {
		Context c = box.getContext();
		TextView line = label(c, 13, TEXT, false);
		line.setText(c.getString(label) + ":  " + value);
		line.setMaxLines(3);
		line.setEllipsize(TextUtils.TruncateAt.END);
		box.addView(line, new LinearLayout.LayoutParams(-1, -2));
	}

	private static TextView count(Context c, int label, int value) {
		TextView line = label(c, 13, TEXT, false);
		line.setText(c.getString(label) + ":  " + value);
		return line;
	}

	private static View kindBox(Context c, int label, int value, int color) {
		LinearLayout box = column(c);
		box.setGravity(Gravity.CENTER);
		box.setBackground(TagForce3SettingsView.box(c, INSET, color, 6));
		TextView title = label(c, 12, GX ? TagForce3Gx.INK : BACKGROUND, true);
		title.setText(label);
		title.setGravity(Gravity.CENTER);
		title.setSingleLine(true);
		title.setBackground(TagForce3SettingsView.box(c, color, color, 6));
		box.addView(title, new LinearLayout.LayoutParams(-1, -2));
		TextView number = label(c, 16, TEXT, true);
		number.setText(Integer.toString(value));
		number.setGravity(Gravity.CENTER);
		box.addView(number, new LinearLayout.LayoutParams(-1, -2));
		box.setContentDescription(c.getString(label) + " " + value);
		return box;
	}

	private static LinearLayout.LayoutParams kindParams(Context c) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
		params.leftMargin = dp(c, 4);
		return params;
	}

	/** Frame colour of a card tile by kind, like the card frames of the game. */
	static int frameColor(TagForce3Data.Brief card) {
		if (card == null) return BORDER;
		if (card.category == 2) return SPELL;
		if (card.category == 3) return TRAP;
		if (card.fusion()) return FUSION;
		if (card.synchro()) return SYNCHRO;
		if (card.ritual()) return RITUAL;
		return MONSTER;
	}

	private static TextView initials(Context c, String name, int sp) {
		TextView text = label(c, sp, GOLD, true);
		StringBuilder initials = new StringBuilder();
		for (String word : name.split("\\s+")) {
			if (!word.isEmpty() && initials.length() < 2) initials.appendCodePoint(word.codePointAt(0));
		}
		text.setText(initials.toString().toUpperCase(java.util.Locale.ROOT));
		text.setGravity(Gravity.CENTER);
		text.setBackground(TagForce3SettingsView.box(c, SELECTED_ROW, FRAME, 6));
		return text;
	}

	// --- Search and filter (shown above the database, on the lower screen) ---

	private void openSearch() {
		Context c = getContext();
		overlay.removeAllViews();
		LinearLayout box = column(c);
		box.setBackground(TagForce3SettingsView.box(c, PANEL, GOLD, 10));
		int pad = dp(c, 8);
		box.setPadding(pad, pad, pad, pad);
		TextView field = label(c, 18, TEXT, true);
		field.setBackground(TagForce3SettingsView.box(c, INSET, FRAME, 8));
		field.setPadding(pad, 0, pad, 0);
		field.setGravity(Gravity.CENTER_VERTICAL);
		field.setSingleLine(true);
		field.setEllipsize(TextUtils.TruncateAt.START);
		StringBuilder query = new StringBuilder(state.query);
		Runnable show = () -> {
			field.setText(query.length() == 0 ? c.getString(R.string.tagforce_db_search_hint) : query + "▏");
			field.setTextColor(query.length() == 0 ? MUTED : TEXT);
		};
		show.run();
		box.addView(field, new LinearLayout.LayoutParams(-1, dp(c, 42)));
		String[] rows = {"1234567890", "QWERTZUIOPÜ", "ASDFGHJKLÖÄ", "YXCVBNM-.'"};
		for (String keys : rows) {
			LinearLayout line = row(c);
			for (int i = 0; i < keys.length(); i++) {
				char key = keys.charAt(i);
				TextView button = TagForce3SettingsView.chip(c, String.valueOf(key), () -> {
					if (query.length() < 32) query.append(Character.toLowerCase(key));
					show.run();
				});
				button.setPadding(0, 0, 0, 0);
				button.setMinWidth(0);
				LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(c, 40), 1);
				params.setMargins(dp(c, 2), dp(c, 3), dp(c, 2), 0);
				line.addView(button, params);
			}
			box.addView(line, new LinearLayout.LayoutParams(-1, -2));
		}
		LinearLayout actions = row(c);
		actions.addView(keyChip(c, R.string.tagforce_db_key_space, () -> {
			if (query.length() > 0 && query.length() < 32 && query.charAt(query.length() - 1) != ' ') query.append(' ');
			show.run();
		}), new LinearLayout.LayoutParams(0, dp(c, 42), 2));
		actions.addView(keyChip(c, R.string.tagforce_db_key_delete, () -> {
			if (query.length() > 0) query.setLength(query.length() - 1);
			show.run();
		}), keyParams(c));
		actions.addView(keyChip(c, R.string.tagforce_db_key_clear, () -> {
			query.setLength(0);
			show.run();
		}), keyParams(c));
		TextView done = keyChip(c, R.string.tagforce_db_key_done, () -> {
			state.query = query.toString().trim();
			state.deck = -1;
			if (state.query.isEmpty() && state.level == 1 && state.tab != Tab.OWN && state.tab != Tab.FAVORITES) state.level = 0;
			closeOverlay();
			rebuild();
		});
		done.setTextColor(GOLD);
		actions.addView(done, keyParams(c));
		LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
		actionParams.topMargin = dp(c, 4);
		box.addView(actions, actionParams);
		FrameLayout.LayoutParams boxParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
		boxParams.setMargins(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
		overlay.addView(box, boxParams);
		overlay.setOnClickListener(v -> closeOverlay());
		overlay.setVisibility(VISIBLE);
	}

	private static TextView keyChip(Context c, int label, Runnable action) {
		TextView chip = TagForce3SettingsView.chip(c, c.getString(label), action);
		chip.setTextSize(13);
		chip.setPadding(dp(c, 4), 0, dp(c, 4), 0);
		chip.setMinWidth(0);
		return chip;
	}

	private static LinearLayout.LayoutParams keyParams(Context c) {
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(c, 42), 1);
		params.leftMargin = dp(c, 4);
		return params;
	}

	private void openFilter() {
		Context c = getContext();
		overlay.removeAllViews();
		LinearLayout box = column(c);
		box.setBackground(TagForce3SettingsView.box(c, PANEL, GOLD, 10));
		int pad = dp(c, 8);
		box.setPadding(pad, pad, pad, pad);
		TextView title = label(c, GX ? 19 : 17, GOLD, true);
		TagForce3Gx.heading(title, GX);
		title.setText(R.string.tagforce_db_filter);
		box.addView(title, new LinearLayout.LayoutParams(-1, -2));
		int[] labels = {R.string.tagforce_db_filter_all, R.string.tagforce_db_fusion, R.string.tagforce_db_synchro,
			R.string.tagforce_db_ritual, R.string.tagforce_db_filter_complete};
		for (Filter filter : Filter.values()) {
			TextView option = TagForce3SettingsView.chip(c, c.getString(labels[filter.ordinal()]), () -> {
				state.filter = filter;
				closeOverlay();
				rebuild();
			});
			option.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
			if (filter == state.filter) {
				option.setBackground(TagForce3SettingsView.box(c, GOLD, GOLD, 8));
				option.setTextColor(GX ? TagForce3Gx.INK : BACKGROUND);
			}
			if (filter == Filter.COMPLETE && !source.collectionKnown()) option.setEnabled(false);
			LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(c, 42));
			params.topMargin = dp(c, 4);
			box.addView(option, params);
		}
		TextView note = label(c, 12, MUTED, false);
		note.setText(R.string.tagforce_db_filter_help);
		LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
		noteParams.topMargin = dp(c, 6);
		box.addView(note, noteParams);
		FrameLayout.LayoutParams boxParams = new FrameLayout.LayoutParams(dp(c, 300), -2, Gravity.CENTER);
		overlay.addView(box, boxParams);
		overlay.setOnClickListener(v -> closeOverlay());
		overlay.setVisibility(VISIBLE);
	}

	private void closeOverlay() {
		dialogDeck = null;
		dialogKey = "";
		overlay.setVisibility(GONE);
		overlay.removeAllViews();
	}

	// --- Taking a deck over (confirmation on the lower screen) and the result line ---

	private void showStatus() {
		String result = source.actionResult();
		status.setVisibility(result == null ? GONE : VISIBLE);
		if (result == null) return;
		status.setText(result);
		boolean busy = source.actionBusy();
		int color = busy ? GOLD : source.actionFailed() ? MISSING : OWNED;
		status.setTextColor(color);
		status.setBackground(TagForce3SettingsView.box(getContext(), INSET, color, 8));
	}

	/** What the dialog shows; it is rebuilt when this changes (collection read, place, a running action). */
	private String takeoverKey(Deck deck) {
		TagForce3Decks.Plan plan = source.plan(deck);
		TagForce3Decks.Backup backup = source.backup();
		return deck.key + "/" + (plan == null ? "-" : plan.owned + "," + plan.lacking + "," + plan.banned.size() + "," + plan.unavailable.size())
			+ "/" + (backup == null ? "-" : backup.slot + "," + backup.existing) + "/" + source.writeBlock() + "/" + source.actionBusy();
	}

	private void openTakeover(Deck deck) {
		Context c = getContext();
		TagForce3Decks.Database database = source.database();
		if (database == null) return;
		if (dialogDeck == null) source.refreshSave();
		dialogDeck = deck;
		dialogKey = takeoverKey(deck);
		overlay.removeAllViews();
		String name = database.deckName(source.language(), deck);
		TagForce3Decks.Plan plan = source.plan(deck);
		TagForce3Decks.Backup backup = source.backup();
		int block = source.writeBlock();

		LinearLayout box = column(c);
		box.setBackground(TagForce3SettingsView.box(c, PANEL, GOLD, 10));
		int pad = dp(c, 10);
		box.setPadding(pad, pad, pad, pad);
		LinearLayout head = row(c);
		head.setGravity(Gravity.CENTER_VERTICAL);
		head.addView(new TagForce3Icons.Glyph(c, Shape.MY_DECK, GOLD), new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)));
		TextView title = label(c, GX ? 20 : 18, GOLD, true);
		TagForce3Gx.heading(title, GX);
		title.setText(R.string.tagforce_take_title);
		LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
		titleParams.leftMargin = dp(c, 6);
		head.addView(title, titleParams);
		box.addView(head, new LinearLayout.LayoutParams(-1, -2));
		TextView deckName = label(c, 16, TEXT, true);
		deckName.setText(name);
		deckName.setMaxLines(2);
		deckName.setEllipsize(TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
		nameParams.topMargin = dp(c, 4);
		box.addView(deckName, nameParams);

		LinearLayout facts = factBox(c);
		fact(facts, R.string.tagforce_take_sections, c.getString(R.string.tagforce_take_sections_value,
			deck.main.length, deck.extra.length, deck.side.length));
		boolean ready = false;
		if (plan == null) {
			fact(facts, R.string.tagforce_take_cards, c.getString(R.string.tagforce_db_collection_unknown));
		} else {
			fact(facts, R.string.tagforce_take_cards, c.getString(R.string.tagforce_take_cards_value, deck.size(), plan.owned, plan.lacking));
			ready = plan.allowed();
		}
		LinearLayout.LayoutParams factsParams = new LinearLayout.LayoutParams(-1, -2);
		factsParams.topMargin = dp(c, 6);
		box.addView(facts, factsParams);

		List<String> notes = new ArrayList<>();
		List<Integer> noteColors = new ArrayList<>();
		if (plan != null && plan.problem != TagForce3Decks.Problem.NONE) {
			notes.add(c.getString(R.string.tagforce_take_invalid));
			noteColors.add(MISSING);
		} else if (plan != null && !plan.banned.isEmpty()) {
			notes.add(c.getString(R.string.tagforce_take_banned, plan.banned.size(), cardNames(plan.banned)));
			noteColors.add(MISSING);
		} else if (plan != null && !plan.unavailable.isEmpty()) {
			notes.add(c.getString(R.string.tagforce_take_unavailable, cardNames(plan.unavailable)));
			noteColors.add(MISSING);
		} else if (plan != null && !plan.complete()) {
			notes.add(c.getResources().getQuantityString(R.plurals.tagforce_take_missing, plan.lacking, plan.lacking, plan.missing.size()));
			noteColors.add(GOLD);
		}
		boolean withoutBackup = false;
		List<Deck> own = source.ownDecks();
		String current = c.getString(R.string.tagforce_db_current);
		if (own != null) for (Deck d : own) if (d.key == TagForce3Decks.CURRENT_KEY) current = database.deckName(source.language(), d);
		if (backup == null) {
			notes.add(c.getString(R.string.tagforce_take_backup_unknown));
			noteColors.add(MUTED);
			ready = false;
		} else if (backup.existing) {
			notes.add(c.getString(R.string.tagforce_take_backup_has, current, backup.slot + 1));
			noteColors.add(TEXT);
		} else if (backup.slot >= 0) {
			notes.add(c.getString(R.string.tagforce_take_backup_will, current, backup.slot + 1));
			noteColors.add(TEXT);
		} else {
			notes.add(c.getString(R.string.tagforce_take_backup_full, current));
			noteColors.add(MISSING);
			withoutBackup = true;
		}
		if (block != 0) {
			notes.add(c.getString(block));
			noteColors.add(MISSING);
			ready = false;
		} else if (source.actionBusy()) {
			ready = false;
		}
		notes.add(c.getString(R.string.tagforce_take_keep));
		noteColors.add(MUTED);
		for (int i = 0; i < notes.size(); i++) {
			TextView note = label(c, 13, noteColors.get(i), false);
			note.setText(notes.get(i));
			LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
			noteParams.topMargin = dp(c, 5);
			box.addView(note, noteParams);
		}

		LinearLayout actions = row(c);
		actions.addView(keyChip(c, R.string.tagforce_take_cancel, this::closeOverlay), new LinearLayout.LayoutParams(0, dp(c, 46), 1));
		if (plan != null && !plan.complete() && plan.problem == TagForce3Decks.Problem.NONE) {
			boolean canAdd = block == 0 && !source.actionBusy();
			TextView addOnly = keyChip(c, R.string.tagforce_take_add_only, () -> {
				closeOverlay();
				source.addCards(new LinkedHashMap<>(plan.needed), c.getString(R.string.tagforce_take_add_label, name));
			});
			addOnly.setEnabled(canAdd);
			addOnly.setTextColor(canAdd ? TEXT : MUTED);
			actions.addView(addOnly, keyParams(c));
		}
		int confirmText = plan != null && !plan.complete() ? R.string.tagforce_take_confirm_add
			: withoutBackup ? R.string.tagforce_take_confirm_unsaved : R.string.tagforce_take_confirm;
		if (plan != null && !plan.complete() && withoutBackup) confirmText = R.string.tagforce_take_confirm_add_unsaved;
		boolean finalWithoutBackup = withoutBackup;
		TextView confirm = keyChip(c, confirmText, () -> {
			closeOverlay();
			source.takeOver(deck, name, finalWithoutBackup);
		});
		confirm.setEnabled(ready);
		confirm.setTextColor(ready ? (GX ? TagForce3Gx.INK : BACKGROUND) : MUTED);
		if (ready) confirm.setBackground(GX ? TagForce3Gx.goldButton(c, 8) : TagForce3SettingsView.box(c, GOLD, GOLD, 8));
		LinearLayout.LayoutParams confirmParams = new LinearLayout.LayoutParams(0, dp(c, 46), 2);
		confirmParams.leftMargin = dp(c, 4);
		actions.addView(confirm, confirmParams);
		LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
		actionParams.topMargin = dp(c, 8);
		box.addView(actions, actionParams);

		ScrollView scroll = new ScrollView(c);
		scrollbars(scroll);
		scroll.addView(box, new FrameLayout.LayoutParams(-1, -2));
		FrameLayout.LayoutParams boxParams = new FrameLayout.LayoutParams(Math.min(dp(c, 560), getWidth() > 0 ? getWidth() - dp(c, 16) : dp(c, 560)),
			-2, Gravity.CENTER);
		overlay.addView(scroll, boxParams);
		overlay.setOnClickListener(v -> closeOverlay());
		overlay.setVisibility(VISIBLE);
	}

	/** Up to four card names for a note, "…" after that. */
	private String cardNames(List<Integer> ids) {
		List<String> names = new ArrayList<>();
		for (int id : ids) {
			if (names.size() == 4) {
				names.add("…");
				break;
			}
			TagForce3Data.Brief brief = source.brief(id);
			names.add(brief == null ? "#" + id : brief.name);
		}
		return TextUtils.join(", ", names);
	}

	private void toggleView() {
		state.grid = !state.grid;
		rebuild();
	}

	// --- Items and their views ---

	private static final class Item {
		static final int MESSAGE = 0, OWNER = 1, GROUP = 2, DECK = 3, CARD = 4;
		final int kind;
		String title = "", group = "";
		int owner, count, card;
		Deck deck;

		Item(int kind) { this.kind = kind; }

		static Item message(String text) {
			Item item = new Item(MESSAGE);
			item.title = text;
			return item;
		}

		static Item owner(int owner, String name, int decks) {
			Item item = new Item(OWNER);
			item.owner = owner;
			item.title = name;
			item.count = decks;
			return item;
		}

		static Item group(String name, int decks) {
			Item item = new Item(GROUP);
			item.group = name;
			item.title = name;
			item.count = decks;
			return item;
		}

		static Item deck(Deck deck) {
			Item item = new Item(DECK);
			item.deck = deck;
			return item;
		}

		static Item card(int card, int count) {
			Item item = new Item(CARD);
			item.card = card;
			item.count = count;
			return item;
		}
	}

	private final class Adapter extends BaseAdapter {
		@Override public int getCount() { return items.size(); }
		@Override public Object getItem(int position) { return items.get(position); }
		@Override public long getItemId(int position) { return position; }
		@Override public int getViewTypeCount() { return 2; }
		@Override public int getItemViewType(int position) { return grid.getVisibility() == VISIBLE ? 1 : 0; }
		@Override public boolean isEnabled(int position) { return items.get(position).kind != Item.MESSAGE; }

		@Override public View getView(int position, View convert, ViewGroup parent) {
			Item item = items.get(position);
			boolean tile = getItemViewType(position) == 1;
			if (tile) return bindTile(item, position, convert instanceof Tile ? (Tile)convert : new Tile(getContext()));
			return bindRow(item, position, convert instanceof Row ? (Row)convert : new Row(getContext()));
		}
	}

	/** One list row: picture or icon, title and subtitle, a value on the right. */
	private final class Row extends LinearLayout {
		final FrameLayout picture;
		final ImageView image;
		final TextView initials, title, subtitle, value;
		final TagForce3Icons.Glyph icon, star;

		Row(Context c) {
			super(c);
			setGravity(Gravity.CENTER_VERTICAL);
			setMinimumHeight(dp(c, 48));
			setPadding(dp(c, 4), dp(c, 3), dp(c, 8), dp(c, 3));
			picture = new FrameLayout(c);
			image = new ImageView(c);
			image.setScaleType(ImageView.ScaleType.CENTER_CROP);
			picture.addView(image, new FrameLayout.LayoutParams(-1, -1));
			initials = label(c, 15, GOLD, true);
			initials.setGravity(Gravity.CENTER);
			picture.addView(initials, new FrameLayout.LayoutParams(-1, -1));
			icon = new TagForce3Icons.Glyph(c, Shape.DECKS, FRAME);
			FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(-1, -1);
			int inset = dp(c, 6);
			iconParams.setMargins(inset, inset, inset, inset);
			picture.addView(icon, iconParams);
			addView(picture, new LayoutParams(dp(c, 40), dp(c, 40)));
			LinearLayout text = column(c);
			title = label(c, 15, TEXT, true);
			title.setSingleLine(true);
			title.setEllipsize(TextUtils.TruncateAt.END);
			subtitle = label(c, 12, MUTED, false);
			subtitle.setSingleLine(true);
			subtitle.setEllipsize(TextUtils.TruncateAt.END);
			text.addView(title, new LayoutParams(-1, -2));
			text.addView(subtitle, new LayoutParams(-1, -2));
			LayoutParams textParams = new LayoutParams(0, -2, 1);
			textParams.leftMargin = dp(c, 8);
			addView(text, textParams);
			star = new TagForce3Icons.Glyph(c, Shape.STAR_FILLED, GOLD);
			addView(star, new LayoutParams(dp(c, 18), dp(c, 18)));
			value = label(c, 13, TEXT, false);
			value.setGravity(Gravity.END);
			LayoutParams valueParams = new LayoutParams(-2, -2);
			valueParams.leftMargin = dp(c, 6);
			addView(value, valueParams);
		}
	}

	private View bindRow(Item item, int position, Row row) {
		Context c = getContext();
		boolean active = position == selected;
		if (item.kind == Item.MESSAGE) noFrame(row);
		else frame(row, active ? SELECTED_ROW : INSET, active ? GOLD : BORDER, 8);
		row.picture.setVisibility(item.kind == Item.MESSAGE ? GONE : VISIBLE);
		row.image.setImageBitmap(null);
		row.initials.setText("");
		row.initials.setBackground(null);
		row.icon.setVisibility(GONE);
		row.star.setVisibility(GONE);
		row.subtitle.setVisibility(VISIBLE);
		row.title.setTextColor(active ? GOLD : TEXT);
		row.title.setSingleLine(item.kind != Item.MESSAGE);
		row.value.setTextColor(TEXT);
		switch (item.kind) {
			case Item.MESSAGE -> {
				row.title.setText(item.title);
				row.title.setTextColor(MUTED);
				row.subtitle.setVisibility(GONE);
				row.value.setText("");
			}
			case Item.OWNER -> {
				Bitmap face = source.portrait(item.owner);
				if (face != null) {
					row.image.setImageBitmap(face);
				} else {
					TextView fallback = initials(c, item.title, 15);
					row.initials.setText(fallback.getText());
					row.initials.setBackground(fallback.getBackground());
				}
				row.title.setText(item.title);
				row.subtitle.setVisibility(GONE);
				row.value.setText(c.getResources().getQuantityString(R.plurals.tagforce_db_decks, item.count, item.count));
			}
			case Item.GROUP -> {
				row.icon.setShape(Shape.GROUP);
				row.icon.setColor(active ? GOLD : FRAME);
				row.icon.setVisibility(VISIBLE);
				row.title.setText(item.title);
				row.subtitle.setVisibility(GONE);
				row.value.setText(c.getResources().getQuantityString(R.plurals.tagforce_db_decks, item.count, item.count));
			}
			case Item.DECK -> {
				Deck deck = item.deck;
				TagForce3Decks.Database database = source.database();
				Summary summary = source.index().summary(deck, source::brief);
				Bitmap cover = source.thumb(summary.cover);
				if (cover != null) {
					row.image.setImageBitmap(cover);
				} else {
					row.icon.setShape(deck.own() ? Shape.MY_DECK : Shape.DECKS);
					row.icon.setColor(active ? GOLD : FRAME);
					row.icon.setVisibility(VISIBLE);
				}
				row.title.setText(database.deckName(source.language(), deck));
				row.subtitle.setText(deck.own() ? c.getString(deck.key == TagForce3Decks.CURRENT_KEY ? R.string.tagforce_db_current
					: R.string.tagforce_db_user_recipe) : ownerName(deck.owner));
				row.star.setVisibility(source.favorite(deck.key) ? VISIBLE : GONE);
				row.value.setText(Integer.toString(deck.main.length));
			}
			case Item.CARD -> {
				TagForce3Data.Brief brief = source.brief(item.card);
				row.image.setImageBitmap(source.thumb(item.card));
				frame(row.picture, BACKGROUND, frameColor(brief), 4);
				row.title.setText(brief != null ? brief.name : "");
				TagForce3Data.Card card = source.card(item.card);
				row.subtitle.setText(card == null ? "" : card.monster
					? card.attribute + " · " + c.getString(R.string.tagforce_level, card.level) + " · "
						+ c.getString(R.string.tagforce_db_atk_def, value(card.attack), value(card.defense))
					: card.type);
				int copies = source.copies(item.card);
				int need = deckNeed.getOrDefault(item.card, item.count);
				row.value.setText("×" + item.count + (copies >= 0 ? "\n" + Math.min(copies, 99) + "/" + need : ""));
				row.value.setTextColor(copies < 0 ? TEXT : copies >= need ? OWNED : MISSING);
			}
			default -> {}
		}
		if (item.kind != Item.CARD) noFrame(row.picture);
		return row;
	}

	/**
	 * Gives a recycled list row or tile its frame, but only when the colours change: rows are rebound
	 * on every scroll step, and a new frame would rebuild its paths and gradients each time. The key
	 * sits in the view's tag (rows and tiles use no other tag).
	 */
	private static void frame(View view, int fill, int stroke, int radius) {
		Long key = ((long)fill << 32) ^ (stroke & 0xFFFFFFFFL) ^ ((long)radius << 58);
		if (key.equals(view.getTag())) return;
		view.setTag(key);
		view.setBackground(TagForce3SettingsView.box(view.getContext(), fill, stroke, radius));
	}

	private static void noFrame(View view) {
		if (view.getTag() == null && view.getBackground() == null) return;
		view.setTag(null);
		view.setBackground(null);
	}

	/** One tile: card art (or deck cover) with a frame in the card's colour and the number of copies. */
	private static final class Tile extends FrameLayout {
		final ImageView image;
		final TextView badge, caption;
		final View missing;

		Tile(Context c) {
			super(c);
			image = new ImageView(c);
			image.setScaleType(ImageView.ScaleType.CENTER_CROP);
			int pad = dp(c, 3);
			image.setPadding(pad, pad, pad, pad);
			addView(image, new LayoutParams(-1, -1));
			missing = new View(c);
			missing.setBackgroundColor(GX ? 0x9901040B : 0x99081226);
			addView(missing, new LayoutParams(-1, -1));
			caption = label(c, 10, TEXT, true);
			caption.setBackgroundColor(GX ? 0xD901040B : 0xCC081226);
			caption.setSingleLine(true);
			caption.setEllipsize(TextUtils.TruncateAt.END);
			caption.setGravity(Gravity.CENTER);
			addView(caption, new LayoutParams(-1, -2, Gravity.BOTTOM));
			badge = label(c, 11, TEXT, true);
			badge.setBackground(TagForce3SettingsView.box(c, GX ? 0xEE01040B : 0xEE081226, BORDER, 4));
			badge.setPadding(dp(c, 3), 0, dp(c, 3), 0);
			LayoutParams badgeParams = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
			badgeParams.setMargins(0, 0, dp(c, 2), dp(c, 2));
			addView(badge, badgeParams);
		}

		@Override protected void onMeasure(int widthSpec, int heightSpec) {
			super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec), MeasureSpec.EXACTLY));
		}
	}

	private View bindTile(Item item, int position, Tile tile) {
		Context c = getContext();
		boolean active = position == selected;
		tile.missing.setVisibility(GONE);
		tile.caption.setVisibility(GONE);
		tile.badge.setVisibility(GONE);
		if (item.kind == Item.CARD) {
			TagForce3Data.Brief brief = source.brief(item.card);
			tile.image.setImageBitmap(source.thumb(item.card));
			frame(tile, BACKGROUND, active ? GOLD : frameColor(brief), 4);
			tile.badge.setText("×" + item.count);
			tile.badge.setVisibility(VISIBLE);
			int copies = source.copies(item.card);
			boolean lacking = copies >= 0 && copies < deckNeed.getOrDefault(item.card, item.count);
			tile.missing.setVisibility(lacking ? VISIBLE : GONE);
			tile.badge.setTextColor(lacking ? MISSING : TEXT);
			tile.setContentDescription((brief != null ? brief.name : "") + " ×" + item.count
				+ (lacking ? " · " + c.getString(R.string.tagforce_db_in_collection, copies) : ""));
		} else if (item.kind == Item.DECK) {
			Summary summary = source.index().summary(item.deck, source::brief);
			tile.image.setImageBitmap(source.thumb(summary.cover));
			frame(tile, BACKGROUND, active ? GOLD : BORDER, 4);
			String name = source.database().deckName(source.language(), item.deck);
			tile.caption.setText(name);
			tile.caption.setVisibility(VISIBLE);
			tile.setContentDescription(name);
		} else {
			tile.image.setImageBitmap(null);
			noFrame(tile);
			tile.caption.setText(item.title);
			tile.caption.setVisibility(VISIBLE);
		}
		return tile;
	}
}
