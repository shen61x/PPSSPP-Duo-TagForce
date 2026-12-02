// Compares two lab recordings (16-bit stereo WAV, 44.1 kHz) of the same scene at different duel
// speeds (tools/tf3_speed_lab.py --audio). Research tool, local recordings only.
//
//   tf3_audio_compare drift A.wav B.wav [window_s] [maxlag_ms]
//     Per window of A: the lag of B (within +-maxlag) with the highest normalized correlation and
//     that correlation. Music that keeps its tempo and pitch stays at lag 0 with correlation near 1
//     while both play the same thing; a faster or higher playback would drift and decorrelate.
//   tf3_audio_compare find A.wav start_s length_s B.wav
//     Searches the whole of B for the excerpt of A (e.g. a voice line or sound effect) and prints
//     the best offset and correlation: the same sound at the same pitch correlates highly.
//   tf3_audio_compare effects A.wav B.wav start_s length_s
//     For two recordings whose music is sample-aligned (drift shows lag 0): D = A - B holds only
//     what differs, i.e. A's sound effects and voices with plus sign and B's with minus sign. The
//     excerpt of D is searched in -D: a sound effect of A found again in B, at another time, with
//     high correlation is the same sound at the same pitch and speed.
//   tf3_audio_compare info A.wav
//     Length, level and samples per second.
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

static const int DOWN = 4;  // 44100 -> 11025 Hz mono for the correlations
static const double RATE = 44100.0 / DOWN;

struct Wav {
	std::vector<float> mono;  // downsampled
	size_t frames = 0;
	double rms = 0;
};

static bool readWav(const char *path, Wav &out) {
	FILE *f = std::fopen(path, "rb");
	if (!f) {
		std::fprintf(stderr, "Kann %s nicht öffnen\n", path);
		return false;
	}
	unsigned char header[44];
	if (std::fread(header, 1, 44, f) != 44 || std::memcmp(header, "RIFF", 4) || std::memcmp(header + 8, "WAVE", 4)) {
		std::fprintf(stderr, "%s ist kein WAV\n", path);
		std::fclose(f);
		return false;
	}
	uint16_t channels = header[22] | header[23] << 8;
	uint32_t rate = header[24] | header[25] << 8 | header[26] << 16 | (uint32_t)header[27] << 24;
	uint16_t bits = header[34] | header[35] << 8;
	if (channels != 2 || rate != 44100 || bits != 16) {
		std::fprintf(stderr, "%s: erwartet 44,1 kHz, 16 Bit, Stereo\n", path);
		std::fclose(f);
		return false;
	}
	std::vector<int16_t> pcm;
	int16_t buf[8192];
	size_t n;
	while ((n = std::fread(buf, 2, 8192, f)) > 0) {
		pcm.insert(pcm.end(), buf, buf + n);
	}
	std::fclose(f);
	out.frames = pcm.size() / 2;
	double sum = 0;
	for (size_t i = 0; i + 2 * DOWN <= pcm.size(); i += 2 * DOWN) {
		float s = 0;
		for (int k = 0; k < DOWN; k++) {
			s += pcm[i + 2 * k] + pcm[i + 2 * k + 1];
		}
		s /= 2 * DOWN * 32768.0f;
		out.mono.push_back(s);
		sum += s * s;
	}
	out.rms = out.mono.empty() ? 0 : std::sqrt(sum / out.mono.size());
	return true;
}

static double corr(const float *a, const float *b, size_t n) {
	double ab = 0, aa = 0, bb = 0;
	for (size_t i = 0; i < n; i++) {
		ab += (double)a[i] * b[i];
		aa += (double)a[i] * a[i];
		bb += (double)b[i] * b[i];
	}
	return aa > 0 && bb > 0 ? ab / std::sqrt(aa * bb) : 0;
}

int main(int argc, char **argv) {
	if (argc >= 3 && !std::strcmp(argv[1], "info")) {
		Wav a;
		if (!readWav(argv[2], a)) return 1;
		std::printf("%s: %.2f s, %zu Stereo-Samples, RMS %.4f\n", argv[2], a.frames / 44100.0, a.frames, a.rms);
		return 0;
	}
	if (argc >= 4 && !std::strcmp(argv[1], "drift")) {
		Wav a, b;
		if (!readWav(argv[2], a) || !readWav(argv[3], b)) return 1;
		double window = argc > 4 ? std::atof(argv[4]) : 1.0;
		int maxlag = (int)((argc > 5 ? std::atof(argv[5]) : 50.0) / 1000.0 * RATE);
		size_t w = (size_t)(window * RATE);
		size_t len = std::min(a.mono.size(), b.mono.size());
		std::vector<double> cs;
		int zeroLag = 0, windows = 0, silent = 0;
		for (size_t start = maxlag; start + w + maxlag <= len; start += w) {
			double energy = 0;
			for (size_t i = 0; i < w; i++) energy += a.mono[start + i] * a.mono[start + i];
			if (std::sqrt(energy / w) < 1e-3) {
				silent++;
				continue;
			}
			double best = -2;
			int bestLag = 0;
			for (int lag = -maxlag; lag <= maxlag; lag++) {
				double c = corr(&a.mono[start], &b.mono[start + lag], w);
				if (c > best) {
					best = c;
					bestLag = lag;
				}
			}
			windows++;
			if (std::abs(bestLag) <= 1) zeroLag++;
			cs.push_back(best);
			std::printf("t=%6.1f s  Versatz %+6.1f ms  Korrelation %.4f\n", start / RATE, bestLag * 1000.0 / RATE, best);
		}
		std::sort(cs.begin(), cs.end());
		if (cs.empty()) {
			std::printf("Keine hörbaren Fenster\n");
			return 1;
		}
		std::printf("Fenster %d (still %d): Versatz 0 in %d, Korrelation Median %.4f, Minimum %.4f\n", windows, silent,
			zeroLag, cs[cs.size() / 2], cs.front());
		return 0;
	}
	if (argc >= 6 && !std::strcmp(argv[1], "find")) {
		Wav a, b;
		if (!readWav(argv[2], a) || !readWav(argv[5], b)) return 1;
		size_t start = (size_t)(std::atof(argv[3]) * RATE), n = (size_t)(std::atof(argv[4]) * RATE);
		if (start + n > a.mono.size() || n > b.mono.size()) {
			std::fprintf(stderr, "Ausschnitt außerhalb der Aufnahme\n");
			return 1;
		}
		double best = -2;
		size_t at = 0;
		for (size_t off = 0; off + n <= b.mono.size(); off++) {
			double c = corr(&a.mono[start], &b.mono[off], n);
			if (c > best) {
				best = c;
				at = off;
			}
		}
		std::printf("Ausschnitt %.2f s + %.2f s: beste Stelle %.3f s, Korrelation %.4f\n", start / RATE, n / RATE, at / RATE, best);
		return 0;
	}
	if (argc >= 6 && !std::strcmp(argv[1], "effects")) {
		Wav a, b;
		if (!readWav(argv[2], a) || !readWav(argv[3], b)) return 1;
		size_t len = std::min(a.mono.size(), b.mono.size());
		std::vector<float> d(len), neg(len);
		for (size_t i = 0; i < len; i++) {
			d[i] = a.mono[i] - b.mono[i];
			neg[i] = -d[i];
		}
		size_t start = (size_t)(std::atof(argv[4]) * RATE), n = (size_t)(std::atof(argv[5]) * RATE);
		if (start + n > len) {
			std::fprintf(stderr, "Ausschnitt außerhalb der Aufnahme\n");
			return 1;
		}
		double energy = 0;
		for (size_t i = 0; i < n; i++) energy += d[start + i] * d[start + i];
		double best = -2;
		size_t at = 0;
		for (size_t off = 0; off + n <= len; off++) {
			if (off + n > start && off < start + n) continue;  // not the excerpt itself
			double c = corr(&d[start], &neg[off], n);
			if (c > best) {
				best = c;
				at = off;
			}
		}
		std::printf("Differenz %.2f s + %.2f s (RMS %.4f): in B bei %.3f s, Korrelation %.4f\n", start / RATE, n / RATE,
			std::sqrt(energy / n), at / RATE, best);
		return 0;
	}
	std::fprintf(stderr, "Aufruf: %s drift A.wav B.wav [Fenster_s] [Versatz_ms] | find A.wav Start_s Länge_s B.wav | info A.wav\n", argv[0]);
	return 2;
}
