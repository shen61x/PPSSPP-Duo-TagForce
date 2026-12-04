// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import org.ppsspp.ppsspp.R;
import org.ppsspp.ppsspp.duo.DuoMod;
import org.ppsspp.ppsspp.duo.DuoModContext;
import org.ppsspp.ppsspp.duo.DuoModContext.ModuleAddress;
import org.ppsspp.ppsspp.duo.DuoNative;
import org.ppsspp.ppsspp.duo.DuoStatus;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Data.Language;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Read.DiscKey;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Read.Failure;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Read.Result;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Read.Task;

/** Duel companion with card information, settings and save functions for the verified European build. */
public final class TagForce3Mod extends DuoMod implements TagForce3SettingsView.Features, TagForce3Updater.Listener {
	private static final String TAG = "PPSSPPDuo";
	private static final int IMAGE_CACHE_BYTES = 12 * 1024 * 1024;
	private static final int THUMB_CACHE_BYTES = 6 * 1024 * 1024;
	/** Deck database: oldest requests drop out first when the list scrolls quickly. */
	private static final int MAX_DECK_REQUESTS = 48;
	private static final String FAVORITES = "deckFavorites";
	/** Card album archive of the disc; its dmy_card00.gim is the card back (64 × 64, ISO listing 862,640 bytes). */
	private static final String CARD_ALBUM = "disc0:/PSP_GAME/USRDIR/database/cardalbum.ehp";
	private static final int CARD_ALBUM_SIZE = 862640;
	/**
	 * GX main menu portrait: Jaden of the title screen, main_title00018.gim (256 × 256, index 8) of
	 * title_menu_e.ehp. All five title archives have it at the same place (ISO listing 3,588,128 bytes,
	 * member at 1,145,328, 66,852 bytes); only this member is read, nothing is written or shipped.
	 */
	private static final String TITLE_MENU = "disc0:/PSP_GAME/USRDIR/title_menu/title_menu_e.ehp";
	private static final int PORTRAIT_OFFSET = 1145328, PORTRAIT_SIZE = 66852;
	private static final android.graphics.Rect FIELD_CROP = new android.graphics.Rect(TagForce3Profile.FIELD_CROP[0],
		TagForce3Profile.FIELD_CROP[1], TagForce3Profile.FIELD_CROP[2], TagForce3Profile.FIELD_CROP[3]);
	private static final ModuleAddress FIELD_FLAG = new ModuleAddress("modduel_draw", TagForce3Profile.FIELD_FLAGS, -1, 0);
	private static final android.graphics.Rect WIDE_CROP = new android.graphics.Rect(TagForce3Profile.WIDE_CROP[0],
		TagForce3Profile.WIDE_CROP[1], TagForce3Profile.WIDE_CROP[2], TagForce3Profile.WIDE_CROP[3]);
	/** Any word of the loaded module: mask 0 makes the crop rule "while the duel module is loaded". */
	private static final ModuleAddress DUEL_LOADED = new ModuleAddress(TagForce3Profile.WIDE_MODULE, 0, -1, 0);
	private static final int PATCH_MISMATCH = 3;
	private static final int[] CODE_POINTERS = new int[TagForce3Profile.WIDE_OFFSETS.length];
	private static final int[] SPEED_ALTERNATES = TagForce3Profile.speedAlternates();
	static { java.util.Arrays.fill(CODE_POINTERS, -1); }
	private static DiscContent disc; // Main-thread only. Survives a Presentation or Activity.
	private final Handler main = new Handler(Looper.getMainLooper());
	private DuoModContext host;
	private SharedPreferences preferences;
	private FrameLayout container;
	private TagForce3View view;
	private TagForce3SettingsView settings;
	private TagForce3DeckView decks;
	/** The database was open when a duel began; it opens again after the duel. */
	private boolean reopenDecks, wasInDuel;
	private final DeckSource deckSource = new DeckSource();
	private final ArrayDeque<Integer> deckRequests = new ArrayDeque<>();
	private boolean deckNotify, deckRebuild;
	private Runnable pendingEdit;
	/** Deck recipes: the one waiting deck action (takeover or adding cards) and the last result. */
	private Runnable pendingDeck;
	private String deckLabel = "", deckResult;
	private boolean deckBusy, deckFailed;
	/** Game option changes not written yet (they are written outside duels, all at once). */
	private final EnumMap<TagForce3Save.Option, Integer> pendingOptions = new EnumMap<>(TagForce3Save.Option.class);
	private String editResult = "";
	private ExecutorService worker;
	private RamState ram;
	/** Shown language (cards, deck recipes and this screen's texts) and the game's own, last read from RAM. */
	private Language language, gameLanguage;
	/** Settings were open when the language changed; they open again once the new catalog is there. */
	private boolean reopenSettings;
	private boolean background;
	// Duel speed diagnostics (logcat): last logged settings and the last pace sample.
	private String paceSettings = "";
	private long paceTime;
	private int paceCounter;
	private long resumeAfterFrame;
	/** APK updater (Settings → System); one per process. inDuel and utilityDialog of the last status decide what it may do. */
	private TagForce3Updater updater;
	private boolean statusInDuel, statusUtilityDialog;

	private interface DiscDecoder<T> { T decode(byte[] bytes); }

	private static final class DiscContent {
		final DiscKey key;
		final EnumMap<Language, TagForce3Data.Catalog> catalogs = new EnumMap<>(Language.class);
		final EnumSet<Language> rejectedCatalogs = EnumSet.noneOf(Language.class);
		final LruCache<Integer, TagForce3Data.Card> metadata = new LruCache<>(160);
		final LruCache<Integer, Bitmap> thumbs = new LruCache<Integer, Bitmap>(THUMB_CACHE_BYTES) {
			@Override protected int sizeOf(Integer id, Bitmap image) { return image.getAllocationByteCount(); }
		};
		final Map<Integer, Bitmap> portraits = new HashMap<>();
		final Set<Integer> failedArt = new HashSet<>();
		final EnumMap<Language, TagForce3Decks.Index> deckIndex = new EnumMap<>(Language.class);
		final EnumMap<Language, Map<Integer, TagForce3Data.Brief>> briefs = new EnumMap<>(Language.class);
		TagForce3Decks.Database decks;
		boolean decksFailed;
		/** Card back for the main menu (database/cardalbum.ehp, dmy_card00.gim), read once. */
		Bitmap cardBack;
		boolean cardBackTried;
		/** GX main menu portrait (TITLE_MENU), read once after the card back. */
		Bitmap portrait;
		boolean portraitTried;
		final EnumSet<Language> indexFailed = EnumSet.noneOf(Language.class);
		final LruCache<Integer, Bitmap> images = new LruCache<Integer, Bitmap>(IMAGE_CACHE_BYTES) {
			@Override protected int sizeOf(Integer id, Bitmap image) { return image.getAllocationByteCount(); }
		};
		TagForce3Data.ArtIndex index;
		byte[] jpegHeader;
		byte[] banlistTable;
		Map<Integer, Integer> banlist;
		int[] ids;
		int stage;
		boolean verificationStarted, rejected;

		DiscContent(DiscKey key) { this.key = key; }

		/** Only one card catalog stays in memory: drops the catalogs, indexes and cached texts of other languages. */
		void keepOnly(Language language) {
			catalogs.keySet().retainAll(EnumSet.of(language));
			deckIndex.keySet().retainAll(EnumSet.of(language));
			briefs.keySet().retainAll(EnumSet.of(language));
			for (Integer key : metadata.snapshot().keySet()) {
				if (key / 0x4000 != language.ordinal()) metadata.remove(key);
			}
		}

		void trim() {
			images.evictAll();
			metadata.evictAll();
			thumbs.evictAll();
		}
	}

	private static final class RamState {
		final DiscContent disc;
		final long epoch;
		/** Catalog language; changes in place when the shown language changes (TagForce3Mod.setLanguage). */
		Language language;
		final TagForce3Profile.Tracker tracker = new TagForce3Profile.Tracker();
		boolean watching, pending;
		int selected, selectionGeneration, artFailedFor, textFailedFor;
		TagForce3Read read;
		Failure verificationFailure;
		final TagForce3Save.DpMultiplier dp = new TagForce3Save.DpMultiplier();
		final TagForce3Save.FriendMultiplier friends = new TagForce3Save.FriendMultiplier();
		byte[] friendBlock;
		int friendCap, shopState = -1;
		boolean openingSkipped;
		TagForce3Save.View save;
		boolean saveBusy, listChecked;
		/** Deck database: own decks and collection of the loaded save, read on request. */
		List<TagForce3Decks.Deck> ownDecks;
		byte[] collection, ownBlock;
		boolean ownReading;
		/** 0 while deck actions may write (save loaded, field or main menu, no duel, not paused), else why not. */
		int writeBlock = R.string.tagforce_take_no_save;

		RamState(DiscContent disc, long epoch, Language language) {
			this.disc = disc;
			this.epoch = epoch;
			this.language = language;
		}

		TagForce3Data.Catalog catalog() { return disc.catalogs.get(language); }
		int metadataKey(int id) { return language.ordinal() * 0x4000 + id; }
	}

	@Override public String getId() { return "tag_force_3"; }
	@Override public String getTitle(Context context) { return context.getString(R.string.tagforce_title); }
	@Override public String getTitle(Context context, DuoStatus status) {
		return getTitle(TagForce3Localization.context(context, status.language));
	}
	@Override public String getDescription(Context context) { return context.getString(R.string.tagforce_description); }
	@Override public int getPriority(DuoStatus status) { return TagForce3Profile.GAME_ID.equals(status.gameId) ? 100 : -1; }
	@Override public long getStatusIntervalMs() { return background ? 350 : 100; }

	@Override public View onCreateView(DuoModContext context) {
		host = context;
		preferences = context.getContext().getSharedPreferences("duo_tagforce3", Context.MODE_PRIVATE);
		SharedPreferences.Editor cleanup = preferences.edit();
		for (String key : TagForce3SettingsView.OBSOLETE) cleanup.remove(key);
		cleanup.apply();
		container = new FrameLayout(context.getContext());
		background = false;
		resumeAfterFrame = -1;
		worker = Executors.newSingleThreadExecutor(action -> new Thread(action, "TagForce3-CardReader"));
		updater = TagForce3Updater.get(context.getContext());
		updater.setListener(this);
		updater.start();
		statusInDuel = false;
		statusUtilityDialog = false;
		language = null;
		gameLanguage = null;
		reopenSettings = false;
		setLanguage(wantedLanguage(context.getStatus().language));
		return container;
	}

	@Override public void onDestroyView() {
		if (updater != null) updater.setListener(null);
		dropDeckAction();
		ram = null;
		settings = null;
		decks = null;
		reopenDecks = false;
		reopenSettings = false;
		deckRequests.clear();
		pendingEdit = null;
		pendingOptions.clear();
		host = null;
		view = null;
		container = null;
		preferences = null;
		main.removeCallbacksAndMessages(null);
		if (worker != null) worker.shutdownNow();
		worker = null;
	}

	/**
	 * Switches cards, deck recipes and texts to another language in place. Watches, code patches (16:9,
	 * speed), the save state and a running deck action (its writes do not depend on the language) stay;
	 * only the new language's catalog is read and the others are dropped from memory. The selected card is
	 * read again; open settings or deck recipes open again in the new language.
	 */
	private void setLanguage(Language next) {
		Language previous = language;
		language = next;
		if (disc != null) disc.keepOnly(next);
		RamState active = ram;
		if (active != null) {
			active.language = next;
			active.selected = 0;
			active.selectionGeneration++;
			active.artFailedFor = 0;
			active.textFailedFor = 0;
		}
		deckRequests.clear();
		if (previous != null) {
			TagForce3DeckView.languageChanged();
			reopenSettings |= settings != null;
			reopenDecks |= decks != null;
			Log.i(TAG, "Tag Force 3: language " + previous + " -> " + next);
		}
		settings = null;
		decks = null;
		Context c = TagForce3Localization.context(host.getContext(), language);
		view = new TagForce3View(c, this::openSettings, this::openDecks, this::nextDuelSpeed, largeText());
		view.hubVersion(appVersion().split(" ", 2)[0]);
		view.hubUpdate(updater.notice(c));
		view.speed(duelSpeed(), fps60() && TagForce3Profile.fps60Supported(duelSpeed()), 0);
		container.removeAllViews();
		container.addView(view, new FrameLayout.LayoutParams(-1, -1));
	}

	/** See TagForce3Data.Language.shown: settings choice, game language, last seen, emulator language. */
	private Language wantedLanguage(String emulator) {
		Language chosen = Language.fromTag(preferences.getString(TagForce3SettingsView.LANGUAGE, ""));
		Language remembered = Language.fromTag(preferences.getString(TagForce3SettingsView.GAME_LANGUAGE, ""));
		return Language.shown(chosen, gameLanguage, remembered, emulator, disc != null ? disc.rejectedCatalogs : null);
	}

	/** The game's language from the save work area (every status); kept for the next start. */
	private void observeGameLanguage(TagForce3Save.View save) {
		Language game = TagForce3Save.language(save);
		if (game == null || game == gameLanguage) return;
		gameLanguage = game;
		preferences.edit().putString(TagForce3SettingsView.GAME_LANGUAGE, game.tag).apply();
		Log.i(TAG, "Tag Force 3: game language " + game);
		refreshSettings();
	}

	@Override public void onDiscChanged(long generation) {
		if (disc != null && disc.key.generation() != generation) disc = null;
	}

	@SuppressWarnings("deprecation")
	@Override public void onTrimMemory(int level) {
		if (disc != null && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
				&& level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) disc.trim();
	}

	@Override public void onHostPause() { background = true; }

	@Override public void onHostResume() {
		background = false;
		if (host == null) return;
		resumeAfterFrame = host.getStatus().frame;
		// Back from Android's "Install unknown apps" page: the updater's buttons follow the permission.
		refreshSettings();
		if (ram != null) {
			ram.verificationFailure = null;
			ram.artFailedFor = 0;
			ram.textFailedFor = 0;
		}
		if (ram != null && (!host.isMemoryEpochCurrent(ram.epoch)
				|| !host.isDiscGenerationCurrent(ram.disc.key.generation()))) clearSelection();
	}

	@Override public void onStatus(DuoStatus status) {
		if (host == null || background || status.frame == resumeAfterFrame) return;
		if (!host.isMemoryEpochCurrent(status.epoch) || !host.isDiscGenerationCurrent(status.discGeneration)) {
			if (ram != null) clearSelection();
			return;
		}
		resumeAfterFrame = -1;
		if (!status.hasGame() || getPriority(status) < 0) {
			if (ram != null) clearSelection();
			return;
		}
		DiscKey key = new DiscKey(status.path, status.discVersion, status.discGeneration);
		if (disc == null || !disc.key.equals(key)) disc = new DiscContent(key);
		Language next = wantedLanguage(status.language);
		if (next != language) setLanguage(next);
		if (ram == null || ram.disc != disc || ram.epoch != status.epoch) {
			clearSelection();
			if (ram != null) dropDeckAction();
			ram = new RamState(disc, status.epoch, language);
		}
		RamState active = ram;
		if (!TagForce3Profile.DISC_VERSION.equals(key.version())) {
			view.message(R.string.tagforce_unsupported);
			return;
		}
		if (disc.rejected || disc.rejectedCatalogs.contains(language)) {
			view.message(R.string.tagforce_disc_invalid);
			return;
		}
		boolean paused = status.isPauseMenu() || status.stepping;
		statusUtilityDialog = status.utilityDialog;
		if (active.catalog() == null) {
			// The game's language is known before any catalog is read, so the right one is read first.
			if (disc.stage >= TagForce3Profile.COMMON_STAGES) {
				if (!active.watching) {
					active.watching = host.setModuleWatches(TagForce3Profile.MODULES, TagForce3Profile.OFFSETS,
						TagForce3Profile.SIZES, TagForce3Profile.INDEX_OFFSETS, TagForce3Profile.INDEX_SCALES);
				} else {
					observeGameLanguage(TagForce3Save.View.of(host.readMemoryWatches(active.epoch,
						TagForce3Profile.DUEL_WATCHES, TagForce3Profile.SAVE_WATCHES)));
					if (wantedLanguage(status.language) != language) return;
				}
			}
			if (active.verificationFailure != null) {
				view.retry(active.verificationFailure == Failure.IO ? R.string.tagforce_disc_io_failed
					: R.string.tagforce_disc_worker, () -> active.verificationFailure = null);
			} else {
				view.message(active.read != null && active.read.awaitingRetry()
					? R.string.tagforce_disc_io_retry : R.string.tagforce_disc_loading);
				if (!paused && status.isInGame()) loadDisc(active);
			}
			return;
		}
		view.available(true);
		view.message(0);
		if (reopenSettings && view.page() == null) {
			reopenSettings = false;
			openSettings(-1);
		}
		if (!active.watching) {
			active.watching = host.setModuleWatches(TagForce3Profile.MODULES, TagForce3Profile.OFFSETS, TagForce3Profile.SIZES,
				TagForce3Profile.INDEX_OFFSETS, TagForce3Profile.INDEX_SCALES);
			if (!active.watching) view.message(R.string.tagforce_watch_failed);
			return;
		}
		byte[] duelFrame = host.readMemoryWatches(active.epoch, 0, TagForce3Profile.DUEL_WATCHES);
		TagForce3Profile.Duel duel = active.tracker.observe(duelFrame);
		if (statusInDuel != (duelFrame != null)) {
			statusInDuel = duelFrame != null;
			refreshSettings();
		}
		// Automatic update check (when switched on): once a day, outside duels, in the background.
		if (!statusInDuel && !paused && status.isInGame()) updater.maybeAutoCheck(false);
		boolean duelStarted = duel != null && !wasInDuel;
		wasInDuel = duel != null;
		if (duel != null && decks != null) {
			// A duel hides the deck recipes (no recipe next to an opponent's hidden cards); they come back after it.
			closePage();
			reopenDecks = true;
		} else if (duelStarted && settings != null) {
			// Settings opened from the main menu make way for the duel view (the gear in the LP bar opens them again).
			closePage();
		} else if (duel == null && reopenDecks && view.page() == null) {
			reopenDecks = false;
			openDecks(-1);
		}
		view.duel(duel, paused);
		if (duel == null) {
			loadCardBack(active, status, paused);
			loadPortrait(active, status, paused);
		}
		view.current(duel != null ? duel.cardId : 0,
			TagForce3Profile.currentStats(host.readMemoryWatches(active.epoch, TagForce3Profile.CURRENT_WATCH, 1)));
		updateDuoField();
		updateDuelSpeed(status, duelFrame != null);
		updateSave(active, status, paused, duelFrame != null);
		if (decks != null && !paused && status.isInGame()) pumpDecks(active);
		int id = duel != null && active.catalog().hasCard(duel.cardId) ? duel.cardId : 0;
		if (id != active.selected) {
			active.selected = id;
			active.selectionGeneration++;
			active.artFailedFor = 0;
			active.textFailedFor = 0;
			view.selection(id);
		}
		if (id == 0) return;
		TagForce3Data.Card cached = disc.metadata.get(active.metadataKey(id));
		if (cached != null) view.card(cached);
		Bitmap image = disc.images.get(id);
		if (image != null) view.art(image, 0);
		if (!paused && status.isInGame() && !active.pending) {
			if (cached == null && active.textFailedFor != id) loadCard(active, id);
			else if (image == null && active.artFailedFor != id) loadDuelArt(active, id);
		}
	}

	// --- Game-changing functions. All are off by default and act on the loaded save work area in RAM
	// only; the game makes a change permanent when the player saves. ---

	private static ModuleAddress address(int offset) {
		TagForce3Profile.ModuleField field = TagForce3Save.field(offset);
		return new ModuleAddress(field.module(), field.offset(), field.indexOffset(), field.indexScale());
	}

	private void updateSave(RamState active, DuoStatus status, boolean paused, boolean inDuel) {
		TagForce3Save.View previous = active.save;
		TagForce3Save.View current = TagForce3Save.View.of(host.readMemoryWatches(active.epoch,
			TagForce3Profile.DUEL_WATCHES, TagForce3Profile.SAVE_WATCHES));
		active.save = current;
		observeGameLanguage(current);
		boolean wasLoaded = previous != null && previous.loaded;
		active.friendBlock = host.readMemoryWatches(active.epoch, TagForce3Profile.FRIEND_WATCH, 1);
		active.friendCap = TagForce3Save.friendshipCap(host.readMemoryWatches(active.epoch, TagForce3Profile.CHAPTER_WATCH, 1));
		updateShop(active, status);
		updateWriteBlock(active, current, status, paused, inDuel);
		if (current == null || !current.loaded) {
			if (active.ownDecks != null || active.collection != null) {
				active.ownDecks = null;
				active.collection = null;
				active.ownBlock = null;
				finish(0, true);
			}
			active.dp.reset();
			active.friends.reset();
			active.listChecked = false;
			if (wasLoaded) refreshSettings();
			return;
		}
		if (previous != null && !TagForce3Save.continuous(previous, current)) {
			active.listChecked = false;
			// Another save or a reload: own decks and collection belong to the old one.
			if (active.ownDecks != null || active.collection != null) {
				active.ownDecks = null;
				active.collection = null;
				active.ownBlock = null;
				finish(0, true);
			}
		}
		if (decks != null && active.ownDecks == null && !active.ownReading && !inDuel) readOwnDecks(active);
		if (!wasLoaded || !Arrays.equals(previous.options, current.options)) refreshSettings();
		if (active.saveBusy || paused || !status.isInGame()) return;
		long target = active.dp.observe(current, dpFactor());
		if (target >= 0) {
			int dp = (int)target;
			patch(active, TagForce3Save.DP, TagForce3Save.dpBytes(current.dp), TagForce3Save.dpBytes(dp), ok -> {
				if (ok) active.dp.wrote(dp);
				Log.i(TAG, "Tag Force 3: DP " + current.dp + " -> " + dp + (ok ? "" : " skipped"));
			});
			return;
		}
		if (inDuel || active.disc.ids == null) return;
		boolean continuous = TagForce3Save.continuous(previous, current);
		int[] gains = active.friends.observe(active.friendBlock, active.friendCap, continuous, friendFactor());
		if (gains != null) {
			int id = gains[0], old = gains[1], value = gains[2];
			patch(active, TagForce3Save.FRIENDS + id * TagForce3Save.FRIEND_STRIDE + TagForce3Save.FRIEND_VALUE,
				TagForce3Save.u16(old), TagForce3Save.u16(value), ok -> {
					if (ok) active.friends.wrote(id, value);
					Log.i(TAG, "Tag Force 3: friendship " + id + " " + old + " -> " + value + (ok ? "" : " skipped"));
				});
			return;
		}
		if (pendingDeck != null && active.writeBlock == 0) {
			Runnable action = pendingDeck;
			pendingDeck = null;
			action.run();
			return;
		}
		if (pendingEdit != null) {
			Runnable edit = pendingEdit;
			pendingEdit = null;
			edit.run();
			return;
		}
		if (!pendingOptions.isEmpty()) {
			writeOptions(active, current.options);
			return;
		}
		if (preferences.getBoolean(TagForce3SettingsView.LIFT_BANLIST, false) && !active.listChecked) {
			active.listChecked = true;
			editCards(active, records -> TagForce3Save.listState(records, active.disc.ids, active.disc.banlist)
				== TagForce3Save.ListState.LIFTED ? null : TagForce3Save.applyList(records, active.disc.ids, active.disc.banlist, true), 0);
		}
	}

	private interface CardEdit { byte[] apply(byte[] records); }
	private interface Patched { void done(boolean ok); }

	private void patch(RamState target, int offset, byte[] expected, byte[] replacement, Patched done) {
		if (Arrays.equals(expected, replacement)) {
			done.done(true);
			return;
		}
		target.saveBusy = true;
		boolean queued = host.patchModuleMemory(address(offset), expected, replacement, target.epoch, (status, data) -> {
			target.saveBusy = false;
			if (current(target)) done.done(status == DuoModContext.MEMORY_OK);
		});
		if (!queued) {
			target.saveBusy = false;
			done.done(false);
		}
	}

	/** Reads the card records, applies the edit on the worker and writes the result back atomically. */
	private void editCards(RamState target, CardEdit edit, int label) {
		target.saveBusy = true;
		boolean queued = host.readModuleMemory(address(TagForce3Save.CARDS), TagForce3Save.CARD_BYTES, target.epoch, (status, records) -> {
			target.saveBusy = false;
			if (!current(target)) return;
			if (status != DuoModContext.MEMORY_OK || records == null) {
				report(label, R.string.tagforce_edit_failed);
				return;
			}
			execute(target, () -> {
				byte[] changed = edit.apply(records);
				return changed == null ? records : changed;
			}, (changed, failure) -> {
				if (changed == null) {
					report(label, R.string.tagforce_edit_failed);
					return;
				}
				patch(target, TagForce3Save.CARDS, records, changed, ok -> report(label,
					ok ? R.string.tagforce_edit_done : R.string.tagforce_edit_retry));
			});
		});
		if (!queued) {
			target.saveBusy = false;
			report(label, R.string.tagforce_edit_failed);
		}
	}

	private void report(int label, int result) {
		if (label == 0 || view == null) return;
		editResult = view.getContext().getString(label) + " · " + view.getContext().getString(result);
		refreshSettings();
	}

	private void request(int label, Runnable edit) {
		pendingEdit = edit;
		editResult = view.getContext().getString(label) + " · " + view.getContext().getString(R.string.tagforce_edit_waiting);
		refreshSettings();
	}

	private RamState editable() {
		RamState active = ram;
		return active != null && current(active) && active.disc.ids != null && active.save != null && active.save.loaded ? active : null;
	}

	private void refreshSettings() {
		if (settings != null) settings.refresh();
	}

	/** Writes all pending game options in one patch, based on the option bytes the game holds now. */
	private void writeOptions(RamState active, byte[] options) {
		byte[] changed = options;
		for (Map.Entry<TagForce3Save.Option, Integer> entry : pendingOptions.entrySet()) {
			changed = TagForce3Save.withOption(changed, entry.getKey(), entry.getValue());
		}
		pendingOptions.clear();
		patch(active, TagForce3Save.OPTIONS, options, changed, ok -> report(R.string.tagforce_game_options,
			ok ? R.string.tagforce_edit_done : R.string.tagforce_edit_retry));
	}

	@Override public boolean ready() { return editable() != null; }
	@Override public boolean busy() { return pendingEdit != null || !pendingOptions.isEmpty(); }
	@Override public String result() { return editResult; }
	@Override public int dpFactor() { return Math.max(1, Math.min(10, preferences.getInt(TagForce3SettingsView.DP_FACTOR, 1))); }

	@Override public void setDpFactor(int factor) {
		preferences.edit().putInt(TagForce3SettingsView.DP_FACTOR, Math.max(1, Math.min(10, factor))).apply();
		if (ram != null) ram.dp.reset();
	}

	@Override public void maxDp() {
		request(R.string.tagforce_max_dp, () -> {
			RamState active = editable();
			if (active == null) return;
			TagForce3Save.View save = active.save;
			patch(active, TagForce3Save.DP, TagForce3Save.dpBytes(save.dp), TagForce3Save.dpBytes(TagForce3Save.MAX_DP), ok -> {
				if (ok) active.dp.wrote(TagForce3Save.MAX_DP);
				report(R.string.tagforce_max_dp, ok ? R.string.tagforce_edit_done : R.string.tagforce_edit_retry);
			});
		});
	}

	@Override public void fillMissing() {
		int label = R.string.tagforce_collect_three;
		request(label, () -> {
			RamState active = editable();
			if (active != null) editCards(active, records -> TagForce3Save.fill(records, active.disc.ids, active.disc.banlist, 3), label);
		});
	}


	@Override public int gameOption(TagForce3Save.Option option) {
		Integer pending = pendingOptions.get(option);
		if (pending != null) return pending;
		RamState active = editable();
		return active == null ? -1 : TagForce3Save.option(active.save.options, option);
	}

	@Override public void setGameOption(TagForce3Save.Option option, int value) {
		if (editable() == null || value < 0 || value >= option.values) return;
		pendingOptions.put(option, value);
		editResult = view.getContext().getString(R.string.tagforce_game_options) + " · "
			+ view.getContext().getString(R.string.tagforce_edit_waiting);
		refreshSettings();
	}

	@Override public boolean duoField() { return preferences.getBoolean(TagForce3SettingsView.DUO_FIELD, true); }

	@Override public void setDuoField(boolean on) {
		preferences.edit().putBoolean(TagForce3SettingsView.DUO_FIELD, on).apply();
		refreshSettings();
	}

	@Override public boolean largeText() { return preferences.getBoolean(TagForce3SettingsView.LARGE_TEXT, false); }

	@Override public void setLargeText(boolean on) {
		preferences.edit().putBoolean(TagForce3SettingsView.LARGE_TEXT, on).apply();
		if (view != null) view.setLargeText(on);
		refreshSettings();
	}

	@Override public int languageChoice() {
		Language chosen = Language.fromTag(preferences.getString(TagForce3SettingsView.LANGUAGE, ""));
		return Math.max(0, Arrays.asList(Language.CHOICES).indexOf(chosen));
	}

	/** 0 automatic (the game's language), else a fixed language; the screen switches on the next status. */
	@Override public void setLanguageChoice(int choice) {
		if (choice < 0 || choice >= Language.CHOICES.length) return;
		Language chosen = Language.CHOICES[choice];
		preferences.edit().putString(TagForce3SettingsView.LANGUAGE, chosen == null ? "auto" : chosen.tag).apply();
		Log.i(TAG, "Tag Force 3: language choice " + (chosen == null ? "auto" : chosen));
		refreshSettings();
	}

	@Override public String languageStatus() {
		if (view == null) return "";
		Context c = view.getContext();
		String game = gameLanguage != null ? gameLanguage.name : c.getString(R.string.tagforce_language_unknown);
		String text = c.getString(R.string.tagforce_language_status, game, language.name);
		DiscContent content = disc;
		if (content != null && !content.rejectedCatalogs.isEmpty() && language == Language.EN) {
			StringBuilder names = new StringBuilder();
			for (Language rejected : content.rejectedCatalogs) {
				if (rejected == Language.EN) continue;
				if (names.length() > 0) names.append(", ");
				names.append(rejected.name);
			}
			if (names.length() > 0) text += "\n" + c.getString(R.string.tagforce_language_fallback, names);
		}
		return text;
	}

	/** Back to the defaults of every setting of this screen. Game options belong to the save and stay. */
	@Override public void resetSettings() {
		if (banlistLifted()) setBanlistLifted(false);
		SharedPreferences.Editor edit = preferences.edit();
		for (String key : new String[] {TagForce3SettingsView.DUO_FIELD, TagForce3SettingsView.LARGE_TEXT,
				TagForce3SettingsView.DUEL_SPEED, TagForce3SettingsView.FPS60, TagForce3SettingsView.DP_FACTOR,
				TagForce3SettingsView.FRIEND_FACTOR, TagForce3SettingsView.FAST_BOOSTERS, TagForce3SettingsView.LIFT_BANLIST,
				TagForce3SettingsView.LANGUAGE, TagForce3Updater.AUTO}) {
			edit.remove(key);
		}
		edit.apply();
		if (ram != null) {
			ram.dp.reset();
			ram.friends.reset();
		}
		if (view != null) {
			view.setLargeText(false);
			view.speed(duelSpeed(), false, 0);
		}
		Log.i(TAG, "Tag Force 3: settings reset");
		report(R.string.tagforce_reset_settings, R.string.tagforce_reset_done);
	}

	@Override public String versionInfo() {
		if (host == null || view == null) return "";
		String[] app = appVersion().split(" ", 2);
		String build = app.length > 1 ? app[1].replaceAll("^\\(|\\)$", "") : "—";
		RamState active = ram;
		TagForce3Decks.Database database = active != null ? active.disc.decks : null;
		Context c = view.getContext();
		String decks = database != null ? c.getString(R.string.tagforce_version_db_ready, database.recipes.length)
			: c.getString(R.string.tagforce_version_db_missing);
		return c.getString(R.string.tagforce_version_value, app[0], build, TagForce3Profile.GAME_ID, TagForce3Profile.DISC_VERSION, decks);
	}

	// --- Updater (TagForce3Updater) ---

	@Override public String updateVersions() { return view == null ? "" : updater.versions(view.getContext()); }
	@Override public String updateMessage() { return view == null ? "" : updater.message(view.getContext()); }
	@Override public String updateNotes() { return updater.notes(); }
	@Override public int updateActions() { return updater.actions(); }
	@Override public boolean updateAllowed() { return !statusInDuel; }
	@Override public boolean autoUpdate() { return updater.auto(); }
	@Override public void setAutoUpdate(boolean on) { updater.setAuto(on); }

	@Override public void updateAction(int action) {
		boolean calm = !statusInDuel;
		switch (action) {
			case TagForce3Updater.CHECK -> { if (calm) updater.check(); }
			case TagForce3Updater.DOWNLOAD -> { if (calm) updater.download(); }
			case TagForce3Updater.CANCEL -> updater.cancel();
			case TagForce3Updater.INSTALL -> updater.install(statusInDuel, statusUtilityDialog);
			case TagForce3Updater.LATER -> updater.dismiss();
			case TagForce3Updater.ALLOW -> updater.openPermissionSettings();
			default -> { }
		}
	}

	@Override public void onUpdateChanged() {
		refreshSettings();
		if (view != null) view.hubUpdate(updater.notice(view.getContext()));
	}

	/** Android shows its installation dialog: the emulator closes like PPSSPP's own "Exit" (the game was saved before). */
	@Override public void onCloseForInstall() {
		Log.i(TAG, "Tag Force 3: closing the emulator for the update installation");
		if (host != null) host.exitApp();
	}

	private String appVersion() {
		Context c = host != null ? host.getContext() : null;
		if (c == null) return "?";
		try {
			return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
		} catch (android.content.pm.PackageManager.NameNotFoundException e) {
			Log.w(TAG, "Tag Force 3: no package info: " + e);
			return "?";
		}
	}

	@Override public boolean banlistLifted() { return preferences.getBoolean(TagForce3SettingsView.LIFT_BANLIST, false); }

	@Override public void setBanlistLifted(boolean on) {
		preferences.edit().putBoolean(TagForce3SettingsView.LIFT_BANLIST, on).apply();
		if (ram != null) ram.listChecked = false;
		if (on) return;
		request(R.string.tagforce_banlist, () -> {
			RamState active = editable();
			if (active != null) editCards(active, records -> TagForce3Save.listState(records, active.disc.ids, active.disc.banlist)
				== TagForce3Save.ListState.GAME ? null : TagForce3Save.applyList(records, active.disc.ids, active.disc.banlist, false),
				R.string.tagforce_banlist);
		});
	}

	/** The game's own "open all packs" (cross) once per opening animation, if switched on. */
	private void updateShop(RamState active, DuoStatus status) {
		int state = TagForce3Save.shopState(host.readMemoryWatches(active.epoch, TagForce3Profile.SHOP_WATCH, 1));
		int previous = active.shopState;
		active.shopState = state;
		if (state != TagForce3Save.SHOP_OPENING) {
			active.openingSkipped = false;
			return;
		}
		if (previous != TagForce3Save.SHOP_OPENING || active.openingSkipped || !fastBoosters()
				|| !status.isInGame() || status.stepping || status.isPauseMenu()) return;
		active.openingSkipped = true;
		host.pressButton(DuoNative.CTRL_CROSS, true);
		main.postDelayed(() -> { if (host != null) host.pressButton(DuoNative.CTRL_CROSS, false); }, 120);
		Log.i(TAG, "Tag Force 3: booster opening skipped");
	}

	@Override public int friendFactor() { return Math.max(1, Math.min(10, preferences.getInt(TagForce3SettingsView.FRIEND_FACTOR, 1))); }

	@Override public void setFriendFactor(int factor) {
		preferences.edit().putInt(TagForce3SettingsView.FRIEND_FACTOR, Math.max(1, Math.min(10, factor))).apply();
		if (ram != null) ram.friends.reset();
	}

	@Override public void maxFriendshipAll() {
		int label = R.string.tagforce_friend_all;
		request(label, () -> {
			RamState active = editable();
			if (active == null) return;
			byte[] block = active.friendBlock;
			if (block == null || active.friendCap <= 0) {
				report(label, R.string.tagforce_friend_story_only);
				return;
			}
			int cap = active.friendCap;
			patch(active, TagForce3Save.FRIENDS, block, TagForce3Save.raiseFriendship(block, null, cap), ok -> {
				if (ok) active.friends.reset();
				report(label, ok ? R.string.tagforce_edit_done : R.string.tagforce_edit_retry);
			});
		});
	}

	@Override public void unlockBoosters() {
		int label = R.string.tagforce_booster_unlock;
		request(label, () -> {
			RamState active = editable();
			if (active == null) return;
			if (active.shopState >= 0) {
				report(label, R.string.tagforce_booster_leave_shop);
				return;
			}
			active.saveBusy = true;
			boolean queued = host.readModuleMemory(address(TagForce3Save.BOOSTERS), TagForce3Save.BOOSTER_BYTES, active.epoch, (status, records) -> {
				active.saveBusy = false;
				if (!current(active)) return;
				if (status != DuoModContext.MEMORY_OK || records == null) {
					report(label, R.string.tagforce_edit_failed);
				} else if (!TagForce3Save.boostersReady(records)) {
					report(label, R.string.tagforce_booster_story_first);
				} else {
					patch(active, TagForce3Save.BOOSTERS, records, TagForce3Save.unlockBoosters(records), ok -> report(label,
						ok ? R.string.tagforce_booster_done : R.string.tagforce_edit_retry));
				}
			});
			if (!queued) {
				active.saveBusy = false;
				report(label, R.string.tagforce_edit_failed);
			}
		});
	}

	@Override public boolean fastBoosters() { return preferences.getBoolean(TagForce3SettingsView.FAST_BOOSTERS, false); }

	@Override public void setFastBoosters(boolean on) {
		preferences.edit().putBoolean(TagForce3SettingsView.FAST_BOOSTERS, on).apply();
	}

	/**
	 * 16:9 Duo field on a verified disc: the emulator keeps the duel module's code patched every frame
	 * (TagForce3Profile.WIDE_OFFSETS), so the game itself draws the field across the whole picture
	 * from its first frame, and shows the picture's 16:9 rows while the duel module is loaded. If the
	 * module ever holds other code, the patches stay off and the 0.2.3 field crop takes over.
	 */
	private void updateDuoField() {
		boolean on = preferences.getBoolean(TagForce3SettingsView.DUO_FIELD, true);
		host.setCodePatches(TagForce3Profile.WIDE_SET, TagForce3Profile.WIDE_MODULE, CODE_POINTERS,
			TagForce3Profile.WIDE_OFFSETS, TagForce3Profile.WIDE_ORIGINALS, TagForce3Profile.WIDE_REPLACEMENTS, on);
		host.setCodePatches(TagForce3Profile.PHASE_SET, TagForce3Profile.WIDE_MODULE, TagForce3Profile.PHASE_POINTERS,
			TagForce3Profile.PHASE_OFFSETS, TagForce3Profile.PHASE_ORIGINALS, TagForce3Profile.PHASE_REPLACEMENTS,
			on && host.codePatchState(TagForce3Profile.WIDE_SET) != PATCH_MISMATCH);
		host.setCodePatches(TagForce3Profile.BANNER_SET, TagForce3Profile.WIDE_MODULE, TagForce3Profile.BANNER_POINTERS,
			TagForce3Profile.BANNER_OFFSETS, TagForce3Profile.BANNER_ORIGINALS, TagForce3Profile.BANNER_REPLACEMENTS,
			on && host.codePatchState(TagForce3Profile.WIDE_SET) != PATCH_MISMATCH);
		if (!on) {
			host.setDisplayCropRule(null, 0, 0, null, 0, 0);
		} else if (host.codePatchState(TagForce3Profile.WIDE_SET) == PATCH_MISMATCH) {
			host.setDisplayCropRule(FIELD_FLAG, TagForce3Profile.FIELD_MASK, TagForce3Profile.FIELD_VALUE, FIELD_CROP,
				TagForce3Profile.CROP_NEAR_AGE, TagForce3Profile.CROP_FAR_AGE);
		} else {
			host.setDisplayCropRule(DUEL_LOADED, 0, 0, WIDE_CROP, 0, 0);
		}
	}

	/**
	 * Duel speed (1 = the game's own pacing, the default): the emulator keeps the BOOT frame pacing
	 * patched for the chosen speed while the duel manager is loaded and restores the original code
	 * otherwise (TagForce3Profile.SPEED_*). Off while WLAN is enabled, as the other side of a network
	 * duel would run at its own speed.
	 */
	private void updateDuelSpeed(DuoStatus status, boolean inDuel) {
		int speed = duelSpeed();
		boolean on = speed > 1 && !status.networking;
		boolean fps60 = fps60() && TagForce3Profile.fps60Supported(speed);
		host.setCodePatches(TagForce3Profile.SPEED_SET, TagForce3Profile.SPEED_MODULE, TagForce3Profile.SPEED_POINTERS,
			TagForce3Profile.SPEED_OFFSETS, TagForce3Profile.SPEED_ORIGINALS,
			TagForce3Profile.speedReplacements(speed, fps60), on, TagForce3Profile.SPEED_GUARD, SPEED_ALTERNATES);
		int state = host.codePatchState(TagForce3Profile.SPEED_SET);
		view.speed(speed, on && fps60, status.networking ? R.string.tagforce_speed_network
			: state == PATCH_MISMATCH ? R.string.tagforce_speed_unavailable : 0);
		logPace(status, inDuel, speed, on, fps60, state);
	}

	/**
	 * Logcat diagnostics for the duel speed: whenever the wanted variant or the patch state changes, and
	 * every 5 s during a duel the game's own frames per second (BOOT frame counter), its 30/60 mode
	 * word, and the emulator's vblanks and flips per second. Expected: 30 game frames/s at 1x, 60 at 2x,
	 * 120 at 4x (fewer while a button is held or the disc loads); flips about 30, or 60 with 60 fps.
	 */
	private void logPace(DuoStatus status, boolean inDuel, int speed, boolean on, boolean fps60, int state) {
		String settings = speed + "x " + (fps60 ? "60fps" : "30fps") + (on ? "" : " off") + ", set 2 state " + state
			+ (status.networking ? ", WLAN" : "");
		if (!settings.equals(paceSettings)) {
			paceSettings = settings;
			Log.i(TAG, "Tag Force 3: duel speed " + settings);
		}
		byte[] pace = ram != null ? host.readMemoryWatches(ram.epoch, TagForce3Profile.PACE_WATCH, 1) : null;
		if (!inDuel || pace == null || pace.length < TagForce3Profile.PACE_SIZE) {
			paceTime = 0;
			return;
		}
		java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(pace).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		int counter = b.getInt(TagForce3Profile.PACE_COUNTER), mode = b.getInt(TagForce3Profile.PACE_MODE);
		long now = SystemClock.elapsedRealtime();
		if (paceTime == 0) {
			paceTime = now;
			paceCounter = counter;
			return;
		}
		if (now - paceTime < 5000) return;
		double seconds = (now - paceTime) / 1000.0;
		Log.i(TAG, String.format(java.util.Locale.ROOT,
			"Tag Force 3: pace %.1f game frames/s (mode %d), emulator %.1f vblanks/s %.1f flips/s %.1f fps, %s",
			(counter - paceCounter) / seconds, mode, status.vps, status.fps, status.actualFps, settings));
		paceTime = now;
		paceCounter = counter;
	}

	@Override public int duelSpeed() {
		return TagForce3Profile.validSpeed(preferences.getInt(TagForce3SettingsView.DUEL_SPEED, 1));
	}

	@Override public void setDuelSpeed(int speed) {
		preferences.edit().putInt(TagForce3SettingsView.DUEL_SPEED, TagForce3Profile.validSpeed(speed)).apply();
		if (view != null) view.speed(duelSpeed(), fps60() && TagForce3Profile.fps60Supported(duelSpeed()), 0);
		refreshSettings();
	}

	/** 60 fps (only at 2x and 4x, see TagForce3Profile): default off. */
	@Override public boolean fps60() { return preferences.getBoolean(TagForce3SettingsView.FPS60, false); }

	@Override public void setFps60(boolean on) {
		preferences.edit().putBoolean(TagForce3SettingsView.FPS60, on).apply();
		if (view != null) view.speed(duelSpeed(), on && TagForce3Profile.fps60Supported(duelSpeed()), 0);
		refreshSettings();
	}

	private void nextDuelSpeed() {
		setDuelSpeed(TagForce3Profile.nextSpeed(duelSpeed()));
	}

	private void clearSelection() {
		host.setCodePatches(TagForce3Profile.SPEED_SET, null, null, null, null, null, false);
		host.setCodePatches(TagForce3Profile.WIDE_SET, null, null, null, null, null, false);
		host.setCodePatches(TagForce3Profile.PHASE_SET, null, null, null, null, null, false);
		host.setCodePatches(TagForce3Profile.BANNER_SET, null, null, null, null, null, false);
		host.setDisplayCropRule(null, 0, 0, null, 0, 0);
		host.setDisplayCrop(null);
		if (ram != null) host.setMemoryWatches(null, null);
		ram = null;
		// Queued edits belong to the save they were chosen for; a reset, state load or game change drops them.
		pendingEdit = null;
		dropDeckAction();
		pendingOptions.clear();
		reopenDecks = false;
		reopenSettings = false;
		wasInDuel = false;
		closePage();
		view.available(false);
		view.message(0);
		view.duel(null, false);
		view.selection(0);
	}

	private void closePage() {
		settings = null;
		decks = null;
		deckRequests.clear();
		view.showPage(null);
	}

	private void openSettings(int tab) {
		if (ram == null || !current(ram) || ram.catalog() == null) return;
		decks = null;
		settings = new TagForce3SettingsView(view.getContext(), this, this::closePage, tab);
		view.showPage(settings);
	}

	/** The deck recipes, outside duels only; area 0..3 opens a tab of TagForce3Hub, -1 the last one. */
	private void openDecks(int area) {
		RamState active = ram;
		if (active == null || !current(active) || active.catalog() == null) return;
		if (TagForce3Profile.decode(host.readMemoryWatches(active.epoch, 0, TagForce3Profile.DUEL_WATCHES)) != null) return;
		settings = null;
		deckRequests.clear();
		TagForce3DeckView.startAt(area);
		decks = new TagForce3DeckView(view.getContext(), deckSource, this::closePage);
		view.showPage(decks);
	}

	private void loadDisc(RamState target) {
		DiscContent content = target.disc;
		if (!content.verificationStarted) {
			content.verificationStarted = true;
			Log.i(TAG, "Tag Force 3: verifying disc generation " + content.key.generation());
		}
		int stage = content.stage;
		int fingerprints = TagForce3Profile.FINGERPRINT_FILES.length;
		if (stage < fingerprints) {
			boolean boot = TagForce3Data.BOOT_PATH.equals(TagForce3Profile.FINGERPRINT_FILES[stage]);
			read(target, TagForce3Profile.FINGERPRINT_FILES[stage], 0, TagForce3Profile.FINGERPRINT_LENGTHS[stage], bytes -> {
				TagForce3Profile.checkHash(bytes, TagForce3Profile.FINGERPRINTS[stage]);
				if (!boot) return new Boot(new byte[0], null);
				TagForce3Decks.Database database = null;
				try {
					database = TagForce3Decks.parse(bytes);
				} catch (IllegalArgumentException e) {
					Log.w(TAG, "Tag Force 3: deck database unavailable: " + e.getMessage());
				}
				return new Boot(Arrays.copyOfRange(bytes, TagForce3Save.BANLIST_OFFSET,
					TagForce3Save.BANLIST_OFFSET + TagForce3Save.BANLIST_SIZE), database);
			}, (data, failure) -> {
				if (boot && data != null) {
					content.banlistTable = data.banlist;
					content.decks = data.decks;
					content.decksFailed = data.decks == null;
				}
				finishCommonStage(target, failure);
			});
		} else if (stage == fingerprints) {
			read(target, TagForce3Data.ART_PATH, 0, TagForce3Data.ART_INDEX_SIZE, TagForce3Data.ArtIndex::new, (index, failure) -> {
				content.index = index;
				finishCommonStage(target, failure);
			});
		} else if (stage < TagForce3Profile.COMMON_STAGES) {
			read(target, TagForce3Data.BOOT_PATH, TagForce3Data.JPEG_HEADER_OFFSET, TagForce3Data.JPEG_HEADER_SIZE,
				TagForce3Data::jpegHeader, (header, failure) -> {
					content.jpegHeader = header;
					finishCommonStage(target, failure);
				});
		} else {
			// Only the shown language's archive is read; a language change while it loads discards it.
			Language lang = target.language;
			read(target, lang.path(), 0, lang.size, bytes -> {
				TagForce3Profile.checkHash(bytes, lang.hash);
				TagForce3Data.Catalog catalog = new TagForce3Data.Catalog(bytes, lang);
				content.index.checkCoverage(catalog);
				return catalog;
			}, (catalog, failure) -> {
				if (lang != target.language) return;
				if (failure == null) {
					content.catalogs.put(lang, catalog);
					if (content.ids == null) {
						try {
							int[] ids = TagForce3Save.checkIds(catalog.ids());
							content.banlist = TagForce3Save.banlist(content.banlistTable, ids);
							content.ids = ids;
						} catch (IllegalArgumentException e) {
							Log.w(TAG, "Tag Force 3: save functions unavailable: " + e.getMessage());
						}
					}
					Log.i(TAG, "Tag Force 3: disc generation " + content.key.generation() + " verified (" + lang + ")");
				} else if (failure == Failure.CONTENT) {
					// A damaged or changed archive: English is shown instead (wantedLanguage), never mixed data.
					content.rejectedCatalogs.add(lang);
					Log.w(TAG, "Tag Force 3: card archive " + lang.archive + " rejected");
				} else {
					target.verificationFailure = failure;
				}
			});
		}
	}

	private void finishCommonStage(RamState target, Failure failure) {
		if (failure == null) target.disc.stage++;
		else if (failure == Failure.CONTENT) target.disc.rejected = true;
		else target.verificationFailure = failure;
	}

	private void loadCard(RamState target, int id) {
		int generation = target.selectionGeneration;
		TagForce3Data.Catalog catalog = target.catalog();
		int key = target.metadataKey(id);
		execute(target, () -> catalog.card(id), (card, failure) -> {
			// The key of the language read; a language change meanwhile also changes the selection generation.
			if (card != null) target.disc.metadata.put(key, card);
			if (!stillSelected(target, id, generation)) return;
			if (card == null) {
				view.cardUnavailable();
				target.textFailedFor = id;
			} else {
				view.card(card);
			}
			DuoStatus status = host.getStatus();
			if (status.isInGame() && !status.stepping && target.disc.images.get(id) == null
					&& target.artFailedFor != id) loadDuelArt(target, id);
		});
	}

	private void loadDuelArt(RamState target, int id) {
		int generation = target.selectionGeneration;
		loadImage(target, id, (image, failure) -> {
			if (stillSelected(target, id, generation)) {
				if (image == null) target.artFailedFor = id;
				view.art(image, artMessage(failure));
			}
		});
	}

	private void loadImage(RamState target, int id, Result<Bitmap> ready) {
		DiscContent content = target.disc;
		int offset = content.index.slotOffset(id);
		if (offset < 0) {
			ready.deliver(null, Failure.CONTENT);
			return;
		}
		read(target, TagForce3Data.ART_PATH, offset, content.index.slotSize(), bytes -> {
			byte[] jpeg = TagForce3Data.jpeg(bytes, content.jpegHeader);
			return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
		}, (image, failure) -> {
			if (image != null) content.images.put(id, image);
			ready.deliver(image, failure);
		});
	}

	private static int artMessage(Failure failure) {
		return failure == Failure.IO ? R.string.tagforce_art_io : R.string.tagforce_art_invalid;
	}

	private boolean stillSelected(RamState target, int id, int generation) {
		if (background || target.selected != id || target.selectionGeneration != generation) return false;
		TagForce3Profile.Duel latest = TagForce3Profile.decode(host.readMemoryWatches(target.epoch, 0, TagForce3Profile.DUEL_WATCHES));
		return latest != null && latest.cardId == id;
	}

	private boolean current(RamState target) {
		return host != null && target == ram && target.disc == disc
			&& host.isDiscGenerationCurrent(target.disc.key.generation()) && host.isMemoryEpochCurrent(target.epoch);
	}

	private <T> void read(RamState target, String file, int offset, int size, DiscDecoder<T> decode, Result<T> done) {
		if (target.pending) return;
		if (target.read == null || !target.read.matches(file, offset, size)) {
			target.read = new TagForce3Read(file, offset, size);
		}
		TagForce3Read request = target.read;
		if (!request.canTry(SystemClock.elapsedRealtime())) return;
		int length = request.nextSize();
		target.pending = host.readGameFile(file, request.nextOffset(), length, bytes -> {
			target.pending = false;
			if (!current(target)) return;
			if (bytes == null || bytes.length != length) {
				retry(target, request, done);
				return;
			}
			byte[] complete = request.accept(bytes);
			if (complete != null) {
				target.read = null;
				execute(target, () -> decode.decode(complete), done);
			}
		});
		if (!target.pending) retry(target, request, done);
	}

	private <T> void retry(RamState target, TagForce3Read request, Result<T> done) {
		if (!request.retry(SystemClock.elapsedRealtime())) {
			target.read = null;
			done.deliver(null, Failure.IO);
		}
	}

	private <T> void execute(RamState target, Task<T> decode, Result<T> done) {
		target.pending = true;
		try {
			worker.execute(() -> TagForce3Read.decode(() -> {
				Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
				return decode.run();
			}, (data, failure) -> main.post(() -> {
				target.pending = false;
				if (!current(target)) return;
				if (failure == Failure.WORKER) {
					Log.w(TAG, "Tag Force 3: worker could not process data");
					target.disc.trim();
				}
				done.deliver(data, failure);
			})));
		} catch (RejectedExecutionException e) {
			target.pending = false;
			if (current(target)) done.deliver(null, Failure.WORKER);
		}
	}

	// --- Deck database (read-only) ---

	private record Boot(byte[] banlist, TagForce3Decks.Database decks) {}

	private static final int REQUEST_THUMB = 1, REQUEST_ART = 2, REQUEST_PORTRAIT = 3, REQUEST_CARD = 4, REQUEST_INDEX = 5;
	/** Face atlas size: every field/faceicon/mini_bup_*.gim of the ISO listing has 17,616 bytes. */
	private static final int FACE_FILE_SIZE = 17616;

	private static int request(int kind, int id) { return kind << 16 | (id & 0xFFFF); }

	/** Newest request first; a request already waiting moves to the front. */
	private void enqueue(int request) {
		deckRequests.remove(request);
		deckRequests.addFirst(request);
		while (deckRequests.size() > MAX_DECK_REQUESTS) deckRequests.removeLast();
		RamState active = ram;
		DuoStatus status = host != null ? host.getStatus() : null;
		if (active != null && status != null && status.isInGame() && !status.isPauseMenu() && !status.stepping) {
			main.post(() -> {
				if (decks != null && ram == active) pumpDecks(active);
			});
		}
	}

	private void finish(int request, boolean rebuild) {
		deckRequests.remove(request);
		if (rebuild) deckRebuild = true;
		if (deckNotify) return;
		deckNotify = true;
		main.post(() -> {
			deckNotify = false;
			if (decks == null) return;
			if (deckRebuild) {
				deckRebuild = false;
				decks.listsChanged();
			} else {
				decks.dataChanged();
			}
			RamState active = ram;
			if (active != null && current(active)) pumpDecks(active);
		});
	}

	/** One disc read or decode at a time, through the same single-flight path as the duel card. */
	private void pumpDecks(RamState active) {
		if (active.pending || deckRequests.isEmpty() || !current(active)) return;
		int request = deckRequests.peekFirst();
		int kind = request >>> 16, id = request & 0xFFFF;
		DiscContent content = active.disc;
		switch (kind) {
			case REQUEST_THUMB -> {
				int offset = content.index.slotOffset(id);
				if (offset < 0 || content.thumbs.get(id) != null) {
					if (offset < 0) content.failedArt.add(id);
					finish(request, false);
					return;
				}
				read(active, TagForce3Data.ART_PATH, offset, content.index.slotSize(), bytes -> {
					byte[] jpeg = TagForce3Data.jpeg(bytes, content.jpegHeader);
					BitmapFactory.Options options = new BitmapFactory.Options();
					options.inSampleSize = 4;
					options.inPreferredConfig = Bitmap.Config.RGB_565;
					return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
				}, (image, failure) -> {
					if (image != null) content.thumbs.put(id, image);
					else content.failedArt.add(id);
					finish(request, false);
				});
			}
			case REQUEST_ART -> {
				if (content.images.get(id) != null) {
					finish(request, false);
					return;
				}
				loadImage(active, id, (image, failure) -> {
					if (image == null) content.failedArt.add(id);
					finish(request, false);
				});
			}
			case REQUEST_PORTRAIT -> {
				String path = content.decks == null ? null : content.decks.portraitPath(id);
				if (path == null || content.portraits.containsKey(id)) {
					content.portraits.putIfAbsent(id, null);
					finish(request, false);
					return;
				}
				read(active, path, 0, FACE_FILE_SIZE, bytes -> {
					Bitmap atlas = org.ppsspp.ppsspp.duo.games.GimImage.decode(bytes);
					if (atlas == null || atlas.getWidth() < TagForce3Decks.FACE_WIDTH || atlas.getHeight() < TagForce3Decks.FACE_HEIGHT) {
						return null;
					}
					Bitmap face = Bitmap.createBitmap(atlas, 0, 0, TagForce3Decks.FACE_WIDTH, TagForce3Decks.FACE_HEIGHT);
					if (face != atlas) atlas.recycle();
					return face;
				}, (face, failure) -> {
					content.portraits.put(id, face);
					finish(request, false);
				});
			}
			case REQUEST_CARD -> {
				TagForce3Data.Catalog catalog = active.catalog();
				if (catalog == null || content.metadata.get(active.metadataKey(id)) != null) {
					finish(request, false);
					return;
				}
				int key = active.metadataKey(id);
				execute(active, () -> catalog.card(id), (card, failure) -> {
					if (card != null) content.metadata.put(key, card);
					finish(request, false);
				});
			}
			case REQUEST_INDEX -> {
				TagForce3Data.Catalog catalog = active.catalog();
				Language lang = active.language;
				if (catalog == null || content.decks == null || content.deckIndex.containsKey(lang)) {
					finish(request, true);
					return;
				}
				long start = SystemClock.elapsedRealtime();
				execute(active, () -> TagForce3Decks.index(content.decks, catalog), (index, failure) -> {
					if (index != null) {
						if (lang == active.language) content.deckIndex.put(lang, index);
						Log.i(TAG, "Tag Force 3: deck index " + lang + " in " + (SystemClock.elapsedRealtime() - start) + " ms");
					} else {
						content.indexFailed.add(lang);
						Log.w(TAG, "Tag Force 3: deck index failed: " + failure);
					}
					finish(request, true);
				});
			}
			default -> deckRequests.removeFirst();
		}
	}

	/** The game's card back for the main menu, once per disc; a failure keeps the drawn backs. */
	private void loadCardBack(RamState active, DuoStatus status, boolean paused) {
		DiscContent content = active.disc;
		if (content.cardBack != null) {
			view.cardBack(content.cardBack);
			return;
		}
		if (content.cardBackTried || paused || !status.isInGame() || active.pending || !view.wantsCardBack()) return;
		content.cardBackTried = true;
		read(active, CARD_ALBUM, 0, CARD_ALBUM_SIZE, bytes -> {
			Bitmap back = org.ppsspp.ppsspp.duo.games.GimImage.decode(TagForce3Decks.ehpMember(bytes, "dmy_card00.gim"));
			if (back == null) throw new IllegalArgumentException("Kartenrückseite");
			return back;
		}, (back, failure) -> {
			content.cardBack = back;
			if (back != null) view.cardBack(back);
			else Log.w(TAG, "Tag Force 3: card back unavailable: " + failure);
		});
	}

	/** The GX main menu portrait, once per disc and after the card back (one read at a time); a failure leaves the stage without it. */
	private void loadPortrait(RamState active, DuoStatus status, boolean paused) {
		DiscContent content = active.disc;
		if (content.portrait != null) {
			view.portrait(content.portrait);
			return;
		}
		if (content.portraitTried || !content.cardBackTried || paused || !status.isInGame() || active.pending || !view.wantsPortrait()) return;
		content.portraitTried = true;
		read(active, TITLE_MENU, PORTRAIT_OFFSET, PORTRAIT_SIZE, bytes -> {
			Bitmap image = org.ppsspp.ppsspp.duo.games.GimImage.decode(bytes);
			if (image == null || image.getWidth() != 256 || image.getHeight() != 256) throw new IllegalArgumentException("Titelbild");
			return image;
		}, (image, failure) -> {
			content.portrait = image;
			if (image != null) view.portrait(image);
			else Log.w(TAG, "Tag Force 3: title portrait unavailable: " + failure);
		});
	}

	/** Own decks and the collection from the loaded save: two reads, nothing is written. */
	private void readOwnDecks(RamState active) {
		if (active.ownReading || !current(active)) return;
		if (active.save == null || !active.save.loaded) {
			active.ownDecks = null;
			active.collection = null;
			active.ownBlock = null;
			return;
		}
		active.ownReading = true;
		boolean queued = host.readModuleMemory(address(TagForce3Decks.OWN_READ), TagForce3Decks.OWN_READ_SIZE, active.epoch, (status, block) -> {
			if (!current(active)) return;
			if (status != DuoModContext.MEMORY_OK || block == null) {
				active.ownReading = false;
				finish(0, true);
				return;
			}
			List<TagForce3Decks.Deck> own = new ArrayList<>();
			String current = view.getContext().getString(R.string.tagforce_db_current);
			for (TagForce3Decks.Deck deck : TagForce3Decks.ownDecks(block, current)) {
				boolean known = true;
				for (int id : deck.all()) known &= active.catalog().hasCard(id);
				if (known) own.add(deck);
				else Log.w(TAG, "Tag Force 3: own deck " + deck.key + " holds unknown cards, left out");
			}
			active.ownDecks = own;
			active.ownBlock = block;
			boolean cards = host.readModuleMemory(address(TagForce3Save.CARDS), TagForce3Save.CARD_BYTES, active.epoch, (state, records) -> {
				active.ownReading = false;
				if (!current(active)) return;
				active.collection = state == DuoModContext.MEMORY_OK ? records : null;
				finish(0, true);
			});
			if (!cards) {
				active.ownReading = false;
				finish(0, true);
			}
		});
		if (!queued) active.ownReading = false;
	}

	// --- Deck recipes: taking a deck over and adding missing cards. Both write the loaded save in RAM only,
	// with the same compare-and-replace patches as the other functions; the player saves in the game. ---

	/** Whether deck actions may write now; tells the deck page when that changes and drops a waiting action. */
	private void updateWriteBlock(RamState active, TagForce3Save.View save, DuoStatus status, boolean paused, boolean inDuel) {
		boolean place = false;
		for (int i = 0; i < TagForce3Profile.PLACE_COUNT; i++) {
			place |= host.readMemoryWatches(active.epoch, TagForce3Profile.PLACE_WATCHES + i, 1) != null;
		}
		int block = save == null || !save.loaded ? R.string.tagforce_take_no_save
			: inDuel ? R.string.tagforce_take_duel
			: paused || !status.isInGame() ? R.string.tagforce_take_paused
			: !place ? R.string.tagforce_take_place : 0;
		if (block == active.writeBlock) return;
		active.writeBlock = block;
		if (block != 0 && pendingDeck != null) {
			pendingDeck = null;
			deckDone(false, text(R.string.tagforce_take_cancelled));
		}
		finish(0, false);
	}

	private void dropDeckAction() {
		pendingDeck = null;
		if (deckBusy) {
			deckBusy = false;
			deckFailed = true;
			deckResult = deckLabel + " · " + text(R.string.tagforce_take_cancelled);
		}
	}

	private String text(int id, Object... args) {
		return view == null ? "" : view.getContext().getString(id, args);
	}

	private RamState writable() {
		RamState active = editable();
		return active != null && active.writeBlock == 0 ? active : null;
	}

	private void deckAction(String label, Runnable action) {
		if (deckBusy) return;
		deckBusy = true;
		deckFailed = false;
		deckLabel = label;
		deckResult = label + " · " + text(R.string.tagforce_take_waiting);
		pendingDeck = action;
		finish(0, false);
	}

	private void deckDone(boolean ok, String message) {
		deckBusy = false;
		deckFailed = !ok;
		deckResult = deckLabel + " · " + message;
		Log.i(TAG, "Tag Force 3: deck action " + (ok ? "done" : "failed") + ": " + deckResult);
		finish(0, false);
	}

	/** Raises the given cards to the given copies; every other card record stays as it is. */
	private void addCards(Map<Integer, Integer> needed, String label) {
		Map<Integer, Integer> wanted = new LinkedHashMap<>(needed);
		deckAction(label, () -> {
			RamState active = writable();
			if (active == null) {
				deckDone(false, text(R.string.tagforce_take_cancelled));
				return;
			}
			active.saveBusy = true;
			boolean queued = host.readModuleMemory(address(TagForce3Save.CARDS), TagForce3Save.CARD_BYTES, active.epoch, (status, records) -> {
				active.saveBusy = false;
				if (!current(active) || status != DuoModContext.MEMORY_OK || records == null) {
					deckDone(false, text(R.string.tagforce_edit_failed));
					return;
				}
				execute(active, () -> TagForce3Save.ensure(records, active.disc.ids, active.disc.banlist, wanted), (changed, failure) -> {
					if (changed == null) {
						deckDone(false, text(R.string.tagforce_edit_failed));
						return;
					}
					int added = TagForce3Save.added(records, changed);
					patch(active, TagForce3Save.CARDS, records, changed, ok -> {
						deckDone(ok, ok ? text(R.string.tagforce_add_done, added) : text(R.string.tagforce_edit_retry));
						if (ok) readOwnDecks(active);
					});
				});
			});
			if (!queued) {
				active.saveBusy = false;
				deckDone(false, text(R.string.tagforce_edit_failed));
			}
		});
	}

	private record Takeover(TagForce3Decks.Plan plan, byte[] cards, byte[] own, TagForce3Decks.Backup backup) {}

	/**
	 * Makes a deck the player's current deck: reads the card records and the user recipes with the current
	 * deck, then on the worker checks the deck again against the fresh data. Two writes: first the cards
	 * the deck lacks (only those), then user recipes and current deck in one piece, so the old deck is in
	 * its backup slot exactly when the new one replaces it. The deck is written only after the cards.
	 */
	private void takeOver(TagForce3Decks.Deck deck, String name, boolean withoutBackup, String label) {
		deckAction(label, () -> {
			RamState active = writable();
			if (active == null) {
				deckDone(false, text(R.string.tagforce_take_cancelled));
				return;
			}
			active.saveBusy = true;
			boolean queued = host.readModuleMemory(address(TagForce3Save.CARDS), TagForce3Save.CARD_BYTES, active.epoch, (status, records) -> {
				if (!current(active) || status != DuoModContext.MEMORY_OK || records == null) {
					active.saveBusy = false;
					deckDone(false, text(R.string.tagforce_edit_failed));
					return;
				}
				boolean second = host.readModuleMemory(address(TagForce3Decks.OWN_READ), TagForce3Decks.OWN_READ_SIZE, active.epoch, (state, own) -> {
					active.saveBusy = false;
					if (!current(active) || state != DuoModContext.MEMORY_OK || own == null) {
						deckDone(false, text(R.string.tagforce_edit_failed));
						return;
					}
					int[] time = now();
					execute(active, () -> {
						TagForce3Decks.Plan plan = TagForce3Decks.plan(deck, records, active.disc.ids, active.disc.banlist);
						if (!plan.allowed()) return new Takeover(plan, null, null, null);
						byte[] cards = plan.complete() ? records : TagForce3Save.ensure(records, active.disc.ids, active.disc.banlist, plan.needed);
						TagForce3Decks.Backup backup = TagForce3Decks.backupSlot(own);
						if (backup.slot < 0 && !withoutBackup) return new Takeover(plan, cards, null, backup);
						return new Takeover(plan, cards, TagForce3Decks.takeover(own, deck, name, backup, time), backup);
					}, (result, failure) -> {
						if (result == null) {
							deckDone(false, text(R.string.tagforce_take_damaged));
						} else if (result.cards() == null) {
							deckDone(false, text(R.string.tagforce_take_not_allowed));
						} else if (result.own() == null) {
							deckDone(false, text(R.string.tagforce_take_no_slot));
						} else {
							writeTakeover(active, records, own, result);
						}
					});
				});
				if (!second) {
					active.saveBusy = false;
					deckDone(false, text(R.string.tagforce_edit_failed));
				}
			});
			if (!queued) {
				active.saveBusy = false;
				deckDone(false, text(R.string.tagforce_edit_failed));
			}
		});
	}

	private void writeTakeover(RamState active, byte[] records, byte[] own, Takeover result) {
		patch(active, TagForce3Save.CARDS, records, result.cards(), cardsOk -> {
			if (!cardsOk) {
				deckDone(false, text(R.string.tagforce_edit_retry));
				return;
			}
			boolean added = result.cards() != records;
			if (active.writeBlock != 0) {
				readOwnDecks(active);
				deckDone(false, text(added ? R.string.tagforce_take_cards_only : R.string.tagforce_take_cancelled));
				return;
			}
			patch(active, TagForce3Decks.OWN_READ, own, result.own(), ok -> {
				readOwnDecks(active);
				if (!ok) {
					deckDone(false, text(added ? R.string.tagforce_take_cards_only : R.string.tagforce_edit_retry));
					return;
				}
				TagForce3Decks.Backup backup = result.backup();
				String saved = backup.slot < 0 ? text(R.string.tagforce_take_no_backup)
					: text(backup.existing ? R.string.tagforce_take_backup_existing : R.string.tagforce_take_backup, backup.slot + 1);
				deckDone(true, text(R.string.tagforce_take_done, result.plan().lacking, saved));
			});
		});
	}

	/** Device time for the backup recipe's date, as the game writes its own (year, month 1-12, day, h, min, s). */
	private static int[] now() {
		java.util.Calendar c = java.util.Calendar.getInstance();
		return new int[] {c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH),
			c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), c.get(java.util.Calendar.SECOND)};
	}

	private final class DeckSource implements TagForce3DeckView.Source {
		private RamState active() {
			RamState active = ram;
			return active != null && current(active) ? active : null;
		}

		@Override public Language language() { return language; }

		@Override public TagForce3Decks.Database database() {
			RamState active = active();
			if (active == null || active.disc.decks == null || active.disc.indexFailed.contains(active.language)) return null;
			return active.disc.decks;
		}

		@Override public TagForce3Decks.Index index() {
			RamState active = active();
			if (active == null) return null;
			TagForce3Decks.Index index = active.disc.deckIndex.get(active.language);
			if (index == null && active.disc.decks != null && !active.disc.indexFailed.contains(active.language)) {
				enqueue(request(REQUEST_INDEX, 0));
			}
			return index;
		}

		@Override public List<TagForce3Decks.Deck> ownDecks() {
			RamState active = active();
			return active == null || active.save == null || !active.save.loaded ? null : active.ownDecks;
		}

		@Override public boolean saveLoaded() {
			RamState active = active();
			return active != null && active.save != null && active.save.loaded;
		}

		@Override public int copies(int card) {
			RamState active = active();
			return active == null ? -1 : TagForce3Decks.copies(active.collection, active.disc.ids, card);
		}

		@Override public boolean collectionKnown() {
			RamState active = active();
			return active != null && active.collection != null && active.disc.ids != null;
		}

		@Override public boolean favorite(int key) {
			return preferences != null && preferences.getStringSet(FAVORITES, java.util.Collections.emptySet()).contains(Integer.toString(key));
		}

		@Override public void setFavorite(int key, boolean on) {
			if (preferences == null) return;
			Set<String> next = new HashSet<>(preferences.getStringSet(FAVORITES, java.util.Collections.emptySet()));
			if (on) next.add(Integer.toString(key));
			else next.remove(Integer.toString(key));
			preferences.edit().putStringSet(FAVORITES, next).apply();
		}

		@Override public TagForce3Data.Brief brief(int card) {
			RamState active = active();
			TagForce3Data.Catalog catalog = active == null ? null : active.catalog();
			if (catalog == null) return null;
			return active.disc.briefs.computeIfAbsent(active.language, k -> new HashMap<>()).computeIfAbsent(card, catalog::brief);
		}

		@Override public TagForce3Data.Card card(int card) {
			RamState active = active();
			if (active == null) return null;
			TagForce3Data.Card data = active.disc.metadata.get(active.metadataKey(card));
			if (data == null && active.catalog() != null && active.catalog().hasCard(card)) enqueue(request(REQUEST_CARD, card));
			return data;
		}

		@Override public Bitmap thumb(int card) {
			RamState active = active();
			if (active == null || card <= 0) return null;
			Bitmap image = active.disc.thumbs.get(card);
			if (image == null) image = active.disc.images.get(card);
			if (image == null && !active.disc.failedArt.contains(card)) enqueue(request(REQUEST_THUMB, card));
			return image;
		}

		@Override public Bitmap art(int card) {
			RamState active = active();
			if (active == null) return null;
			Bitmap image = active.disc.images.get(card);
			if (image == null && !active.disc.failedArt.contains(card)) enqueue(request(REQUEST_ART, card));
			return image;
		}

		@Override public Bitmap portrait(int owner) {
			RamState active = active();
			if (active == null || active.disc.decks == null || active.disc.decks.portraitPath(owner) == null) return null;
			if (!active.disc.portraits.containsKey(owner)) enqueue(request(REQUEST_PORTRAIT, owner));
			return active.disc.portraits.get(owner);
		}

		@Override public void zoom(Bitmap image, String name) {
			if (view != null) view.showZoom(image, name);
		}

		@Override public void refreshSave() {
			RamState active = active();
			if (active != null) readOwnDecks(active);
		}

		@Override public int writeBlock() {
			RamState active = active();
			return active == null ? R.string.tagforce_take_no_save : active.writeBlock;
		}

		@Override public TagForce3Decks.Plan plan(TagForce3Decks.Deck deck) {
			RamState active = active();
			if (active == null || active.collection == null || active.disc.ids == null || active.disc.banlist == null) return null;
			return TagForce3Decks.plan(deck, active.collection, active.disc.ids, active.disc.banlist);
		}

		@Override public TagForce3Decks.Backup backup() {
			RamState active = active();
			if (active == null || active.ownBlock == null) return null;
			try {
				TagForce3Decks.current(active.ownBlock);
				return TagForce3Decks.backupSlot(active.ownBlock);
			} catch (IllegalArgumentException e) {
				return null;
			}
		}

		@Override public void takeOver(TagForce3Decks.Deck deck, String name, boolean withoutBackup) {
			TagForce3Mod.this.takeOver(deck, name, withoutBackup, text(R.string.tagforce_take, name));
		}

		@Override public void addCards(Map<Integer, Integer> needed, String label) {
			TagForce3Mod.this.addCards(needed, label);
		}

		@Override public String actionResult() { return deckResult; }
		@Override public boolean actionBusy() { return deckBusy; }
		@Override public boolean actionFailed() { return deckFailed; }
	}
}
