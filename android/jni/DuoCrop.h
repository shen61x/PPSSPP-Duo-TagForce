// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <cstdint>

// Frame-by-frame decision of a mod's main screen crop (see DuoBridge's crop rule). Free of PPSSPP
// and Android so the same code is replayed on recorded lab traces by tests/DuoCropTest.cpp.
struct DuoCropState {
	uint16_t history = 0;  // Bit i: the sample i frames ago said "show".
	int samples = 0;

	// Adds this frame's sample and returns whether the next picture is cropped: true while any sample
	// nearAge..farAge frames ago said "show". With fewer samples than farAge + 1 (right after a rule
	// change, a state load or a reset) every sample there is counts.
	bool Next(bool show, int nearAge, int farAge) {
		history = (uint16_t)((history << 1) | (show ? 1 : 0));
		if (samples < 16) {
			samples++;
		}
		const int far = std::min(farAge, samples - 1);
		const int nearest = samples - 1 < farAge ? 0 : nearAge;
		const uint16_t window = (uint16_t)(((1u << (far - nearest + 1)) - 1) << nearest);
		return (history & window) != 0;
	}

	void Reset() {
		history = 0;
		samples = 0;
	}
};
