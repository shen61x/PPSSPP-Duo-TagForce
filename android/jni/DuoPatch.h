// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <utility>
#include <vector>

// Decision of the code patch reconciler (DuoBridge.cpp), kept apart so it can be tested on a host.
// A set of sites is changed only as a whole and only while every site holds either its original or
// its replacement instruction; anything else means other code (another revision, a changed module).
// A set may also name further known words per site (`alternates`, pairs of site index and word):
// the replacements of the set's other variants, e.g. another speed. A site that holds one of them
// is switched like one that holds the other instruction, so changing variants, or loading a save
// state made with another variant, ends up in the wanted one.
enum class DuoPatchPlan {
	MISMATCH,  // At least one site holds no known instruction: leave everything alone.
	IN_PLACE,  // Every site already holds the wanted instruction.
	WRITE,     // Write the wanted instruction to the sites that still hold another known one.
};

inline bool DuoPatchKnownAlternate(const uint32_t *alternates, size_t alternateCount, size_t site, uint32_t word) {
	for (size_t i = 0; i + 1 < 2 * alternateCount; i += 2) {
		if (alternates[i] == site && alternates[i + 1] == word) {
			return true;
		}
	}
	return false;
}

inline DuoPatchPlan DuoPlanPatches(const uint32_t *current, const uint32_t *originals, const uint32_t *replacements,
		size_t count, bool enabled, size_t *mismatchIndex = nullptr, const uint32_t *alternates = nullptr,
		size_t alternateCount = 0) {
	size_t wrong = 0;
	for (size_t i = 0; i < count; i++) {
		if (current[i] == (enabled ? replacements[i] : originals[i])) {
			continue;
		}
		if (current[i] != (enabled ? originals[i] : replacements[i])
				&& !DuoPatchKnownAlternate(alternates, alternateCount, i, current[i])) {
			if (mismatchIndex) {
				*mismatchIndex = i;
			}
			return DuoPatchPlan::MISMATCH;
		}
		wrong++;
	}
	return wrong ? DuoPatchPlan::WRITE : DuoPatchPlan::IN_PLACE;
}

// Code sites close together (up to 32 bytes apart) form runs [start, end) that may hold one changed
// instruction sequence. While a thread's PC lies inside a run it would continue in the middle of the
// other version, so the reconciler does not write the set in that frame.
inline std::vector<std::pair<uint32_t, uint32_t>> DuoCodeRuns(std::vector<uint32_t> code) {
	std::sort(code.begin(), code.end());
	std::vector<std::pair<uint32_t, uint32_t>> runs;
	for (uint32_t a : code) {
		if (!runs.empty() && a <= runs.back().second + 32) {
			runs.back().second = std::max(runs.back().second, a + 4);
		} else {
			runs.emplace_back(a, a + 4);
		}
	}
	return runs;
}

inline bool DuoPcInRuns(uint32_t pc, const std::vector<std::pair<uint32_t, uint32_t>> &runs) {
	for (const auto &run : runs) {
		if (pc >= run.first && pc < run.second) {
			return true;
		}
	}
	return false;
}

// JIT range to invalidate after writing a code word. PPSSPP's JIT blocks end at their branch: the
// delay slot after it runs inside the branch's block but lies outside the block's recorded range
// (Arm64Jit: originalSize counts the branch, not its delay slot). Invalidating from the word before
// also drops that block, so a changed delay slot never keeps running in old compiled code.
inline void DuoInvalidationRange(uint32_t address, uint32_t *start, uint32_t *length) {
	*start = address - 4;
	*length = 8;
}

// Data sites behind a pointer usually sit at a fixed offset in the pointed-to resource. Where a
// resource's layout differs (per language or variant), bits 24..29 of the offset hold 1 + the index of
// a u32 in the resource's header; the site is then at resource + header[index] + (offset & 0xFFFFFF).
constexpr uint32_t DUO_SECTION_SHIFT = 24, DUO_SECTION_MASK = 0x3F, DUO_SECTION_RELATIVE = 0xFFFFFF;
constexpr uint32_t DUO_MAX_SECTION = 0x100000;  // A section offset beyond 1 MiB is not a header of ours.

// Returns false if the offset names a section but the header word is not a plausible section offset.
// readHeader(byteOffset, &word) reads a header word of the resource.
template <typename Read>
inline bool DuoResolveDataOffset(uint32_t offset, Read readHeader, uint32_t *resourceOffset) {
	const uint32_t index = (offset >> DUO_SECTION_SHIFT) & DUO_SECTION_MASK;
	if (index == 0) {
		*resourceOffset = offset;
		return true;
	}
	uint32_t section = 0;
	if (!readHeader((index - 1) * 4, &section) || section >= DUO_MAX_SECTION || (section & 3)) {
		return false;
	}
	*resourceOffset = section + (offset & DUO_SECTION_RELATIVE);
	return true;
}
