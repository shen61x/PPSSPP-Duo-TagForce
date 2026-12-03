// Copyright (c) 2012- PPSSPP Project.

// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, version 2.0 or later versions.

// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License 2.0 for more details.

// A copy of the GPL 2.0 should have been included with the program.
// If not, see http://www.gnu.org/licenses/

// Official git repository and contact information can be found at
// https://github.com/hrydgard/ppsspp and http://www.ppsspp.org/.

#include "ppsspp_config.h"

#if PPSSPP_PLATFORM(ANDROID)

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "Common/Log.h"
#include "Common/File/DirListing.h"
#include "Common/TimeUtil.h"
#include "Common/Input/InputState.h"
#include "Common/Data/Format/JSONWriter.h"
#include "Core/Config.h"
#include "Core/Core.h"
#include "Core/ControlMapper.h"
#include "Core/KeyMap.h"
#include "Core/MemMap.h"
#include "Core/MIPS/MIPS.h"
#include "Core/SaveState.h"
#include "Core/System.h"
#include "Core/ELF/ParamSFO.h"
#include "Core/FileSystems/MetaFileSystem.h"
#include "Core/HLE/sceCtrl.h"
#include "Core/HLE/sceKernelModule.h"
#include "Core/HLE/sceKernelThread.h"
#include "Core/HLE/sceUtility.h"
#include "Core/HW/Display.h"
#include "GPU/Common/PresentationCommon.h"
#include "UI/GameInfoCache.h"

#include "android/jni/DuoBridge.h"
#include "android/jni/DuoCrop.h"
#include "android/jni/DuoPatch.h"

namespace {

// A press that waited this long (the render loop was stopped, for example) is dropped. Releases
// are never dropped, so nothing can get stuck.
constexpr double MAX_PRESS_AGE = 0.5;
constexpr int MAX_WATCHES = 16;
constexpr uint32_t MAX_WATCH_BYTES = 16 * 1024;
// Save slot info comes from SaveState's cached listing; refreshed this often and when the slot changes.
constexpr double SLOT_INFO_INTERVAL = 3.0;

enum class CommandType {
	PSP_BUTTON,
	VIRT_KEY,
};

struct Command {
	CommandType type;
	uint32_t code;
	bool down;
	double time;
};

struct Watch {
	std::string module;
	uint32_t address = 0;
	uint32_t size = 0;
	// Optional slot index inside the module: address += indexScale * u32[module + indexOffset].
	int32_t indexOffset = -1;
	uint32_t indexScale = 0;
	bool valid = false;
	std::vector<uint8_t> data;
};

// Resolves module + offset (+ an optional u32 slot index read from the same module) to a PSP
// address inside that module's memory block. Emu thread only. Returns false if the module is not
// loaded exactly once or the range would leave the module.
bool ResolveModuleRange(std::string_view module, uint32_t offset, int32_t indexOffset, uint32_t indexScale,
		uint32_t size, uint32_t *address) {
	uint32_t base = 0, moduleSize = 0;
	if (!KernelGetModuleMemoryRange(module, &base, &moduleSize)) {
		return false;
	}
	uint64_t relative = offset;
	if (indexOffset >= 0) {
		if ((uint64_t)indexOffset + 4 > moduleSize || !Memory::IsValidRange(base + (uint32_t)indexOffset, 4)) {
			return false;
		}
		uint32_t index;
		memcpy(&index, Memory::GetPointerUnchecked(base + (uint32_t)indexOffset), 4);
		relative += (uint64_t)index * indexScale;
	}
	if (relative + size > moduleSize || (uint64_t)base + relative + size > UINT32_MAX) {
		return false;
	}
	*address = base + (uint32_t)relative;
	return Memory::IsValidRange(*address, size);
}

struct Status {
	std::string state = "menu";
	bool stepping = false;
	std::string language;
	std::string gameId;
	std::string discVersion;
	std::string title;
	std::string path;
	float vps = 0.0f;
	float fps = 0.0f;
	float actualFps = 0.0f;
	bool fastForward = false;
	bool networking = false;  // WLAN (ad hoc / infrastructure) enabled for the game.
	bool utilityDialog = false;  // A PSP utility dialog or the savedata thread runs (the game saves or loads).
	int fpsLimit = 0;
	int slot = 0;
	int slotCount = 0;
	bool slotUsed = false;
	std::string slotDate;
	int iconGeneration = 0;
	uint32_t frame = 0;
	uint32_t epoch = 0;
	uint32_t discGeneration = 0;
};

std::atomic<bool> g_active{};
std::atomic<bool> g_releaseAllRequested{};

std::mutex g_commandLock;
std::vector<Command> g_commands;

std::mutex g_analogLock;
bool g_analogDirty[2]{};
float g_analog[2][2]{};

std::mutex g_watchLock;
std::vector<Watch> g_watches;
std::atomic<uint32_t> g_watchEpoch{};
std::atomic<uint32_t> g_discGeneration{};
bool g_discReplaced = false;  // Under g_watchLock.
Path g_bootPath;
File::FileInfo g_bootInfo;  // Only used by the core lifecycle observer under g_watchLock.

std::mutex g_statusLock;
Status g_status;
std::string g_iconData;

// PSP buttons that went down, from any source (physical pad, touch controls, the second screen).
struct ButtonPress {
	uint32_t buttons;
	int32_t timeMs;
};
constexpr size_t MAX_BUTTON_PRESSES = 64;
std::mutex g_pressLock;
std::vector<ButtonPress> g_presses;
uint32_t g_prevButtons = 0;  // emu thread only

// Reads from the game's own files (disc0:/...), for mods that need game data such as map textures.
// Done on the emu thread between frames, one request per frame, so no file handle outlives a frame
// (savestates serialize open files) and the file system can't be torn down under us.
constexpr uint32_t MAX_FILE_READ = 1024 * 1024;
struct FileRequest {
	int id;
	std::string path;
	uint32_t offset;
	uint32_t size;
	bool done = false;
	bool ok = false;
	std::vector<uint8_t> data;
};
std::mutex g_fileLock;
std::vector<FileRequest> g_fileRequests;
int g_nextFileId = 1;

// Signature scans, so mods can find their data in game versions they weren't written for. A
// pattern is a set of (offset, u32 value) pairs that must all match. Also served one per frame.
struct FindRequest {
	int id;
	uint32_t start;
	uint32_t end;
	std::vector<uint32_t> offsets;
	std::vector<uint32_t> values;
	bool done = false;
	uint32_t result = 0;
};
std::mutex g_findLock;
std::vector<FindRequest> g_findRequests;
int g_nextFindId = 1;

// One-shot reads and compare-and-set patches of PSP memory relative to a loaded module, for mods
// that change game state on explicit user request. Served one per frame on the emu thread, between
// frames, and only for the observation epoch the mod saw. A patch writes nothing unless every byte
// of the target range still equals `expected`, so a game update in between is never overwritten, and
// nothing while a PSP utility dialog runs (the game saving or loading): it answers UNAVAILABLE then.
constexpr uint32_t MAX_MEMORY_REQUEST = 64 * 1024;
enum class MemoryStatus : uint8_t {
	OK = 0,
	UNAVAILABLE = 1,
	STALE = 2,
	MISMATCH = 3,
};
struct MemoryRequest {
	int id;
	uint32_t epoch;
	std::string module;
	uint32_t offset;
	int32_t indexOffset;
	uint32_t indexScale;
	uint32_t size;
	bool patch;
	std::vector<uint8_t> expected;
	std::vector<uint8_t> replacement;
	bool done = false;
	MemoryStatus status = MemoryStatus::UNAVAILABLE;
	std::vector<uint8_t> data;
};
std::mutex g_memoryLock;
std::vector<MemoryRequest> g_memoryRequests;
int g_nextMemoryId = 1;

// Main screen crop decided on the emu thread every frame from a flag word in a loaded module, so it
// follows the game frame by frame instead of the second screen's slower status poll. Games present a
// scene some frames after they switch the flag (Tag Force 3: exactly 6 frames, measured at duel
// start, cutscene start and end and card details); the crop is kept while the flag said "show" in
// any of the samples [nearAge, farAge] frames ago, so it turns on one frame before the scene and off
// one frame after it. A sample that cannot be read counts as "do not crop".
struct CropRule {
	std::string module;
	uint32_t offset = 0;
	uint32_t mask = 0;
	uint32_t value = 0;
	int x = 0, y = 0, w = 0, h = 0;
	int nearAge = 0, farAge = 0;
	bool operator==(const CropRule &o) const {
		return module == o.module && offset == o.offset && mask == o.mask && value == o.value && x == o.x
			&& y == o.y && w == o.w && h == o.h && nearAge == o.nearAge && farAge == o.farAge;
	}
};
constexpr int MAX_CROP_AGE = 15;
std::mutex g_cropLock;
CropRule g_cropRule;  // Under g_cropLock. Empty module: no rule.
bool g_cropRuleChanged = false;  // Under g_cropLock.
// Emu thread only.
DuoCropState g_cropState;
bool g_cropShown = false;

// Patch sets for one loaded module, kept in the wanted state on the emu thread every frame: when
// the module is loaded and every site holds either its original or its replacement word, the sites
// are switched to the wanted one. Any other word (another game revision, a changed module) leaves
// the whole set untouched. A site is either code at module + offset, or data at pointer + offset
// where the pointer is a u32 stored in the module (data the module loaded into the heap). A site
// whose original equals its replacement is only checked (a guard, e.g. a file magic). Because the
// sets are re-checked every frame, a save state, a reset or a reload of the module from either mode
// ends up in the wanted mode within one frame. Sets are independent: one that cannot apply yet (its
// data is not loaded) does not hold back another. A set with a guard module is wanted only while
// that module is loaded too (code of the main module patched only during a duel); alternates are
// further known words per site (pairs of site index and word: the other variants of the set), see
// DuoPatch.h.
struct CodePatchSet {
	std::string module, guard;
	std::vector<int32_t> pointers;  // -1: code at module + offset; else module offset of a u32 pointer.
	std::vector<uint32_t> offsets, originals, replacements, alternates;
	bool enabled = false;
};
constexpr int MAX_PATCH_SETS = 4;
constexpr size_t MAX_CODE_PATCHES = 256;
std::mutex g_patchLock;
CodePatchSet g_patchSets[MAX_PATCH_SETS];  // Under g_patchLock.
bool g_patchSetChanged[MAX_PATCH_SETS]{};  // Under g_patchLock.
// Emu thread only.
CodePatchSet g_patchActive[MAX_PATCH_SETS];
uint32_t g_patchBase[MAX_PATCH_SETS]{};  // Module base the last check saw, 0 if not loaded.
// 0 no set, module or data not loaded, 1 original, 2 patched, 3 mismatch.
std::atomic<int> g_patchState[MAX_PATCH_SETS]{};
int g_patchDeferred[MAX_PATCH_SETS]{};  // Emu thread only: frames a write waited for a thread to leave.

// Emu thread only.
uint32_t g_heldButtons = 0;
std::vector<uint32_t> g_heldVirtKeys;
bool g_analogHeld[2]{};
std::string g_lastGamePath;
std::shared_ptr<GameInfo> g_iconInfo;
double g_lastSlotCheck = 0.0;
int g_lastSlotChecked = -1;
bool g_slotUsed = false;
std::string g_slotDate;
std::vector<double> g_rescanTimes;
uint32_t g_frameCounter = 0;

void ReleaseEverything() {
	if (g_heldButtons) {
		g_controlMapper.PSPKey(DEVICE_ID_TOUCH, g_heldButtons, KeyInputFlags::UP);
		g_heldButtons = 0;
	}
	for (uint32_t vkey : g_heldVirtKeys) {
		g_controlMapper.PSPKey(DEVICE_ID_TOUCH, vkey, KeyInputFlags::UP);
	}
	g_heldVirtKeys.clear();
	for (int stick = 0; stick < 2; stick++) {
		if (g_analogHeld[stick]) {
			__CtrlSetAnalogXY(stick, 0.0f, 0.0f);
			g_analogHeld[stick] = false;
		}
	}
}

void ProcessCommands(double now) {
	std::vector<Command> commands;
	{
		std::lock_guard<std::mutex> guard(g_commandLock);
		commands.swap(g_commands);
	}

	if (g_releaseAllRequested.exchange(false)) {
		ReleaseEverything();
	}

	for (const Command &cmd : commands) {
		if (cmd.down && now - cmd.time > MAX_PRESS_AGE) {
			continue;
		}
		const KeyInputFlags flags = cmd.down ? KeyInputFlags::DOWN : KeyInputFlags::UP;
		if (cmd.type == CommandType::PSP_BUTTON) {
			g_controlMapper.PSPKey(DEVICE_ID_TOUCH, cmd.code, flags);
			if (cmd.down) {
				g_heldButtons |= cmd.code;
			} else {
				g_heldButtons &= ~cmd.code;
			}
		} else {
			g_controlMapper.PSPKey(DEVICE_ID_TOUCH, cmd.code, flags);
			if (cmd.code == VIRTKEY_SAVE_STATE && cmd.down) {
				// Saving is asynchronous and doesn't update SaveState's cached directory listing,
				// so rescan a bit later (twice, in case the save is slow).
				g_rescanTimes.push_back(now + 1.0);
				g_rescanTimes.push_back(now + 4.0);
			}
			auto it = std::find(g_heldVirtKeys.begin(), g_heldVirtKeys.end(), cmd.code);
			if (cmd.down && it == g_heldVirtKeys.end()) {
				g_heldVirtKeys.push_back(cmd.code);
			} else if (!cmd.down && it != g_heldVirtKeys.end()) {
				g_heldVirtKeys.erase(it);
			}
		}
	}
}

void ApplyAnalog(bool inGame) {
	bool dirty[2];
	float values[2][2];
	{
		std::lock_guard<std::mutex> guard(g_analogLock);
		memcpy(dirty, g_analogDirty, sizeof(dirty));
		memcpy(values, g_analog, sizeof(values));
		g_analogDirty[0] = false;
		g_analogDirty[1] = false;
	}
	for (int stick = 0; stick < 2; stick++) {
		if (!dirty[stick]) {
			continue;
		}
		const bool centered = values[stick][0] == 0.0f && values[stick][1] == 0.0f;
		// Only write a centered stick if we moved it, so we don't fight a physical stick.
		if (inGame && (!centered || g_analogHeld[stick])) {
			__CtrlSetAnalogXY(stick, values[stick][0], values[stick][1]);
		}
		g_analogHeld[stick] = inGame && !centered;
	}
}

const char *UIStateName(GlobalUIState state) {
	switch (state) {
	case UISTATE_MENU: return "menu";
	case UISTATE_PAUSEMENU: return "paused";
	case UISTATE_INGAME: return "ingame";
	case UISTATE_EXIT: return "exit";
	case UISTATE_EXCEPTION: return "exception";
	default: return "unknown";
	}
}

void UpdateIcon(const std::string &gamePath) {
	if (gamePath != g_lastGamePath) {
		g_lastGamePath = gamePath;
		g_iconInfo.reset();
		{
			std::lock_guard<std::mutex> guard(g_statusLock);
			g_iconData.clear();
			g_status.iconGeneration++;
		}
		if (!gamePath.empty() && g_gameInfoCache) {
			g_iconInfo = g_gameInfoCache->GetInfo(nullptr, Path(gamePath), GameInfoFlags::ICON);
		}
	}

	if (g_iconInfo && g_iconInfo->icon.dataLoaded) {
		std::string data;
		{
			std::lock_guard<std::mutex> guard(g_iconInfo->lock);
			data = g_iconInfo->icon.data;
		}
		g_iconInfo.reset();
		std::lock_guard<std::mutex> guard(g_statusLock);
		g_iconData = std::move(data);
		g_status.iconGeneration++;
	}
}

void UpdateStatus(double now) {
	const GlobalUIState uiState = GetUIState();
	const bool running = PSP_IsInited() && (uiState == UISTATE_INGAME || uiState == UISTATE_PAUSEMENU);

	std::string gamePath = running ? PSP_CoreParameter().fileToStart.ToString() : std::string();
	UpdateIcon(gamePath);

	Status s;
	s.state = UIStateName(uiState);
	s.language = g_Config.sLanguageIni;
	s.stepping = Core_IsStepping();
	s.path = gamePath;
	if (running) {
		s.gameId = g_paramSFO.GetDiscID();
		s.discVersion = g_paramSFO.GetValueString("DISC_VERSION");
		s.title = g_paramSFO.GetValueString("TITLE");
		__DisplayGetFPS(&s.vps, &s.fps, &s.actualFps);
		s.fastForward = PSP_CoreParameter().fastForward;
		s.networking = g_Config.bEnableWlan;
		s.utilityDialog = __UtilityDialogActive();
		s.fpsLimit = (int)PSP_CoreParameter().fpsLimit;
	}
	s.slot = g_Config.iCurrentStateSlot;
	s.slotCount = g_Config.iSaveStateSlotCount;
	s.frame = ++g_frameCounter;
	s.epoch = g_watchEpoch.load();
	s.discGeneration = g_discGeneration.load();

	bool rescan = false;
	for (auto it = g_rescanTimes.begin(); it != g_rescanTimes.end();) {
		if (now >= *it) {
			rescan = true;
			it = g_rescanTimes.erase(it);
		} else {
			++it;
		}
	}

	// Done outside the lock, Rescan does file I/O (the UI thread reads the status).
	const bool refreshSlot = running && (rescan || s.slot != g_lastSlotChecked || now - g_lastSlotCheck > SLOT_INFO_INTERVAL);
	if (refreshSlot) {
		std::string prefix = SaveState::GetGamePrefix(g_paramSFO);
		if (rescan) {
			SaveState::Rescan(prefix);
		}
		g_slotUsed = SaveState::HasSaveInSlot(prefix, s.slot);
		g_slotDate = g_slotUsed ? SaveState::GetSlotDateAsString(prefix, s.slot) : std::string();
		g_lastSlotChecked = s.slot;
		g_lastSlotCheck = now;
	} else if (!running) {
		g_slotUsed = false;
		g_slotDate.clear();
		g_lastSlotChecked = -1;
	}
	s.slotUsed = g_slotUsed;
	s.slotDate = g_slotDate;

	std::lock_guard<std::mutex> guard(g_statusLock);
	s.iconGeneration = g_status.iconGeneration;
	g_status = std::move(s);
}

// Sampled once per host frame, so a press shorter than a frame can be missed. Games poll at most
// once per frame too, so that's rarely a press the game saw.
void UpdateButtonPresses(double now, bool running) {
	const uint32_t buttons = running ? __CtrlPeekButtons() : 0;
	const uint32_t pressed = buttons & ~g_prevButtons;
	g_prevButtons = buttons;
	if (!pressed) {
		return;
	}
	std::lock_guard<std::mutex> guard(g_pressLock);
	if (g_presses.size() >= MAX_BUTTON_PRESSES) {
		g_presses.erase(g_presses.begin());
	}
	g_presses.push_back(ButtonPress{ pressed, (int32_t)(now * 1000.0) });
}

void ProcessFileRequest(bool running) {
	FileRequest req;
	{
		std::lock_guard<std::mutex> guard(g_fileLock);
		auto it = std::find_if(g_fileRequests.begin(), g_fileRequests.end(), [](const FileRequest &r) { return !r.done; });
		if (it == g_fileRequests.end()) {
			return;
		}
		req.id = it->id;
		req.path = it->path;
		req.offset = it->offset;
		req.size = it->size;
	}

	std::vector<uint8_t> data;
	bool ok = false;
	if (running) {
		int handle = pspFileSystem.OpenFile(req.path, FILEACCESS_READ);
		if (handle >= 0) {
			data.resize(req.size);
			pspFileSystem.SeekFile(handle, (s32)req.offset, FILEMOVE_BEGIN);
			size_t got = pspFileSystem.ReadFile(handle, data.data(), req.size);
			pspFileSystem.CloseFile(handle);
			data.resize(got);
			ok = true;
		} else {
			WARN_LOG(Log::System, "Duo: can't open game file %s", req.path.c_str());
		}
	}

	std::lock_guard<std::mutex> guard(g_fileLock);
	for (FileRequest &r : g_fileRequests) {
		if (r.id == req.id) {
			r.done = true;
			r.ok = ok;
			r.data = std::move(data);
			break;
		}
	}
}

uint32_t FindPattern(const FindRequest &req) {
	uint32_t span = 0;
	for (uint32_t off : req.offsets) {
		span = std::max(span, off + 4);
	}
	if (req.end <= req.start || req.end - req.start < span || !Memory::IsValidRange(req.start, req.end - req.start)) {
		return 0;
	}
	const u8 *base = Memory::GetPointerUnchecked(req.start);
	const uint32_t last = req.end - req.start - span;
	const uint32_t firstOff = req.offsets[0];
	const uint32_t firstVal = req.values[0];
	for (uint32_t pos = 0; pos <= last; pos += 4) {
		uint32_t v;
		memcpy(&v, base + pos + firstOff, 4);
		if (v != firstVal) {
			continue;
		}
		bool match = true;
		for (size_t i = 1; i < req.offsets.size() && match; i++) {
			memcpy(&v, base + pos + req.offsets[i], 4);
			match = v == req.values[i];
		}
		if (match) {
			return req.start + pos;
		}
	}
	return 0;
}

void ProcessFindRequest(bool running) {
	if (!running) {
		return;
	}
	std::lock_guard<std::mutex> guard(g_findLock);
	for (FindRequest &r : g_findRequests) {
		if (!r.done) {
			r.result = FindPattern(r);
			r.done = true;
			return;
		}
	}
}

void UpdateWatches(bool running) {
	std::lock_guard<std::mutex> guard(g_watchLock);
	std::string_view module;
	uint32_t moduleBase = 0;
	uint32_t moduleSize = 0;
	bool moduleLoaded = false;
	for (Watch &w : g_watches) {
		const bool wasValid = w.valid;
		w.valid = false;
		if (!running) {
			continue;
		}
		uint32_t address = w.address;
		if (!w.module.empty()) {
			if (module != w.module) {
				module = w.module;
				moduleLoaded = KernelGetModuleMemoryRange(module, &moduleBase, &moduleSize);
				if (moduleLoaded && !wasValid) {
					INFO_LOG(Log::System, "Duo: watch %s base=%08x size=%08x epoch=%u",
						w.module.c_str(), moduleBase, moduleSize, g_watchEpoch.load());
				}
			}
			if (!moduleLoaded) {
				continue;
			}
			if (w.indexOffset >= 0) {
				if (!ResolveModuleRange(w.module, w.address, w.indexOffset, w.indexScale, w.size, &address)) {
					continue;
				}
			} else if (w.address > moduleSize || w.size > moduleSize - w.address
					|| w.address > UINT32_MAX - moduleBase) {
				continue;
			} else {
				address = moduleBase + w.address;
			}
		}
		w.valid = Memory::IsValidRange(address, w.size);
		if (w.valid) {
			memcpy(w.data.data(), Memory::GetPointerUnchecked(address), w.size);
		}
	}
}

void ProcessMemoryRequest(bool running) {
	std::lock_guard<std::mutex> guard(g_memoryLock);
	auto it = std::find_if(g_memoryRequests.begin(), g_memoryRequests.end(), [](const MemoryRequest &r) { return !r.done; });
	if (it == g_memoryRequests.end()) {
		return;
	}
	MemoryRequest &r = *it;
	r.done = true;
	uint32_t address = 0;
	if (r.epoch != g_watchEpoch.load()) {
		r.status = MemoryStatus::STALE;
	} else if (!running || !ResolveModuleRange(r.module, r.offset, r.indexOffset, r.indexScale, r.size, &address)) {
		r.status = MemoryStatus::UNAVAILABLE;
	} else if (r.patch && __UtilityDialogActive()) {
		r.status = MemoryStatus::UNAVAILABLE;
		INFO_LOG(Log::System, "Duo: patch of %s+%08x refused, a utility dialog is active", r.module.c_str(), r.offset);
	} else if (!r.patch) {
		r.data.resize(r.size);
		memcpy(r.data.data(), Memory::GetPointerUnchecked(address), r.size);
		r.status = MemoryStatus::OK;
	} else {
		u8 *target = Memory::GetPointerWriteUnchecked(address);
		if (memcmp(target, r.expected.data(), r.size) != 0) {
			r.status = MemoryStatus::MISMATCH;
		} else {
			uint32_t changed = 0;
			for (uint32_t i = 0; i < r.size; i++) {
				if (target[i] != r.replacement[i]) {
					target[i] = r.replacement[i];
					changed++;
				}
			}
			r.status = MemoryStatus::OK;
			INFO_LOG(Log::System, "Duo: patched %s+%08x (index %d) at %08x, %u of %u bytes changed, epoch %u",
				r.module.c_str(), r.offset, r.indexOffset, address, changed, r.size, r.epoch);
		}
	}
	r.expected.clear();
	r.replacement.clear();
}

// Resolves one site of a patch set; false if the module range or the pointed-to data is not there.
bool ResolvePatchSite(const CodePatchSet &set, size_t i, uint32_t base, uint32_t size, uint32_t *address) {
	if (set.pointers[i] < 0) {
		*address = base + set.offsets[i];
		return (uint64_t)set.offsets[i] + 4 <= size && Memory::IsValidRange(*address, 4);
	}
	const uint32_t at = base + (uint32_t)set.pointers[i];
	if ((uint64_t)(uint32_t)set.pointers[i] + 4 > size || !Memory::IsValidRange(at, 4)) {
		return false;
	}
	uint32_t pointer;
	memcpy(&pointer, Memory::GetPointerUnchecked(at), 4);
	// Only user memory, never the kernel or VRAM.
	if (pointer < 0x08800000 || pointer >= 0x0A000000) {
		return false;
	}
	uint32_t offset = 0;
	const bool resolved = DuoResolveDataOffset((uint32_t)set.offsets[i], [pointer](uint32_t header, uint32_t *word) {
		const uint32_t from = pointer + header;
		if (from < pointer || (uint64_t)from + 4 > 0x0A000000 || !Memory::IsValidRange(from, 4)) {
			return false;
		}
		*word = Memory::ReadUnchecked_U32(from);
		return true;
	}, &offset);
	const uint64_t target = (uint64_t)pointer + offset;
	if (!resolved || target + 4 > 0x0A000000 || (target & 3)) {
		return false;
	}
	*address = (uint32_t)target;
	return Memory::IsValidRange(*address, 4);
}

// While any thread (running or waiting) has its PC inside a run of the set's code sites (DuoPatch.h),
// the set is not written this frame. A thread that waits inside a function, e.g. for vblank, returns
// behind the call; sets that replace code around such a call keep the call and what follows
// unchanged (TagForce3Profile.SPEED_*).
bool ThreadInsideCodeRuns(const CodePatchSet &set, const std::vector<uint32_t> &addresses) {
	std::vector<uint32_t> code;
	for (size_t i = 0; i < addresses.size(); i++) {
		if (set.pointers[i] < 0) {
			code.push_back(addresses[i]);
		}
	}
	if (code.empty()) {
		return false;
	}
	const auto runs = DuoCodeRuns(std::move(code));
	for (const DebugThreadInfo &thread : GetThreadsInfo()) {
		if (DuoPcInRuns(thread.curPC, runs)) {
			return true;
		}
	}
	return false;
}

void UpdateCodePatchSet(int index, bool running) {
	{
		std::lock_guard<std::mutex> guard(g_patchLock);
		if (g_patchSetChanged[index]) {
			g_patchSetChanged[index] = false;
			g_patchActive[index] = g_patchSets[index];
			g_patchBase[index] = 0;
		}
	}
	const CodePatchSet &set = g_patchActive[index];
	uint32_t base = 0, size = 0;
	if (set.module.empty() || !running || !KernelGetModuleMemoryRange(set.module, &base, &size)) {
		g_patchBase[index] = 0;
		g_patchState[index] = 0;
		return;
	}
	const bool reloaded = base != g_patchBase[index];
	g_patchBase[index] = base;
	uint32_t guardBase = 0, guardSize = 0;
	const bool wanted = set.enabled && (set.guard.empty() || KernelGetModuleMemoryRange(set.guard, &guardBase, &guardSize));
	const size_t count = set.offsets.size();
	std::vector<uint32_t> addresses(count), current(count);
	for (size_t i = 0; i < count; i++) {
		if (!ResolvePatchSite(set, i, base, size, &addresses[i])) {
			g_patchState[index] = 0;
			return;
		}
		// Code: the JIT keeps the original of a compiled block's first instruction aside; this reads it.
		current[i] = set.pointers[i] < 0 ? Memory::Read_Instruction(addresses[i]).encoding : Memory::ReadUnchecked_U32(addresses[i]);
	}
	size_t bad = 0;
	const DuoPatchPlan plan = DuoPlanPatches(current.data(), set.originals.data(), set.replacements.data(), count,
		wanted, &bad, set.alternates.data(), set.alternates.size() / 2);
	if (plan == DuoPatchPlan::MISMATCH) {
		if (reloaded || g_patchState[index] != 3) {
			WARN_LOG(Log::System, "Duo: patch set %d, %s site %d at %08x holds %08x, expected %08x or %08x; left alone",
				index, set.module.c_str(), (int)bad, addresses[bad], current[bad], set.originals[bad], set.replacements[bad]);
		}
		g_patchState[index] = 3;
		return;
	}
	if (plan == DuoPatchPlan::WRITE && ThreadInsideCodeRuns(set, addresses)) {
		if (++g_patchDeferred[index] == 600) {
			WARN_LOG(Log::System, "Duo: patch set %d for %s waits for 600 frames for a thread to leave the patched code",
				index, set.module.c_str());
		}
		return;
	}
	g_patchDeferred[index] = 0;
	if (plan == DuoPatchPlan::WRITE) {
		int written = 0;
		for (size_t i = 0; i < count; i++) {
			const uint32_t want = wanted ? set.replacements[i] : set.originals[i];
			if (current[i] != want) {
				Memory::WriteUnchecked_U32(want, addresses[i]);  // Range checked by ResolvePatchSite.
				if (set.pointers[i] < 0) {
					// Drops compiled blocks with the old instruction before the CPU runs again,
					// including the block of a branch whose delay slot this is (DuoPatch.h).
					uint32_t start, length;
					DuoInvalidationRange(addresses[i], &start, &length);
					currentMIPS->InvalidateICacheRangeDeferred(start, length);
				}
				written++;
			}
		}
		INFO_LOG(Log::System, "Duo: patch set %d for %s %s at %08x, %d of %d sites", index, set.module.c_str(),
			wanted ? "applied" : "removed", base, written, (int)count);
	}
	g_patchState[index] = wanted ? 2 : 1;
}

void UpdateCodePatches(bool running) {
	for (int i = 0; i < MAX_PATCH_SETS; i++) {
		UpdateCodePatchSet(i, running);
	}
}

void ResetCropHistory() {
	g_cropState.Reset();
	if (g_cropShown) {
		SetDisplaySourceCrop(0, 0, 0, 0);
		g_cropShown = false;
	}
}

void UpdateCrop(bool running) {
	CropRule rule;
	{
		std::lock_guard<std::mutex> guard(g_cropLock);
		if (g_cropRuleChanged) {
			g_cropRuleChanged = false;
			ResetCropHistory();
		}
		rule = g_cropRule;
	}
	if (rule.module.empty()) {
		return;
	}
	bool show = false;
	uint32_t address = 0;
	if (running && ResolveModuleRange(rule.module, rule.offset, -1, 0, 4, &address)) {
		uint32_t word;
		memcpy(&word, Memory::GetPointerUnchecked(address), 4);
		show = (word & rule.mask) == rule.value;
	}
	const bool crop = g_cropState.Next(show, rule.nearAge, rule.farAge);
	if (crop != g_cropShown) {
		g_cropShown = crop;
		if (crop) {
			SetDisplaySourceCrop(rule.x, rule.y, rule.w, rule.h);
		} else {
			SetDisplaySourceCrop(0, 0, 0, 0);
		}
	}
}

void InvalidateObservations(CoreLifecycle stage) {
	if (stage == CoreLifecycle::STATE_LOADED) {
		// The loaded memory may hold code from the other mode; bring it to the wanted mode before
		// the first frame of the loaded state runs, so not even one frame shows the other layout.
		if (g_active) {
			UpdateCodePatches(true);
		}
		return;
	}
	if (stage != CoreLifecycle::STOPPING && stage != CoreLifecycle::STARTING && stage != CoreLifecycle::STATE_LOADING
			&& stage != CoreLifecycle::DISC_BOOTING && stage != CoreLifecycle::DISC_REPLACED) {
		return;
	}
	// A crop belongs to what a mod saw in the old state; the mod sets it again if it still applies.
	// A crop rule restarts its history: the restored or rebooted game decides again.
	SetDisplaySourceCrop(0, 0, 0, 0);
	{
		std::lock_guard<std::mutex> cropGuard(g_cropLock);
		g_cropRuleChanged = true;
	}
	File::FileInfo bootInfo;
	Path bootPath;
	if (stage == CoreLifecycle::STARTING) {
		bootPath = PSP_CoreParameter().fileToStart;
		if (bootPath.Type() == PathType::NATIVE || bootPath.Type() == PathType::CONTENT_URI) {
			File::GetFileInfo(bootPath, &bootInfo);
		}
	}
	std::lock_guard<std::mutex> guard(g_watchLock);
	if (stage == CoreLifecycle::DISC_BOOTING) {
		++g_discGeneration;
		g_discReplaced = false;
		g_bootPath = Path();
	} else if (stage == CoreLifecycle::DISC_REPLACED) {
		++g_discGeneration;
		g_discReplaced = true;
	} else if (stage == CoreLifecycle::STARTING) {
		// An explicit restart normally reuses the disc. Also detect a file replaced
		// at the same path when the local filesystem or URI provider reports the change.
		const bool fileChanged = !g_bootPath.empty()
			&& (g_bootPath != bootPath || bootInfo.exists != g_bootInfo.exists
				|| bootInfo.size != g_bootInfo.size || bootInfo.mtime != g_bootInfo.mtime
				|| bootInfo.mtimeUs != g_bootInfo.mtimeUs || bootInfo.ctime != g_bootInfo.ctime
				|| bootInfo.ctimeUs != g_bootInfo.ctimeUs);
		if (g_discReplaced || fileChanged) ++g_discGeneration;
		g_discReplaced = false;
		g_bootPath = std::move(bootPath);
		g_bootInfo = std::move(bootInfo);
	}
	++g_watchEpoch;
	for (Watch &watch : g_watches) {
		watch.valid = false;
	}
}

}  // namespace

void DuoBridge_Init() {
	static std::once_flag initialized;
	std::call_once(initialized, [] { Core_ListenLifecycle(&InvalidateObservations); });
}

void DuoBridge_OnFrame() {
	if (!g_active) {
		// A set turned off by nativeSetActive(false) still restores the original code.
		UpdateCodePatches(PSP_IsInited() && (GetUIState() == UISTATE_INGAME || GetUIState() == UISTATE_PAUSEMENU));
		if (g_heldButtons || !g_heldVirtKeys.empty() || g_analogHeld[0] || g_analogHeld[1]) {
			ReleaseEverything();
		}
		g_releaseAllRequested = false;
		std::lock_guard<std::mutex> guard(g_commandLock);
		g_commands.clear();
		return;
	}

	const double now = time_now_d();
	const GlobalUIState uiState = GetUIState();
	const bool inGame = PSP_IsInited() && uiState == UISTATE_INGAME;
	const bool running = PSP_IsInited() && (uiState == UISTATE_INGAME || uiState == UISTATE_PAUSEMENU);

	ProcessCommands(now);
	ApplyAnalog(inGame);
	UpdateWatches(running);
	UpdateCodePatches(running);
	UpdateCrop(running);
	UpdateStatus(now);
	UpdateButtonPresses(now, inGame);
	ProcessFileRequest(running);
	ProcessFindRequest(running);
	ProcessMemoryRequest(running);
}

extern "C" {

JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetActive(JNIEnv *, jclass, jboolean active) {
	INFO_LOG(Log::System, "Duo: second screen %s", active ? "active" : "inactive");
	g_active = active;
	if (!active) {
		{
			std::lock_guard<std::mutex> patchGuard(g_patchLock);
			for (int i = 0; i < MAX_PATCH_SETS; i++) {
				if (g_patchSets[i].enabled) {
					g_patchSets[i].enabled = false;
					g_patchSetChanged[i] = true;
				}
			}
		}
		std::lock_guard<std::mutex> guard(g_cropLock);
		g_cropRule = CropRule();
		g_cropRuleChanged = true;
		SetDisplaySourceCrop(0, 0, 0, 0);
	}
}

// Crop decided per frame on the emu thread: (x, y, w, h) while (u32[module + offset] & mask) == value
// was true in any of the samples nearAge..farAge frames ago. A null module removes the rule. Setting
// the same rule again keeps its history, so mods may send it with every status poll.
JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetDisplayCropRule(JNIEnv *env, jclass, jstring jmodule, jint offset, jint mask, jint value, jint x, jint y, jint w, jint h, jint nearAge, jint farAge) {
	CropRule rule;
	if (jmodule) {
		const char *name = env->GetStringUTFChars(jmodule, nullptr);
		if (!name) {
			return false;
		}
		rule.module = name;
		env->ReleaseStringUTFChars(jmodule, name);
		if (rule.module.empty() || rule.module.size() > 28 || offset < 0 || (offset & 3) || w <= 0 || h <= 0 || x < 0 || y < 0
				|| x + w > 480 || y + h > 272 || nearAge < 0 || farAge < nearAge || farAge > MAX_CROP_AGE) {
			return false;
		}
		rule.offset = (uint32_t)offset;
		rule.mask = (uint32_t)mask;
		rule.value = (uint32_t)value;
		rule.x = x;
		rule.y = y;
		rule.w = w;
		rule.h = h;
		rule.nearAge = nearAge;
		rule.farAge = farAge;
	}
	std::lock_guard<std::mutex> guard(g_cropLock);
	if (!(rule == g_cropRule)) {
		g_cropRule = rule;
		g_cropRuleChanged = true;
		if (rule.module.empty()) {
			SetDisplaySourceCrop(0, 0, 0, 0);
		}
	}
	return true;
}

// Patch set `set` (0..3) for a module: per site a pointer (-1: code at module + offset; else the
// module offset of a u32 pointer, the site is data at pointer + offset), the offset, the original
// and the replacement word (equal: only checked). enabled false keeps the set so the originals
// come back; a null module does the same for the current set (a mod that goes away never leaves
// patched memory behind). A guard module (may be null) limits the patch to the time that module is
// loaded; alternates (may be null) are pairs of site index and a further known word of that site.
// Setting the same set again changes nothing, so mods may send it with every status poll.
JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetCodePatches(JNIEnv *env, jclass, jint index, jstring jmodule, jintArray jpointers, jintArray joffsets, jintArray joriginals, jintArray jreplacements, jboolean enabled, jstring jguard, jintArray jalternates) {
	if (index < 0 || index >= MAX_PATCH_SETS) {
		return false;
	}
	if (!jmodule) {
		std::lock_guard<std::mutex> guard(g_patchLock);
		if (g_patchSets[index].enabled) {
			g_patchSets[index].enabled = false;
			g_patchSetChanged[index] = true;
		}
		return true;
	}
	CodePatchSet set;
	const char *name = env->GetStringUTFChars(jmodule, nullptr);
	if (!name) {
		return false;
	}
	set.module = name;
	env->ReleaseStringUTFChars(jmodule, name);
	if (jguard) {
		const char *guard = env->GetStringUTFChars(jguard, nullptr);
		if (!guard) {
			return false;
		}
		set.guard = guard;
		env->ReleaseStringUTFChars(jguard, guard);
		if (set.guard.empty() || set.guard.size() > 28) {
			return false;
		}
	}
	if (set.module.empty() || set.module.size() > 28 || !jpointers || !joffsets || !joriginals || !jreplacements) {
		return false;
	}
	const jsize count = env->GetArrayLength(joffsets);
	if (count <= 0 || (size_t)count > MAX_CODE_PATCHES || env->GetArrayLength(jpointers) != count
			|| env->GetArrayLength(joriginals) != count || env->GetArrayLength(jreplacements) != count) {
		return false;
	}
	std::vector<jint> pointers(count), offsets(count), originals(count), replacements(count);
	env->GetIntArrayRegion(jpointers, 0, count, pointers.data());
	env->GetIntArrayRegion(joffsets, 0, count, offsets.data());
	env->GetIntArrayRegion(joriginals, 0, count, originals.data());
	env->GetIntArrayRegion(jreplacements, 0, count, replacements.data());
	for (jsize i = 0; i < count; i++) {
		if (offsets[i] < 0 || (offsets[i] & 3) || pointers[i] < -1 || (pointers[i] >= 0 && (pointers[i] & 3))
				|| (pointers[i] < 0 && originals[i] == replacements[i])) {
			return false;
		}
		for (jsize j = 0; j < i; j++) {
			if (offsets[j] == offsets[i] && pointers[j] == pointers[i]) {
				return false;
			}
		}
		set.pointers.push_back(pointers[i]);
		set.offsets.push_back((uint32_t)offsets[i]);
		set.originals.push_back((uint32_t)originals[i]);
		set.replacements.push_back((uint32_t)replacements[i]);
	}
	if (jalternates) {
		const jsize pairs = env->GetArrayLength(jalternates);
		if ((pairs & 1) || (size_t)pairs > 2 * MAX_CODE_PATCHES * 4) {
			return false;
		}
		std::vector<jint> alternates(pairs);
		env->GetIntArrayRegion(jalternates, 0, pairs, alternates.data());
		for (jsize i = 0; i < pairs; i += 2) {
			if (alternates[i] < 0 || alternates[i] >= count) {
				return false;
			}
			set.alternates.push_back((uint32_t)alternates[i]);
			set.alternates.push_back((uint32_t)alternates[i + 1]);
		}
	}
	set.enabled = enabled;
	std::lock_guard<std::mutex> guard(g_patchLock);
	CodePatchSet &old = g_patchSets[index];
	if (set.module != old.module || set.guard != old.guard || set.pointers != old.pointers || set.offsets != old.offsets
			|| set.originals != old.originals || set.replacements != old.replacements || set.alternates != old.alternates
			|| set.enabled != old.enabled) {
		old = std::move(set);
		g_patchSetChanged[index] = true;
	}
	return true;
}

// Patch set `set`: 0 no set, module or data not loaded, 1 original, 2 patched, 3 unexpected (left alone).
JNIEXPORT jint JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetCodePatchState(JNIEnv *, jclass, jint index) {
	return index >= 0 && index < MAX_PATCH_SETS ? g_patchState[index].load() : 0;
}

// Main screen shows only (x, y, w, h) of the PSP image, unstretched. w <= 0 restores the whole image.
JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetDisplayCrop(JNIEnv *, jclass, jint x, jint y, jint w, jint h) {
	SetDisplaySourceCrop(x, y, w, h);
}

JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeButton(JNIEnv *, jclass, jint mask, jboolean down) {
	std::lock_guard<std::mutex> guard(g_commandLock);
	g_commands.push_back(Command{ CommandType::PSP_BUTTON, (uint32_t)mask, down != 0, time_now_d() });
}

JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeVirtKey(JNIEnv *, jclass, jint vkey, jboolean down) {
	if ((uint32_t)vkey < VIRTKEY_FIRST || (uint32_t)vkey >= VIRTKEY_LAST) {
		WARN_LOG(Log::System, "Duo: bad virtual key %08x", (uint32_t)vkey);
		return;
	}
	std::lock_guard<std::mutex> guard(g_commandLock);
	g_commands.push_back(Command{ CommandType::VIRT_KEY, (uint32_t)vkey, down != 0, time_now_d() });
}

JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeAnalog(JNIEnv *, jclass, jint stick, jfloat x, jfloat y) {
	if (stick < 0 || stick > 1) {
		return;
	}
	std::lock_guard<std::mutex> guard(g_analogLock);
	g_analog[stick][0] = std::max(-1.0f, std::min(1.0f, (float)x));
	g_analog[stick][1] = std::max(-1.0f, std::min(1.0f, (float)y));
	g_analogDirty[stick] = true;
}

JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeReleaseAll(JNIEnv *, jclass) {
	{
		std::lock_guard<std::mutex> guard(g_commandLock);
		g_commands.clear();
	}
	{
		std::lock_guard<std::mutex> guard(g_analogLock);
		g_analogDirty[0] = false;
		g_analogDirty[1] = false;
	}
	g_releaseAllRequested = true;
}

JNIEXPORT jstring JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetStatus(JNIEnv *env, jclass) {
	json::JsonWriter w;
	{
		std::lock_guard<std::mutex> guard(g_statusLock);
		const Status &s = g_status;
		w.begin();
		w.writeString("state", s.state);
		w.writeBool("stepping", s.stepping);
		w.writeString("language", s.language);
		w.writeString("gameId", s.gameId);
		w.writeString("discVersion", s.discVersion);
		w.writeString("title", s.title);
		w.writeString("path", s.path);
		w.writeFloat("vps", s.vps);
		w.writeFloat("fps", s.fps);
		w.writeFloat("actualFps", s.actualFps);
		w.writeBool("fastForward", s.fastForward);
		w.writeBool("networking", s.networking);
		w.writeBool("utilityDialog", s.utilityDialog);
		w.writeInt("fpsLimit", s.fpsLimit);
		w.writeInt("slot", s.slot);
		w.writeInt("slotCount", s.slotCount);
		w.writeBool("slotUsed", s.slotUsed);
		w.writeString("slotDate", s.slotDate);
		w.writeInt("iconGeneration", s.iconGeneration);
		w.writeUint("frame", s.frame);
		w.writeUint("epoch", s.epoch);
		w.writeUint("discGeneration", s.discGeneration);
		w.end();
	}
	return env->NewStringUTF(w.str().c_str());
}

JNIEXPORT jbyteArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetIcon(JNIEnv *env, jclass) {
	std::lock_guard<std::mutex> guard(g_statusLock);
	if (g_iconData.empty()) {
		return nullptr;
	}
	jbyteArray result = env->NewByteArray((jsize)g_iconData.size());
	env->SetByteArrayRegion(result, 0, (jsize)g_iconData.size(), (const jbyte *)g_iconData.data());
	return result;
}

JNIEXPORT jint JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeRequestGameFile(JNIEnv *env, jclass, jstring jpath, jint offset, jint size) {
	if (!jpath || offset < 0 || size <= 0 || (uint32_t)size > MAX_FILE_READ) {
		return 0;
	}
	const char *chars = env->GetStringUTFChars(jpath, nullptr);
	std::string path = chars;
	env->ReleaseStringUTFChars(jpath, chars);
	// Only the game's own read-only files.
	if (path.rfind("disc0:/", 0) != 0 && path.rfind("umd0:/", 0) != 0) {
		return 0;
	}
	std::lock_guard<std::mutex> guard(g_fileLock);
	if (g_fileRequests.size() >= 16) {
		return 0;
	}
	FileRequest req;
	req.id = g_nextFileId++;
	req.path = path;
	req.offset = (uint32_t)offset;
	req.size = (uint32_t)size;
	g_fileRequests.push_back(std::move(req));
	return g_fileRequests.back().id;
}

// Null while pending. When done, returns the data (empty if the read failed) and forgets the request.
JNIEXPORT jbyteArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativePollGameFile(JNIEnv *env, jclass, jint id) {
	std::vector<uint8_t> data;
	{
		std::lock_guard<std::mutex> guard(g_fileLock);
		auto it = std::find_if(g_fileRequests.begin(), g_fileRequests.end(), [id](const FileRequest &r) { return r.id == id; });
		if (it == g_fileRequests.end()) {
			return env->NewByteArray(0);
		}
		if (!it->done) {
			return nullptr;
		}
		data = std::move(it->data);
		g_fileRequests.erase(it);
	}
	jbyteArray result = env->NewByteArray((jsize)data.size());
	if (!data.empty()) {
		env->SetByteArrayRegion(result, 0, (jsize)data.size(), (const jbyte *)data.data());
	}
	return result;
}

JNIEXPORT void JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeCancelGameFiles(JNIEnv *, jclass) {
	{
		std::lock_guard<std::mutex> guard(g_fileLock);
		g_fileRequests.clear();
	}
	{
		std::lock_guard<std::mutex> guard(g_findLock);
		g_findRequests.clear();
	}
	std::lock_guard<std::mutex> guard(g_memoryLock);
	g_memoryRequests.clear();
}

JNIEXPORT jint JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeRequestFind(JNIEnv *env, jclass, jint start, jint end, jintArray joffsets, jintArray jvalues) {
	if (!joffsets || !jvalues) {
		return 0;
	}
	jsize n = env->GetArrayLength(joffsets);
	if (n == 0 || n != env->GetArrayLength(jvalues) || n > 1024) {
		return 0;
	}
	FindRequest req;
	req.start = (uint32_t)start;
	req.end = (uint32_t)end;
	req.offsets.resize(n);
	req.values.resize(n);
	env->GetIntArrayRegion(joffsets, 0, n, (jint *)req.offsets.data());
	env->GetIntArrayRegion(jvalues, 0, n, (jint *)req.values.data());
	for (uint32_t off : req.offsets) {
		if (off & 3 || off > 0x10000) {
			return 0;
		}
	}
	std::lock_guard<std::mutex> guard(g_findLock);
	if (g_findRequests.size() >= 16) {
		return 0;
	}
	req.id = g_nextFindId++;
	g_findRequests.push_back(std::move(req));
	return g_findRequests.back().id;
}

// -1 while pending, then the address of the first match (0 if none). The request is gone afterwards.
JNIEXPORT jlong JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativePollFind(JNIEnv *, jclass, jint id) {
	std::lock_guard<std::mutex> guard(g_findLock);
	auto it = std::find_if(g_findRequests.begin(), g_findRequests.end(), [id](const FindRequest &r) { return r.id == id; });
	if (it == g_findRequests.end()) {
		return 0;
	}
	if (!it->done) {
		return -1;
	}
	jlong result = it->result;
	g_findRequests.erase(it);
	return result;
}

JNIEXPORT jintArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetButtonPresses(JNIEnv *env, jclass) {
	std::vector<ButtonPress> presses;
	{
		std::lock_guard<std::mutex> guard(g_pressLock);
		presses.swap(g_presses);
	}
	if (presses.empty()) {
		return nullptr;
	}
	std::vector<jint> flat;
	flat.reserve(presses.size() * 2);
	for (const ButtonPress &p : presses) {
		flat.push_back((jint)p.buttons);
		flat.push_back((jint)p.timeMs);
	}
	jintArray result = env->NewIntArray((jsize)flat.size());
	env->SetIntArrayRegion(result, 0, (jsize)flat.size(), flat.data());
	return result;
}

static jboolean SetWatches(JNIEnv *env, jintArray jaddresses, jintArray jsizes, jobjectArray jmodules,
		jintArray jindexOffsets = nullptr, jintArray jindexScales = nullptr) {
	std::vector<Watch> watches;
	if (jaddresses && jsizes) {
		jsize count = env->GetArrayLength(jaddresses);
		if (count != env->GetArrayLength(jsizes) || count > MAX_WATCHES
				|| (jmodules && count != env->GetArrayLength(jmodules))
				|| (jindexOffsets && (!jmodules || !jindexScales || count != env->GetArrayLength(jindexOffsets)
					|| count != env->GetArrayLength(jindexScales)))) {
			return false;
		}
		std::vector<jint> addresses(count), sizes(count), indexOffsets(count, -1), indexScales(count, 0);
		env->GetIntArrayRegion(jaddresses, 0, count, addresses.data());
		env->GetIntArrayRegion(jsizes, 0, count, sizes.data());
		if (jindexOffsets) {
			env->GetIntArrayRegion(jindexOffsets, 0, count, indexOffsets.data());
			env->GetIntArrayRegion(jindexScales, 0, count, indexScales.data());
		}
		for (jsize i = 0; i < count; i++) {
			if (sizes[i] <= 0 || (uint32_t)sizes[i] > MAX_WATCH_BYTES) {
				return false;
			}
			Watch w;
			if (jmodules) {
				jstring module = (jstring)env->GetObjectArrayElement(jmodules, i);
				if (!module) {
					return false;
				}
				const char *name = env->GetStringUTFChars(module, nullptr);
				if (!name) {
					env->DeleteLocalRef(module);
					return false;
				}
				w.module = name;
				env->ReleaseStringUTFChars(module, name);
				env->DeleteLocalRef(module);
				if (w.module.empty() || w.module.size() > 28) {
					return false;
				}
			}
			w.address = (uint32_t)addresses[i];
			w.size = (uint32_t)sizes[i];
			if (indexOffsets[i] >= 0) {
				if (indexScales[i] <= 0 || indexScales[i] > 0x10000 || (indexOffsets[i] & 3)) {
					return false;
				}
				w.indexOffset = indexOffsets[i];
				w.indexScale = (uint32_t)indexScales[i];
			}
			w.data.resize(w.size);
			watches.push_back(std::move(w));
		}
	}
	std::lock_guard<std::mutex> guard(g_watchLock);
	g_watches = std::move(watches);
	return true;
}

JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetWatches(JNIEnv *env, jclass, jintArray jaddresses, jintArray jsizes) {
	return SetWatches(env, jaddresses, jsizes, nullptr);
}

JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetModuleWatches(JNIEnv *env, jclass, jobjectArray jmodules, jintArray joffsets, jintArray jsizes) {
	return jmodules && joffsets && jsizes && SetWatches(env, joffsets, jsizes, jmodules);
}

JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeSetIndexedModuleWatches(JNIEnv *env, jclass, jobjectArray jmodules, jintArray joffsets, jintArray jsizes, jintArray jindexOffsets, jintArray jindexScales) {
	return jmodules && joffsets && jsizes && jindexOffsets && jindexScales
		&& SetWatches(env, joffsets, jsizes, jmodules, jindexOffsets, jindexScales);
}

// Concatenates watches [first, first + count) of one frame, or null if any is unavailable.
JNIEXPORT jbyteArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetWatchRange(JNIEnv *env, jclass, jlong epoch, jint first, jint count) {
	std::lock_guard<std::mutex> guard(g_watchLock);
	if (first < 0 || count <= 0 || first > (jint)g_watches.size() || count > (jint)g_watches.size() - first
			|| epoch != g_watchEpoch.load()) {
		return nullptr;
	}
	jsize size = 0;
	for (jint i = first; i < first + count; i++) {
		if (!g_watches[i].valid) {
			return nullptr;
		}
		size += (jsize)g_watches[i].size;
	}
	jbyteArray result = env->NewByteArray(size);
	if (!result) {
		return nullptr;
	}
	jsize offset = 0;
	for (jint i = first; i < first + count; i++) {
		env->SetByteArrayRegion(result, offset, (jsize)g_watches[i].size, (const jbyte *)g_watches[i].data.data());
		offset += (jsize)g_watches[i].size;
	}
	return result;
}

static jint RequestMemory(JNIEnv *env, jstring jmodule, jint offset, jint indexOffset, jint indexScale, jint size,
		jlong epoch, jbyteArray jexpected, jbyteArray jreplacement) {
	if (!jmodule || offset < 0 || size <= 0 || (uint32_t)size > MAX_MEMORY_REQUEST || epoch < 0
			|| (indexOffset >= 0 && (indexScale <= 0 || indexScale > 0x10000 || (indexOffset & 3)))) {
		return 0;
	}
	const bool patch = jexpected != nullptr;
	if (patch && (!jreplacement || env->GetArrayLength(jexpected) != size || env->GetArrayLength(jreplacement) != size)) {
		return 0;
	}
	MemoryRequest req;
	const char *name = env->GetStringUTFChars(jmodule, nullptr);
	if (!name) {
		return 0;
	}
	req.module = name;
	env->ReleaseStringUTFChars(jmodule, name);
	if (req.module.empty() || req.module.size() > 28) {
		return 0;
	}
	req.epoch = (uint32_t)epoch;
	req.offset = (uint32_t)offset;
	req.indexOffset = indexOffset >= 0 ? indexOffset : -1;
	req.indexScale = indexOffset >= 0 ? (uint32_t)indexScale : 0;
	req.size = (uint32_t)size;
	req.patch = patch;
	if (patch) {
		req.expected.resize(size);
		req.replacement.resize(size);
		env->GetByteArrayRegion(jexpected, 0, size, (jbyte *)req.expected.data());
		env->GetByteArrayRegion(jreplacement, 0, size, (jbyte *)req.replacement.data());
	}
	std::lock_guard<std::mutex> guard(g_memoryLock);
	if (g_memoryRequests.size() >= 8) {
		return 0;
	}
	req.id = g_nextMemoryId++;
	g_memoryRequests.push_back(std::move(req));
	return g_memoryRequests.back().id;
}

JNIEXPORT jint JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeRequestMemoryRead(JNIEnv *env, jclass, jstring jmodule, jint offset, jint indexOffset, jint indexScale, jint size, jlong epoch) {
	return RequestMemory(env, jmodule, offset, indexOffset, indexScale, size, epoch, nullptr, nullptr);
}

JNIEXPORT jint JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeRequestMemoryPatch(JNIEnv *env, jclass, jstring jmodule, jint offset, jint indexOffset, jint indexScale, jlong epoch, jbyteArray jexpected, jbyteArray jreplacement) {
	if (!jexpected) {
		return 0;
	}
	return RequestMemory(env, jmodule, offset, indexOffset, indexScale, env->GetArrayLength(jexpected), epoch, jexpected, jreplacement);
}

// Null while pending. Then [status] for patches or [status, data...] for reads; the request is gone.
JNIEXPORT jbyteArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativePollMemory(JNIEnv *env, jclass, jint id) {
	MemoryRequest done;
	{
		std::lock_guard<std::mutex> guard(g_memoryLock);
		auto it = std::find_if(g_memoryRequests.begin(), g_memoryRequests.end(), [id](const MemoryRequest &r) { return r.id == id; });
		if (it == g_memoryRequests.end()) {
			done.status = MemoryStatus::UNAVAILABLE;
		} else if (!it->done) {
			return nullptr;
		} else {
			done = std::move(*it);
			g_memoryRequests.erase(it);
		}
	}
	const jsize size = 1 + (jsize)done.data.size();
	jbyteArray result = env->NewByteArray(size);
	if (!result) {
		return nullptr;
	}
	const jbyte status = (jbyte)done.status;
	env->SetByteArrayRegion(result, 0, 1, &status);
	if (!done.data.empty()) {
		env->SetByteArrayRegion(result, 1, (jsize)done.data.size(), (const jbyte *)done.data.data());
	}
	return result;
}

JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeIsWatchEpochCurrent(JNIEnv *, jclass, jlong epoch) {
	return epoch == g_watchEpoch.load();
}

JNIEXPORT jboolean JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeIsDiscGenerationCurrent(JNIEnv *, jclass, jlong generation) {
	return generation == g_discGeneration.load();
}

JNIEXPORT jbyteArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetWatchFrame(JNIEnv *env, jclass, jlong epoch) {
	std::lock_guard<std::mutex> guard(g_watchLock);
	if (g_watches.empty() || epoch != g_watchEpoch.load()) {
		return nullptr;
	}
	jsize size = 0;
	for (const Watch &watch : g_watches) {
		if (!watch.valid) {
			return nullptr;
		}
		size += (jsize)watch.size;
	}
	jbyteArray result = env->NewByteArray(size);
	if (!result) {
		return nullptr;
	}
	jsize offset = 0;
	for (const Watch &watch : g_watches) {
		env->SetByteArrayRegion(result, offset, (jsize)watch.size, (const jbyte *)watch.data.data());
		offset += (jsize)watch.size;
	}
	return result;
}

JNIEXPORT jbyteArray JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_nativeGetWatch(JNIEnv *env, jclass, jint index) {
	std::lock_guard<std::mutex> guard(g_watchLock);
	if (index < 0 || index >= (jint)g_watches.size() || !g_watches[index].valid) {
		return nullptr;
	}
	const Watch &w = g_watches[index];
	jbyteArray result = env->NewByteArray((jsize)w.size);
	env->SetByteArrayRegion(result, 0, (jsize)w.size, (const jbyte *)w.data.data());
	return result;
}

}  // extern "C"

#endif  // PPSSPP_PLATFORM(ANDROID)
