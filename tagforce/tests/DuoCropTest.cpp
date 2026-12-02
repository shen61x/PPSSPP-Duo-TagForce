// Host test for android/jni/DuoCrop.h: synthetic cases plus a replay of recorded lab traces
// (tools/tf3_trace.py CSV). Build: g++ -std=c++17 -I emulator tests/DuoCropTest.cpp
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

#include "android/jni/DuoCrop.h"

static int checks = 0;
static void check(bool ok, const char *name) {
	if (!ok) {
		std::fprintf(stderr, "FEHLER: %s\n", name);
		std::exit(1);
	}
	checks++;
}

int main(int argc, char **argv) {
	// The picture shows the flags of 6 frames earlier; the crop decided after frame k is used for
	// frame k + 1. Synthetic flag change at frame 20 (field appears at 26) and back at 60 (gone at 66).
	DuoCropState s;
	std::vector<bool> crop(100, false);
	for (int k = 0; k < 99; k++) {
		const bool flag = k >= 20 && k < 60;
		crop[k + 1] = s.Next(flag, 4, 6);
	}
	check(!crop[24] && crop[25] && crop[26], "Ausschnitt einen Frame vor dem Spielfeld");
	check(crop[65] && crop[66] && !crop[67], "Ausschnitt endet einen Frame nach dem Spielfeld");
	DuoCropState warm;
	check(warm.Next(true, 4, 6), "Nach Zustandsladen sofort aus dem ersten Messwert");
	warm.Reset();
	check(!warm.Next(false, 4, 6) && warm.Next(true, 4, 6), "Anlaufphase zählt alle vorhandenen Messwerte");

	int traces = 0;
	for (int a = 1; a < argc; a++) {
		std::ifstream in(argv[a]);
		std::string line;
		std::getline(in, line);
		std::vector<std::string> flags;
		std::vector<bool> field;
		while (std::getline(in, line)) {
			std::stringstream ss(line);
			std::string cell;
			std::vector<std::string> cells;
			while (std::getline(ss, cell, ',')) cells.push_back(cell);
			flags.push_back(cells.size() > 1 ? cells[1] : "");
			field.push_back(cells.size() > 7 && cells[7] == "True");
		}
		DuoCropState t;
		std::vector<bool> c(flags.size() + 1, false);
		for (size_t k = 0; k < flags.size(); k++) {
			const bool show = !flags[k].empty() && (std::strtoul(flags[k].c_str(), nullptr, 16) & 0x0F) == 0x07;
			c[k + 1] = t.Next(show, 4, 6);
		}
		int uncropped = 0;
		for (size_t k = 3; k < field.size(); k++) {
			if (field[k] && !c[k]) uncropped++;  // frames 0..2: the lab core restores RAM after them
		}
		std::printf("%s: %zu Frames, Spielfeld ohne Ausschnitt: %d\n", argv[a], field.size(), uncropped);
		check(uncropped == 0, argv[a]);
		traces++;
	}
	std::printf("%d Ausschnitt-Prüfungen bestanden (%d Laborspuren)\n", checks, traces);
	return 0;
}
