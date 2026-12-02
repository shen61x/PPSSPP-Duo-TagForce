// Host test for the code patch decision (emulator/android/jni/DuoPatch.h).
#include <cstdio>
#include <cstdlib>
#include <vector>

#include "android/jni/DuoPatch.h"

static int checks = 0;

static void expect(bool ok, const char *what) {
	checks++;
	if (!ok) {
		std::fprintf(stderr, "FEHLER: %s\n", what);
		std::exit(1);
	}
}

int main() {
	const uint32_t orig[3] = {0x2405084A, 0x3C05439D, 0x8E450010};
	const uint32_t repl[3] = {0x24050800, 0x3C054370, 0x240500F0};
	size_t bad = 99;
	uint32_t mem[3] = {orig[0], orig[1], orig[2]};
	expect(DuoPlanPatches(mem, orig, repl, 3, true) == DuoPatchPlan::WRITE, "Original, an: schreiben");
	expect(DuoPlanPatches(mem, orig, repl, 3, false) == DuoPatchPlan::IN_PLACE, "Original, aus: nichts");
	uint32_t patched[3] = {repl[0], repl[1], repl[2]};
	expect(DuoPlanPatches(patched, orig, repl, 3, true) == DuoPatchPlan::IN_PLACE, "Gepatcht, an: nichts");
	expect(DuoPlanPatches(patched, orig, repl, 3, false) == DuoPatchPlan::WRITE, "Gepatcht, aus: zurückschreiben");
	// Save state from the other mode or a half-applied set: still one consistent decision.
	uint32_t mixed[3] = {repl[0], orig[1], repl[2]};
	expect(DuoPlanPatches(mixed, orig, repl, 3, true) == DuoPatchPlan::WRITE, "Gemischt, an: schreiben");
	expect(DuoPlanPatches(mixed, orig, repl, 3, false) == DuoPatchPlan::WRITE, "Gemischt, aus: schreiben");
	// Other code (other revision, a JIT emuhack would be resolved before): never touched.
	uint32_t other[3] = {orig[0], 0x68000123, orig[2]};
	expect(DuoPlanPatches(other, orig, repl, 3, true, &bad) == DuoPatchPlan::MISMATCH && bad == 1, "Fremder Code an Stelle 1");
	expect(DuoPlanPatches(other, orig, repl, 3, false) == DuoPatchPlan::MISMATCH, "Fremder Code, aus: nichts");
	expect(DuoPlanPatches(mem, orig, repl, 0, true) == DuoPatchPlan::IN_PLACE, "Leere Menge");
	// Variants (duel speed 2/3/4): site 1 differs per variant, the others are shared.
	const uint32_t speed2[3] = {repl[0], 0x24030002, repl[2]};
	const uint32_t speed4[3] = {repl[0], 0x24030004, repl[2]};
	const uint32_t alternates[6] = {1, 0x24030002, 1, 0x24030003, 1, 0x24030004};
	uint32_t atTwo[3] = {speed2[0], speed2[1], speed2[2]};
	expect(DuoPlanPatches(atTwo, orig, speed4, 3, true) == DuoPatchPlan::MISMATCH, "Andere Stufe ohne Liste: fremd");
	expect(DuoPlanPatches(atTwo, orig, speed4, 3, true, nullptr, alternates, 3) == DuoPatchPlan::WRITE, "2 nach 4: schreiben");
	expect(DuoPlanPatches(atTwo, orig, speed4, 3, false, nullptr, alternates, 3) == DuoPatchPlan::WRITE, "2 nach 1: Original zurück");
	expect(DuoPlanPatches(atTwo, orig, speed2, 3, true, nullptr, alternates, 3) == DuoPatchPlan::IN_PLACE, "2 bleibt 2");
	// An alternate belongs to its site only: the same word elsewhere is still other code.
	uint32_t wrongSite[3] = {0x24030002, speed2[1], speed2[2]};
	expect(DuoPlanPatches(wrongSite, orig, speed4, 3, true, &bad, alternates, 3) == DuoPatchPlan::MISMATCH && bad == 0,
		"Alternative an falscher Stelle");
	uint32_t foreign[3] = {speed2[0], 0x24030009, speed2[2]};
	expect(DuoPlanPatches(foreign, orig, speed4, 3, true, nullptr, alternates, 3) == DuoPatchPlan::MISMATCH, "Unbekannte Stufe");
	// Runs of code sites and thread PCs (speed set: 11 words 0x0882_2D3C..0x0882_2D64).
	std::vector<uint32_t> speed;
	for (uint32_t a = 0x08822D3C; a <= 0x08822D64; a += 4) speed.push_back(a);
	auto runs = DuoCodeRuns(speed);
	expect(runs.size() == 1 && runs[0].first == 0x08822D3C && runs[0].second == 0x08822D68, "Ein Abschnitt für 11 Wörter");
	expect(DuoPcInRuns(0x08822D40, runs) && DuoPcInRuns(0x08822D64, runs), "PC im Abschnitt");
	expect(!DuoPcInRuns(0x08822D7C, runs) && !DuoPcInRuns(0x08822D94, runs), "Rücksprung hinter den Wartestellen ist frei");
	expect(!DuoPcInRuns(0x08822D38, runs) && !DuoPcInRuns(0x08822D68, runs), "Grenzen exklusiv");
	// Isolated sites (16:9 set) stay separate runs; a pair 4 bytes apart and sites 28 bytes apart merge.
	runs = DuoCodeRuns({0x0985F42C, 0x0985F430, 0x09858EA4, 0x09858EC4, 0x09870000});
	expect(runs.size() == 3, "Getrennte und zusammengefasste Abschnitte");
	expect(DuoPcInRuns(0x09858EB0, runs), "Lücke bis 32 Byte gehört zum Abschnitt");
	expect(!DuoPcInRuns(0x09860000, runs), "Weit entfernt: frei");
	// JIT invalidation: PPSSPP keys a block by [start, start + 4 * originalSize) and destroys it when
	// blockStart < end && blockEnd > start; a block ending in a branch does not count its delay slot.
	auto hits = [](uint32_t blockStart, uint32_t blockEnd, uint32_t site) {
		uint32_t start, length;
		DuoInvalidationRange(site, &start, &length);
		return blockStart < start + length && blockEnd > start;
	};
	// 0.2.5 on the Thor: block 0x1ED38 (jal) + delay slot 0x1ED3C has the range [0x1ED38, 0x1ED3C).
	expect(!(0x08822D38 < 0x08822D3C + 4 && 0x08822D3C > 0x08822D3C), "Alte Invalidierung verfehlte den Sprungblock");
	expect(hits(0x08822D38, 0x08822D3C, 0x08822D3C), "Verzögerungsplatz: Block des Sprungs wird verworfen");
	expect(hits(0x08822D40, 0x08822D54, 0x08822D48), "Stelle im Block");
	expect(hits(0x08822D48, 0x08822D60, 0x08822D48), "Stelle am Blockanfang");
	expect(!hits(0x08822D70, 0x08822D7C, 0x08822D48), "Entfernter Block bleibt");
	// Section offsets (result banners): header word 10 holds the section, the site is section + 0x4C.
	uint32_t header[16] = {0x1A464845};
	header[10] = 0x3E0;  // duel_win10.ehf (German)
	auto read = [&header](uint32_t at, uint32_t *word) {
		if (at >= sizeof(header)) {
			return false;
		}
		*word = header[at / 4];
		return true;
	};
	uint32_t resolved = 0;
	expect(DuoResolveDataOffset(0x74, read, &resolved) && resolved == 0x74, "Fester Offset bleibt");
	expect(DuoResolveDataOffset(0x0B00004C, read, &resolved) && resolved == 0x42C, "Abschnitt aus Kopfwort 10");
	header[10] = 0x210;  // duel_draw10.ehf (English)
	expect(DuoResolveDataOffset(0x0B00004C, read, &resolved) && resolved == 0x25C, "Anderes Banner, andere Lage");
	header[10] = 0x200000;
	expect(!DuoResolveDataOffset(0x0B00004C, read, &resolved), "Unplausibler Abschnitt");
	header[10] = 0x3E2;
	expect(!DuoResolveDataOffset(0x0B00004C, read, &resolved), "Unausgerichteter Abschnitt");
	expect(!DuoResolveDataOffset(0x3F000000, read, &resolved), "Kopfwort außerhalb der Ressource");
	std::printf("%d Patch-Prüfungen bestanden\n", checks);
	return 0;
}
