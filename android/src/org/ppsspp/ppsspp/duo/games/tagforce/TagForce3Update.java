// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rules of the APK updater without Android: which GitHub release counts, how versions compare, which
 * addresses may be contacted, and what a downloaded APK must satisfy before Android is asked to install
 * it. TagForce3Updater applies them on the device; TagForce3UpdateTest checks every rule on the host.
 *
 * Only stable releases of the project's own repository are considered: /releases/latest, no drafts, no
 * pre-releases, tag tagforce-vX.Y.Z, assets TagForce-Duo-X.Y.Z-arm64.apk and its .sha256 file under
 * that tag's download path. An update must be newer (numerically), carry the same package name and the
 * same signing certificates as the installed app, a higher versionCode, the release's version, a
 * minSdk the device meets and arm64 libraries. The SHA-256 file only proves integrity; the
 * certificate check proves the origin.
 */
final class TagForce3Update {
	static final String REPOSITORY = "shen61x/PPSSPP-Duo-TagForce";
	static final String LATEST_URL = "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
	static final String DOWNLOAD_PREFIX = "https://github.com/" + REPOSITORY + "/releases/download/";
	static final String PACKAGE = "org.tagforceduo.android";
	static final String ABI = "arm64-v8a";
	/** github.com redirects release downloads to its asset hosts; nothing else is contacted. */
	static final Set<String> HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("api.github.com", "github.com",
		"release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")));
	static final long MAX_APK_BYTES = 200L * 1024 * 1024;
	static final int MAX_JSON_BYTES = 1024 * 1024, MAX_CHECKSUM_BYTES = 4096;
	/** Free space kept on top of the download and Android's copy of it during the installation. */
	static final long SPACE_RESERVE = 32L * 1024 * 1024;
	static final long CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;
	private static final Pattern TAG = Pattern.compile("tagforce-v(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})");
	private static final Pattern VERSION = Pattern.compile("(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})");
	private static final Pattern VERSION_NAME = Pattern.compile("(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})(?:\\s.*)?", Pattern.DOTALL);
	private static final Pattern HEX64 = Pattern.compile("[0-9a-fA-F]{64}");

	private TagForce3Update() {}

	/** Why something cannot go on; TagForce3Updater shows one text per problem. */
	enum Problem {
		NETWORK, TIMEOUT, TLS, RATE_LIMIT, HTTP, BAD_RELEASE, MISSING_FILES, UNSAFE_SOURCE, BAD_CHECKSUM_FILE,
		CHECKSUM, INCOMPLETE, NO_SPACE, CANCELLED, WRONG_PACKAGE, WRONG_SIGNATURE, VERSION_MISMATCH, NOT_NEWER,
		ANDROID_TOO_OLD, ABI, BROKEN_APK, IN_DUEL, SAVING, PERMISSION, INSTALL_FAILED, INSTALL_ABORTED
	}

	static final class UpdateException extends Exception {
		private static final long serialVersionUID = 1L;
		final Problem problem;
		/** RATE_LIMIT: when GitHub accepts requests again (ms since 1970), HTTP: the status code. */
		final long detail;

		UpdateException(Problem problem) { this(problem, 0, null); }

		UpdateException(Problem problem, long detail, Throwable cause) {
			super(problem + (detail != 0 ? " " + detail : ""), cause);
			this.problem = problem;
			this.detail = detail;
		}
	}

	/** Version X.Y.Z, compared number by number (0.10.0 is newer than 0.9.9). */
	static final class Version implements Comparable<Version> {
		final int major, minor, patch;

		Version(int major, int minor, int patch) {
			this.major = major;
			this.minor = minor;
			this.patch = patch;
		}

		/** "0.5.0", or null for anything else. */
		static Version parse(String text) { return of(text == null ? null : VERSION.matcher(text)); }

		/** "tagforce-v0.5.0", or null (other prefixes, suffixes such as -rc1, missing parts). */
		static Version fromTag(String tag) { return of(tag == null ? null : TAG.matcher(tag)); }

		/** The leading version of an APK's versionName ("0.5.0 (Duo 0.13.0 / … / e2122d545391)"). */
		static Version fromVersionName(String name) { return of(name == null ? null : VERSION_NAME.matcher(name)); }

		private static Version of(Matcher m) {
			if (m == null || !m.matches()) return null;
			return new Version(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
		}

		@Override public int compareTo(Version other) {
			int c = Integer.compare(major, other.major);
			if (c == 0) c = Integer.compare(minor, other.minor);
			return c != 0 ? c : Integer.compare(patch, other.patch);
		}

		@Override public boolean equals(Object o) { return o instanceof Version v && compareTo(v) == 0; }
		@Override public int hashCode() { return (major * 1000 + minor) * 1000 + patch; }
		@Override public String toString() { return major + "." + minor + "." + patch; }
	}

	static final class Asset {
		final String name, url;
		final long size;
		/** "sha256:<hex>" when GitHub lists it, else empty. */
		final String digest;

		Asset(String name, String url, long size, String digest) {
			this.name = name;
			this.url = url;
			this.size = size;
			this.digest = digest;
		}
	}

	static final class Release {
		final Version version;
		final String tag, notes;
		final Asset apk, checksum;

		Release(Version version, String tag, String notes, Asset apk, Asset checksum) {
			this.version = version;
			this.tag = tag;
			this.notes = notes;
			this.apk = apk;
			this.checksum = checksum;
		}

		static String apkName(Version version) { return "TagForce-Duo-" + version + "-arm64.apk"; }
	}

	/**
	 * The release from GitHub's /releases/latest answer, or null when it is a draft or pre-release (no
	 * stable update). Throws BAD_RELEASE for unreadable answers and tags other than tagforce-vX.Y.Z,
	 * MISSING_FILES when the APK or its checksum file is missing, UNSAFE_SOURCE for download addresses
	 * outside the tag's own download path.
	 */
	static Release parseLatest(String json) throws UpdateException {
		Object parsed;
		try {
			parsed = Json.parse(json);
		} catch (IllegalArgumentException e) {
			throw new UpdateException(Problem.BAD_RELEASE, 0, e);
		}
		if (!(parsed instanceof Map<?, ?> release)) throw new UpdateException(Problem.BAD_RELEASE);
		if (!Boolean.FALSE.equals(release.get("draft")) || !Boolean.FALSE.equals(release.get("prerelease"))) {
			if (release.get("draft") instanceof Boolean && release.get("prerelease") instanceof Boolean) return null;
			throw new UpdateException(Problem.BAD_RELEASE);
		}
		String tag = release.get("tag_name") instanceof String s ? s : null;
		Version version = Version.fromTag(tag);
		if (version == null) throw new UpdateException(Problem.BAD_RELEASE);
		String body = release.get("body") instanceof String s ? s : "";
		String apkName = Release.apkName(version);
		Asset apk = null, checksum = null;
		if (!(release.get("assets") instanceof List<?> assets)) throw new UpdateException(Problem.BAD_RELEASE);
		for (Object item : assets) {
			if (!(item instanceof Map<?, ?> asset) || !(asset.get("name") instanceof String name)) continue;
			if (!name.equals(apkName) && !name.equals(apkName + ".sha256")) continue;
			if ((name.equals(apkName) ? apk : checksum) != null) throw new UpdateException(Problem.BAD_RELEASE);
			if (asset.containsKey("state") && !"uploaded".equals(asset.get("state"))) continue;
			String url = asset.get("browser_download_url") instanceof String u ? u : "";
			if (!url.equals(DOWNLOAD_PREFIX + tag + "/" + name)) throw new UpdateException(Problem.UNSAFE_SOURCE);
			long size = asset.get("size") instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) ? n.longValue() : -1;
			String digest = asset.get("digest") instanceof String d ? d : "";
			if (!digest.isEmpty() && !(digest.startsWith("sha256:") && HEX64.matcher(digest.substring(7)).matches())) digest = "";
			Asset parsedAsset = new Asset(name, url, size, digest.toLowerCase(Locale.ROOT));
			if (name.equals(apkName)) {
				if (size <= 0 || size > MAX_APK_BYTES) throw new UpdateException(Problem.BAD_RELEASE);
				apk = parsedAsset;
			} else {
				if (size <= 0 || size > MAX_CHECKSUM_BYTES) throw new UpdateException(Problem.BAD_CHECKSUM_FILE);
				checksum = parsedAsset;
			}
		}
		if (apk == null || checksum == null) throw new UpdateException(Problem.MISSING_FILES);
		return new Release(version, tag, body, apk, checksum);
	}

	/**
	 * The SHA-256 (lower case) from a sha256sum line "<64 hex>  <file name>" for the APK. One line; a file
	 * name, when given, must be the APK's. Anything else is BAD_CHECKSUM_FILE.
	 */
	static String checksum(byte[] file, String apkName) throws UpdateException {
		if (file == null || file.length == 0 || file.length > MAX_CHECKSUM_BYTES) throw new UpdateException(Problem.BAD_CHECKSUM_FILE);
		String text = new String(file, StandardCharsets.UTF_8).replace("\r", "").trim();
		if (!text.isEmpty() && text.charAt(0) == (char)0xFEFF) text = text.substring(1).trim();
		if (text.isEmpty() || text.contains("\n")) throw new UpdateException(Problem.BAD_CHECKSUM_FILE);
		String[] parts = text.split("\\s+", 2);
		if (!HEX64.matcher(parts[0]).matches()) throw new UpdateException(Problem.BAD_CHECKSUM_FILE);
		if (parts.length == 2) {
			String name = parts[1].startsWith("*") ? parts[1].substring(1) : parts[1];
			if (!name.equals(apkName)) throw new UpdateException(Problem.BAD_CHECKSUM_FILE);
		}
		return parts[0].toLowerCase(Locale.ROOT);
	}

	/** The checksum file and GitHub's own asset digest (when listed) must name the same SHA-256. */
	static void checkDigest(Asset apk, String sha256) throws UpdateException {
		if (!apk.digest.isEmpty() && !apk.digest.equals("sha256:" + sha256)) throw new UpdateException(Problem.CHECKSUM);
	}

	/** HTTPS to one of the GitHub hosts on the default port, without user information. */
	static boolean allowed(String url) {
		try {
			URI uri = new URI(url);
			return "https".equals(uri.getScheme()) && uri.getRawUserInfo() == null && uri.getHost() != null
				&& HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT)) && (uri.getPort() == -1 || uri.getPort() == 443);
		} catch (URISyntaxException e) {
			return false;
		}
	}

	/** A redirect target, resolved against the current address; null when it is not allowed. */
	static String redirect(String from, String location) {
		if (location == null || location.isEmpty()) return null;
		try {
			String target = new URI(from).resolve(new URI(location)).toString();
			return allowed(target) ? target : null;
		} catch (URISyntaxException | IllegalArgumentException e) {
			return null;
		}
	}

	/** Facts Android reads from a downloaded APK (TagForce3Updater) or from the installed app. */
	static final class ApkFacts {
		final String packageName, versionName;
		final long versionCode;
		/** SHA-256 of each signing certificate (lower-case hex). */
		final Set<String> certificates;
		final int minSdk;
		/** ABIs the APK has native libraries for (lib/<abi>/*.so). */
		final Set<String> abis;

		ApkFacts(String packageName, long versionCode, String versionName, Set<String> certificates, int minSdk, Set<String> abis) {
			this.packageName = packageName;
			this.versionCode = versionCode;
			this.versionName = versionName;
			this.certificates = certificates;
			this.minSdk = minSdk;
			this.abis = abis;
		}
	}

	/**
	 * Null when the APK may be offered for installation over the installed app, else the first reason
	 * against it: package name, signing certificates (all equal, none missing), versionCode above the
	 * installed one, versionName of the release, minSdk, arm64 libraries on an arm64 device.
	 */
	static Problem verify(ApkFacts apk, Version release, ApkFacts installed, int sdk, Collection<String> deviceAbis) {
		if (apk == null || apk.packageName == null) return Problem.BROKEN_APK;
		if (!apk.packageName.equals(installed.packageName)) return Problem.WRONG_PACKAGE;
		if (apk.certificates.isEmpty() || installed.certificates.isEmpty() || !apk.certificates.equals(installed.certificates)) {
			return Problem.WRONG_SIGNATURE;
		}
		if (apk.versionCode <= installed.versionCode) return Problem.NOT_NEWER;
		Version version = Version.fromVersionName(apk.versionName);
		if (version == null || !version.equals(release)) return Problem.VERSION_MISMATCH;
		if (apk.minSdk > sdk) return Problem.ANDROID_TOO_OLD;
		if (!apk.abis.contains(ABI) || !deviceAbis.contains(ABI)) return Problem.ABI;
		return null;
	}

	/** Package names the updater accepts as the installed app: the release package, or a test build's. */
	static boolean packageAllowed(String packageName, boolean testBuild) {
		return PACKAGE.equals(packageName) || testBuild && (PACKAGE + ".updatetest").equals(packageName);
	}

	/** Automatic check: switched on, outside duels, at most once per CHECK_INTERVAL_MS (also after a clock change back). */
	static boolean autoCheckDue(boolean enabled, boolean inDuel, long now, long lastCheck) {
		return enabled && !inDuel && (lastCheck <= 0 || now - lastCheck >= CHECK_INTERVAL_MS || now < lastCheck);
	}

	/** The release is offered when it is newer than the installed version; equal or older (a downgrade) never. */
	static boolean offered(Release release, Version installed) {
		return release != null && installed != null && release.version.compareTo(installed) > 0;
	}

	/** Key-value storage of the updater's settings (SharedPreferences on the device, a file in the tests). */
	interface Store {
		boolean getBoolean(String key, boolean fallback);
		long getLong(String key, long fallback);
		String getString(String key, String fallback);
		void putBoolean(String key, boolean value);
		void putLong(String key, long value);
		void putString(String key, String value);
	}

	/**
	 * The updater's settings, kept across restarts: automatic check (off by default), time of the last
	 * check, the newer version found last (for the main menu) and the version set aside with "Not now".
	 */
	static final class Settings {
		static final String AUTO = "updateAuto", LAST_CHECK = "updateLastCheck", FOUND = "updateFound", DISMISSED = "updateDismissed";
		private final Store store;

		Settings(Store store) { this.store = store; }

		boolean auto() { return store.getBoolean(AUTO, false); }
		void setAuto(boolean on) { store.putBoolean(AUTO, on); }
		long lastCheck() { return store.getLong(LAST_CHECK, 0); }
		/** A check starts (manual or automatic): counts for the once-a-day rule even when it fails. */
		void checking(long now) { store.putLong(LAST_CHECK, now); }
		/** Result of a check: the newer version, or null when the installed one is current. */
		void found(Version newer) { store.putString(FOUND, newer != null ? newer.toString() : ""); }
		Version found() { return Version.parse(store.getString(FOUND, "")); }
		String dismissed() { return store.getString(DISMISSED, ""); }
		void dismiss(Version version) { store.putString(DISMISSED, version.toString()); }
		boolean autoDue(boolean inDuel, long now) { return autoCheckDue(auto(), inDuel, now, lastCheck()); }
		/** The version for the main menu notice, or null. */
		Version notice(Version installed) {
			Version found = found();
			return TagForce3Update.notice(found, installed, dismissed()) ? found : null;
		}
	}

	/** Whether the main menu mentions a found update: newer than installed and not set aside with "Not now". */
	static boolean notice(Version available, Version installed, String dismissed) {
		return available != null && installed != null && available.compareTo(installed) > 0
			&& !available.toString().equals(dismissed);
	}

	/** Installation needs a calm moment: no duel and no PSP utility dialog (the game is saving or loading). */
	static Problem installBlock(boolean inDuel, boolean utilityDialog) {
		return inDuel ? Problem.IN_DUEL : utilityDialog ? Problem.SAVING : null;
	}

	/** Bytes the download needs free: the APK, Android's copy during installation and a reserve. */
	static long spaceNeeded(long apkSize) { return apkSize * 2 + SPACE_RESERVE; }

	/**
	 * Files of the update folder to delete at start: partial downloads always, a complete APK when it is
	 * not newer than the installed app (installed or obsolete) or when its record is missing or does not
	 * match. kept is the APK name of the record (empty when there is none), keptCode its versionCode (or
	 * -1 when it could not be read).
	 */
	static List<String> cleanup(Collection<String> files, String kept, long keptCode, long installedCode) {
		List<String> remove = new ArrayList<>();
		boolean keep = !kept.isEmpty() && keptCode > installedCode;
		for (String name : files) {
			if (name.equals(RECORD)) {
				if (!keep) remove.add(name);
			} else if (!(keep && name.equals(kept))) {
				remove.add(name);
			}
		}
		return remove;
	}

	/** Name of the small record next to a downloaded APK (version, file name, SHA-256, size, notes). */
	static final String RECORD = "update.properties";

	/** Release notes as plain text for the lower screen: no HTML comments, headings, emphasis or table rules. */
	static String notes(String markdown) {
		if (markdown == null) return "";
		String text = markdown.replace("\r", "").replaceAll("(?s)<!--.*?-->", "");
		StringBuilder out = new StringBuilder();
		for (String line : text.split("\n", -1)) {
			String l = line.trim();
			if (l.matches("\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?")) continue;
			if (l.startsWith("|") && l.endsWith("|") && l.length() > 1) {
				String[] cells = l.substring(1, l.length() - 1).split("\\|");
				StringBuilder row = new StringBuilder();
				for (String cell : cells) {
					if (row.length() > 0) row.append(" · ");
					row.append(cell.trim());
				}
				l = row.toString();
			}
			l = l.replaceFirst("^#{1,6}\\s*", "").replaceFirst("^[-*]\\s+", "• ")
				.replace("**", "").replace("`", "").replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
			out.append(l).append('\n');
		}
		return out.toString().replaceAll("\n{3,}", "\n\n").trim();
	}

	/** Minimal JSON reader for GitHub's answers: objects, arrays, strings, numbers, true, false, null. */
	static final class Json {
		private final String s;
		private int i;

		private Json(String s) { this.s = s; }

		/** Objects become LinkedHashMaps, arrays Lists, numbers Doubles; anything malformed throws. */
		static Object parse(String text) {
			if (text == null) throw new IllegalArgumentException("no JSON");
			Json json = new Json(text);
			json.space();
			Object value = json.value(0);
			json.space();
			if (json.i != text.length()) throw new IllegalArgumentException("trailing data at " + json.i);
			return value;
		}

		private Object value(int depth) {
			if (depth > 32) throw new IllegalArgumentException("too deep");
			if (i >= s.length()) throw new IllegalArgumentException("end of JSON");
			char c = s.charAt(i);
			switch (c) {
				case '{': return object(depth);
				case '[': return array(depth);
				case '"': return string();
				case 't': return word("true", Boolean.TRUE);
				case 'f': return word("false", Boolean.FALSE);
				case 'n': return word("null", null);
				default: return number();
			}
		}

		private Map<String, Object> object(int depth) {
			Map<String, Object> map = new LinkedHashMap<>();
			i++;
			space();
			if (peek('}')) return map;
			while (true) {
				space();
				if (i >= s.length() || s.charAt(i) != '"') throw new IllegalArgumentException("key expected at " + i);
				String key = string();
				space();
				expect(':');
				space();
				map.put(key, value(depth + 1));
				space();
				if (peek('}')) return map;
				expect(',');
			}
		}

		private List<Object> array(int depth) {
			List<Object> list = new ArrayList<>();
			i++;
			space();
			if (peek(']')) return list;
			while (true) {
				space();
				list.add(value(depth + 1));
				space();
				if (peek(']')) return list;
				expect(',');
			}
		}

		private String string() {
			StringBuilder b = new StringBuilder();
			i++;
			while (true) {
				if (i >= s.length()) throw new IllegalArgumentException("open string");
				char c = s.charAt(i++);
				if (c == '"') return b.toString();
				if (c < 0x20) throw new IllegalArgumentException("control character in string");
				if (c != '\\') {
					b.append(c);
					continue;
				}
				if (i >= s.length()) throw new IllegalArgumentException("open escape");
				char e = s.charAt(i++);
				switch (e) {
					case '"', '\\', '/' -> b.append(e);
					case 'b' -> b.append('\b');
					case 'f' -> b.append('\f');
					case 'n' -> b.append('\n');
					case 'r' -> b.append('\r');
					case 't' -> b.append('\t');
					case 'u' -> {
						if (i + 4 > s.length()) throw new IllegalArgumentException("short \\u escape");
						try {
							b.append((char)Integer.parseInt(s.substring(i, i + 4), 16));
						} catch (NumberFormatException x) {
							throw new IllegalArgumentException("bad \\u escape", x);
						}
						i += 4;
					}
					default -> throw new IllegalArgumentException("bad escape \\" + e);
				}
			}
		}

		private Object word(String word, Object value) {
			if (!s.startsWith(word, i)) throw new IllegalArgumentException("unexpected text at " + i);
			i += word.length();
			return value;
		}

		private Double number() {
			int start = i;
			if (peekChar('-')) i++;
			while (i < s.length() && "0123456789.eE+-".indexOf(s.charAt(i)) >= 0) i++;
			String text = s.substring(start, i);
			if (!text.matches("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")) throw new IllegalArgumentException("bad number at " + start);
			return Double.valueOf(text);
		}

		private void space() {
			while (i < s.length() && " \t\r\n".indexOf(s.charAt(i)) >= 0) i++;
		}

		private boolean peek(char c) {
			if (i < s.length() && s.charAt(i) == c) {
				i++;
				return true;
			}
			return false;
		}

		private boolean peekChar(char c) { return i < s.length() && s.charAt(i) == c; }

		private void expect(char c) {
			if (!peek(c)) throw new IllegalArgumentException("'" + c + "' expected at " + i);
		}
	}
}
