package org.ppsspp.ppsspp.duo;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Display;
import android.view.View;

// Services the host offers to the active mod.
public interface DuoModContext {
	// Themed context of the second display. Use it to build views.
	Context getContext();

	Display getDisplay();

	DuoSettings getSettings();

	DuoStatus getStatus();

	// Icon of the running game, or null.
	Bitmap getGameIcon();

	// Short haptic tick, if enabled in the settings.
	void haptic(View view);

	// Closes the emulator the way PPSSPP's own "Exit" does (the activity finishes, emulation shuts down).
	// Used by the TagForce-Duo updater right before Android's installation dialog.
	void exitApp();

	// Hides or shows the host's tab bar. When hidden, a tap near the top edge or a swipe in from the
	// middle of a side edge brings it back for a few seconds. In immersive mode (game mods only) the
	// bar is hidden either way and only the swipe works.
	void setTabBarVisible(boolean visible);

	// Input to the emulator. Presses are only applied while a game is in the foreground.
	void pressButton(int pspButtonMask, boolean down);

	// Down and up in the same frame. Fine for virtual keys (save state, screenshot...), but too
	// short for PSP buttons: games poll those once per frame, so hold them with pressButton.
	void tapVirtKey(int virtKey);

	void virtKey(int virtKey, boolean down);

	void setAnalog(int stick, float x, float y);

	// Button presses since the last call (any source), oldest first. Sampled once per frame and
	// buffered (up to 64), so poll at least a few times per second if you need every press.
	java.util.List<DuoButtonPress> pollButtonPresses();

	interface GameFileCallback {
		// data is null if the read failed. Called on the UI thread.
		void onGameFile(byte[] data);
	}

	// Reads up to 1 MB from one of the game's files, e.g. "disc0:/PSP_GAME/USRDIR/DATA.BIN". One
	// request is served per frame, so large scans take a while; cache the results. Pending requests
	// are dropped when the mod is deactivated.
	boolean readGameFile(String path, int offset, int size, GameFileCallback callback);

	interface FindCallback {
		// address is 0 if nothing matched. Called on the UI thread.
		void onFound(int address);
	}

	// Signature scan, for finding game data in versions a mod wasn't written for: the first 4-aligned
	// address in [start, end) where the u32 at address + offsets[i] equals values[i] for all i.
	// Scans one request per frame; cache the result per game version.
	boolean findMemory(int start, int end, int[] offsets, int[] values, FindCallback callback);

	// Memory ranges copied every frame while this mod is active. Cleared when the mod is deactivated.
	boolean setMemoryWatches(int[] addresses, int[] sizes);

	// Latest copy of watch #index, or null if not readable.
	byte[] readMemoryWatch(int index);

	/** Reads small windows relative to unique, currently loaded PSP modules. */
	boolean setModuleWatches(String[] modules, int[] offsets, int[] sizes);

	/** Concatenates all watches from one frame or returns null if one is unavailable. */
	byte[] readMemoryFrame(long epoch);

	/** Checks whether a queued result still belongs to the current emulator state. */
	boolean isMemoryEpochCurrent(long epoch);

	/** Checks whether this result belongs to the currently mounted disc. */
	boolean isDiscGenerationCurrent(long generation);

	/** Module watches whose offset also depends on a u32 slot index kept inside the same module. */
	boolean setModuleWatches(String[] modules, int[] offsets, int[] sizes, int[] indexOffsets, int[] indexScales);

	/** Watches [first, first + count) of one frame for this epoch, or null if one is unavailable. */
	byte[] readMemoryWatches(long epoch, int first, int count);

	/** Memory relative to a loaded PSP module, optionally shifted by a u32 slot index inside it. */
	final class ModuleAddress {
		public final String module;
		public final int offset, indexOffset, indexScale;

		public ModuleAddress(String module, int offset, int indexOffset, int indexScale) {
			this.module = module;
			this.offset = offset;
			this.indexOffset = indexOffset;
			this.indexScale = indexScale;
		}
	}

	int MEMORY_OK = 0, MEMORY_UNAVAILABLE = 1, MEMORY_STALE = 2, MEMORY_CHANGED = 3;

	interface MemoryCallback {
		// data is the read result (null for patches and failures). Called on the UI thread.
		void onMemory(int status, byte[] data);
	}

	/** One-shot read served on the emu thread between frames, only for the given epoch. */
	boolean readModuleMemory(ModuleAddress address, int size, long epoch, MemoryCallback callback);

	/**
	 * Compare-and-set write served on the emu thread between frames. Nothing is written unless the
	 * whole range still equals expected and the epoch is current, and nothing while a PSP utility
	 * dialog (the game saving or loading) runs: MEMORY_UNAVAILABLE. Only for explicit user actions.
	 */
	boolean patchModuleMemory(ModuleAddress address, byte[] expected, byte[] replacement, long epoch, MemoryCallback callback);

	/** Main screen shows only this part of the PSP image (PSP pixels), unstretched. Null restores it. */
	void setDisplayCrop(android.graphics.Rect crop);

	/**
	 * Crop decided by the emulator every frame: crop while (u32[module + offset] & mask) == value held
	 * in any sample nearAge..farAge frames ago, to match a game that shows a scene some frames after it
	 * sets its flag. Null removes the rule. Sending the same rule again is cheap and keeps its history.
	 */
	boolean setDisplayCropRule(ModuleAddress flag, int mask, int value, android.graphics.Rect crop, int nearAge, int farAge);

	/**
	 * Patch set 0..3 the emulator keeps in the wanted state every frame (also after save states and
	 * resets). Per site: pointer -1 for code at module + offset, else the module offset of a u32
	 * pointer, the site being data at pointer + offset (what the module loaded into the heap); the
	 * original and the replacement word, equal for a site that is only checked. Nothing is changed
	 * unless every site holds one of its words. enabled false or a null module restores the
	 * originals. Sending the same set again is cheap.
	 */
	default boolean setCodePatches(int set, String module, int[] pointers, int[] offsets, int[] originals,
			int[] replacements, boolean enabled) {
		return setCodePatches(set, module, pointers, offsets, originals, replacements, enabled, null, null);
	}

	/**
	 * As above, with a guard module (null: none): the set is patched only while that module is loaded
	 * too, e.g. main module code during a duel only. Alternates (null: none) are pairs of site index
	 * and a further known word of that site, the replacements of the set's other variants, so the set
	 * can switch between variants and accepts a save state made with another one.
	 */
	boolean setCodePatches(int set, String module, int[] pointers, int[] offsets, int[] originals, int[] replacements,
		boolean enabled, String guard, int[] alternates);

	/** 0 no set, module or data not loaded, 1 original, 2 patched, 3 unexpected (left alone). */
	int codePatchState(int set);

	interface TextCallback { void onText(String text); }

	/** Opens the Android keyboard on the host activity for one explicit text entry. */
	void promptForText(String title, String initial, String accept, String cancel, TextCallback callback);

	void closeTextPrompt();
}
