// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLHandshakeException;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Download.Cancel;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Download.Response;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Download.Transport;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.ApkFacts;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Asset;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Problem;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Release;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.UpdateException;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Version;

/**
 * Host tests of the APK updater (TagForce3Update, TagForce3Download): versions, release selection,
 * checksum files, addresses and redirects, the APK checks, downloads over a fake transport (interrupted,
 * cancelled, too short or long, no space, rate limits, time-outs), the settings across a restart, the
 * automatic check, the main menu notice, the installation lock and the cleanup.
 *
 * Arguments (all optional): the folder with updater-release-0.4.0.json (GitHub's real answer for the
 * 0.4.0 release, default tests/), --apk FILE (a real release APK: its libraries must be arm64 only, a
 * truncated copy must count as damaged), --live FOLDER (lab test against github.com: latest release,
 * checksum file, the APK downloaded with the real HTTPS transport into FOLDER and checked).
 */
public final class TagForce3UpdateTest {
	private static int checks;
	private static final Version INSTALLED = new Version(0, 5, 0);
	private static final Set<String> KEY = Collections.singleton("e830639c52687806231566842bfff436f37f09580b0a7b651ee3570982e03ae3");
	private static final List<String> ARM64 = Arrays.asList("arm64-v8a");

	public static void main(String[] args) throws Exception {
		Path fixtures = Paths.get("tests");
		String apk = null, live = null, feed = null;
		for (int i = 0; i < args.length; i++) {
			if (args[i].equals("--apk")) apk = args[++i];
			else if (args[i].equals("--feed")) feed = args[++i];
			else if (args[i].equals("--live")) live = args[++i];
			else fixtures = Paths.get(args[i]);
		}
		Path work = Files.createTempDirectory("tf3-update");
		try {
			versions();
			release(fixtures);
			releases();
			json();
			checksums();
			addresses();
			apkChecks();
			downloads(work);
			settings(work);
			autoCheck();
			notices();
			installLock();
			cleanup();
			notes();
			if (apk != null) realApk(new File(apk), work);
			if (feed != null) feed(new File(feed));
			System.out.println(checks + " Updater-Prüfungen bestanden");
			if (live != null) live(new File(live));
		} finally {
			try (var files = Files.walk(work)) {
				files.sorted(Collections.reverseOrder()).forEach(p -> p.toFile().delete());
			}
		}
	}

	// --- Versions ---

	private static void versions() {
		check(Version.parse("0.5.0").equals(INSTALLED), "0.5.0 lesbar");
		check(Version.parse("0.10.0").compareTo(Version.parse("0.9.9")) > 0, "0.10.0 neuer als 0.9.9 (numerisch)");
		check(Version.parse("1.0.0").compareTo(Version.parse("0.99.99")) > 0, "1.0.0 neuer als 0.99.99");
		check(Version.parse("0.5.1").compareTo(INSTALLED) > 0 && Version.parse("0.4.9").compareTo(INSTALLED) < 0, "Patch und Minor");
		check(Version.parse("0.5.10").compareTo(Version.parse("0.5.9")) > 0, "0.5.10 neuer als 0.5.9");
		check(Version.fromTag("tagforce-v0.5.0").equals(INSTALLED), "Tag tagforce-v0.5.0");
		for (String bad : new String[] {null, "", "v0.5.0", "0.5.0", "tagforce-v0.5", "tagforce-v0.5.0-rc1", "tagforce-v0.5.0 ",
				"duo-v0.13.0", "tagforce-v0.5.0.1", "tagforce-v-1.0.0", "tagforce-v12345.0.0", "TAGFORCE-V0.5.0", "tagforce-v0.5.x"}) {
			check(Version.fromTag(bad) == null, "ungültiger Tag " + bad);
		}
		check(Version.fromVersionName("0.5.0 (Duo 0.13.0 / PPSSPP d5e4a819 / e2122d545391)").equals(INSTALLED), "versionName mit Build");
		check(Version.fromVersionName("0.5.1").equals(Version.parse("0.5.1")), "versionName ohne Build");
		check(Version.fromVersionName("0.5.0-test") == null && Version.fromVersionName(null) == null, "versionName ungültig");
		Release newer = release("0.5.1"), same = release("0.5.0"), older = release("0.4.0");
		check(TagForce3Update.offered(newer, INSTALLED), "Update erkannt (0.5.1 über 0.5.0)");
		check(!TagForce3Update.offered(same, INSTALLED), "bereits aktuell (gleiche Version)");
		check(!TagForce3Update.offered(older, INSTALLED), "kein Downgrade (0.4.0 unter 0.5.0)");
		check(!TagForce3Update.offered(null, INSTALLED) && !TagForce3Update.offered(newer, null), "ohne Release/Version kein Angebot");
	}

	// --- Releases from GitHub's JSON ---

	private static void release(Path fixtures) throws Exception {
		File real = fixtures.resolve("updater-release-0.4.0.json").toFile();
		if (!real.isFile()) {
			System.out.println("Hinweis: " + real + " fehlt, echtes Release übersprungen");
			return;
		}
		Release r = TagForce3Update.parseLatest(new String(Files.readAllBytes(real.toPath()), StandardCharsets.UTF_8));
		check(r != null && r.version.equals(Version.parse("0.4.0")) && r.tag.equals("tagforce-v0.4.0"), "echtes Release 0.4.0 gelesen");
		check(r.apk.name.equals("TagForce-Duo-0.4.0-arm64.apk") && r.apk.size == 24237615, "APK-Datei und Größe");
		check(r.apk.url.equals("https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.4.0/TagForce-Duo-0.4.0-arm64.apk"),
			"APK-Adresse");
		check(r.checksum.name.equals("TagForce-Duo-0.4.0-arm64.apk.sha256") && r.checksum.size == 95, "Prüfsummendatei");
		check(r.apk.digest.equals("sha256:a534ccd1fcb09a2792cf6cdda4196bfbc2ed82adc1c9a0d4913e7eceb2bf1b3f"), "GitHub-Digest der APK");
		check(r.notes.startsWith("# TagForce-Duo 0.4.0") && TagForce3Update.notes(r.notes).contains("five European languages"), "Release-Notizen");
		check(!TagForce3Update.offered(r, INSTALLED), "0.4.0 wird 0.5.0 nicht angeboten");
	}

	private static void releases() throws Exception {
		Release r = TagForce3Update.parseLatest(json("0.5.1", false, false, true, true));
		check(r.version.equals(Version.parse("0.5.1")) && r.apk.size == 1000 && r.checksum.size == 95, "synthetisches Release 0.5.1");
		check(TagForce3Update.parseLatest(json("0.5.1", true, false, true, true)) == null, "Pre-Release ignoriert");
		check(TagForce3Update.parseLatest(json("0.5.1", false, true, true, true)) == null, "Entwurf ignoriert");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true).replace("\"draft\":false,", "")),
			"fehlendes draft-Feld");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("\"tag_name\":\"tagforce-v0.5.1\"", "\"tag_name\":\"v0.5.1\"")), "ungültiger Tag");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("\"tag_name\":\"tagforce-v0.5.1\"", "\"tag_name\":\"tagforce-v0.5.1-rc1\"")), "Tag mit Zusatz");
		expect(Problem.MISSING_FILES, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, false, true)), "APK fehlt");
		expect(Problem.MISSING_FILES, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, false)), "Prüfsummendatei fehlt");
		expect(Problem.MISSING_FILES, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("TagForce-Duo-0.5.1-arm64.apk\",", "TagForce-Duo-0.5.1-armeabi.apk\",")), "falsche APK-Benennung");
		expect(Problem.MISSING_FILES, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("arm64.apk\",\"state\":\"uploaded\"", "arm64.apk\",\"state\":\"new\"")), "APK noch nicht hochgeladen");
		expect(Problem.UNSAFE_SOURCE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk\"",
				"http://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk\"")), "HTTP-Adresse");
		expect(Problem.UNSAFE_SOURCE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk\"",
				"https://example.com/TagForce-Duo-0.5.1-arm64.apk\"")), "fremder Server");
		expect(Problem.UNSAFE_SOURCE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("download/tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk\"", "download/tagforce-v0.4.0/TagForce-Duo-0.5.1-arm64.apk\"")),
			"Datei eines anderen Tags");
		expect(Problem.UNSAFE_SOURCE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk\"",
				"someone/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk\"")), "anderes Repository");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("\"size\":1000", "\"size\":0")), "APK-Größe 0");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("\"size\":1000", "\"size\":999999999999")), "APK zu groß");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("\"size\":1000", "\"size\":10.5")), "Größe keine ganze Zahl");
		expect(Problem.BAD_CHECKSUM_FILE, () -> TagForce3Update.parseLatest(json("0.5.1", false, false, true, true)
			.replace("\"size\":95", "\"size\":5000")), "Prüfsummendatei zu groß");
		Release noDigest = TagForce3Update.parseLatest(json("0.5.1", false, false, true, true).replace("\"digest\":\"sha256:" + hex64('a') + "\"",
			"\"digest\":null"));
		check(noDigest.apk.digest.isEmpty(), "fehlender GitHub-Digest ist erlaubt");
	}

	private static void json() {
		for (String bad : new String[] {"", "{", "{\"a\":}", "[1,]", "{\"a\":1}x", "\"open", "{'a':1}", "{\"a\":01}", "{\"a\":tru}",
				"{\"a\":\"\\x\"}", "{\"a\":\"\\u12\"}", "{\"a\":\"line\nbreak\"}", "[".repeat(40) + "]".repeat(40)}) {
			expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest(bad), "kaputtes JSON " + bad.length());
		}
		Object parsed = TagForce3Update.Json.parse("{\"t\":\"\\u00e9\\n\\\"x\\\"\",\"n\":-1.5e2,\"a\":[true,false,null]}");
		@SuppressWarnings("unchecked") Map<String, Object> map = (Map<String, Object>)parsed;
		check("é\n\"x\"".equals(map.get("t")) && Double.valueOf(-150).equals(map.get("n")), "Unicode, Escapes und Zahlen");
		check(Arrays.asList(true, false, null).equals(map.get("a")), "Arrays und Literale");
		expect(Problem.BAD_RELEASE, () -> TagForce3Update.parseLatest("[]"), "Array statt Objekt");
	}

	// --- Checksum file ---

	private static void checksums() throws Exception {
		String name = "TagForce-Duo-0.5.1-arm64.apk", sum = hex64('a');
		check(TagForce3Update.checksum((sum + "  " + name + "\n").getBytes(StandardCharsets.UTF_8), name).equals(sum), "sha256sum-Zeile");
		check(TagForce3Update.checksum((sum.toUpperCase() + " *" + name + "\r\n").getBytes(StandardCharsets.UTF_8), name).equals(sum),
			"Großbuchstaben, Binärmarke, CRLF");
		check(TagForce3Update.checksum(sum.getBytes(StandardCharsets.UTF_8), name).equals(sum), "nur die Prüfsumme");
		check(TagForce3Update.checksum(("\uFEFF" + sum + "  " + name).getBytes(StandardCharsets.UTF_8), name).equals(sum), "mit BOM");
		for (String bad : new String[] {"", "abc  " + name, sum + "  other.apk", sum + "  " + name + "\n" + sum + "  " + name,
				sum.substring(1) + "  " + name, sum.replace('a', 'g') + "  " + name, sum + "0  " + name}) {
			expect(Problem.BAD_CHECKSUM_FILE, () -> TagForce3Update.checksum(bad.getBytes(StandardCharsets.UTF_8), name), "ungültige Prüfsummendatei");
		}
		expect(Problem.BAD_CHECKSUM_FILE, () -> TagForce3Update.checksum(new byte[5000], name), "Prüfsummendatei zu lang");
		Asset digest = new Asset(name, "", 10, "sha256:" + sum);
		TagForce3Update.checkDigest(digest, sum);
		checks++;
		expect(Problem.CHECKSUM, () -> TagForce3Update.checkDigest(digest, hex64('b')), "GitHub-Digest ≠ Prüfsummendatei");
	}

	// --- Addresses ---

	private static void addresses() {
		check(TagForce3Update.allowed(TagForce3Update.LATEST_URL), "API-Adresse erlaubt");
		check(TagForce3Update.allowed("https://release-assets.githubusercontent.com/github-production-release-asset/1/x?sp=r"), "Asset-Host erlaubt");
		check(TagForce3Update.allowed("https://GitHub.com/shen61x/"), "Host ohne Groß-/Kleinschreibung");
		String at = "@"; // user information in an address (written apart so it does not read like a mail address)
		for (String bad : new String[] {"http://github.com/x", "ftp://github.com/x", "https://example.com/x", "https://github.com.evil.example/x",
				"https://api.github.com" + at + "evil.example/x", "https://user:pw" + at + "github.com/x", "https://github.com:8443/x", "file:///sdcard/x.apk",
				"https://evilgithub.com/x", "github.com/x", "https://", "not a url"}) {
			check(!TagForce3Update.allowed(bad), "unsichere Adresse abgelehnt: " + bad);
		}
		String from = "https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-v0.5.1/a.apk";
		check("https://github.com/x/y".equals(TagForce3Update.redirect(from, "/x/y")), "relative Weiterleitung");
		check(TagForce3Update.redirect(from, "https://release-assets.githubusercontent.com/a?b=c") != null, "Weiterleitung zum Asset-Host");
		check(TagForce3Update.redirect(from, "http://release-assets.githubusercontent.com/a") == null, "Weiterleitung auf HTTP abgelehnt");
		check(TagForce3Update.redirect(from, "https://evil.example/a") == null, "Weiterleitung auf fremden Host abgelehnt");
		check(TagForce3Update.redirect(from, null) == null && TagForce3Update.redirect(from, "") == null, "leere Weiterleitung");
	}

	// --- APK checks ---

	private static void apkChecks() {
		ApkFacts installed = new ApkFacts(TagForce3Update.PACKAGE, 15, "0.5.0 (Duo 0.13.0 / PPSSPP d5e4a819 / e2122d545391)", KEY, 0,
			Collections.emptySet());
		Version release = Version.parse("0.5.1");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1 (x)", KEY, 26, "arm64-v8a"), release, installed, 33, ARM64) == null,
			"passende APK angenommen");
		check(TagForce3Update.verify(null, release, installed, 33, ARM64) == Problem.BROKEN_APK, "nicht lesbare APK");
		check(TagForce3Update.verify(apk("org.example.other", 16, "0.5.1", KEY, 26, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.WRONG_PACKAGE, "falscher Paketname");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE + ".updatetest", 16, "0.5.1", KEY, 26, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.WRONG_PACKAGE, "Testpaket nicht über die Release-App");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", Collections.singleton(hex64('b')), 26, "arm64-v8a"),
			release, installed, 33, ARM64) == Problem.WRONG_SIGNATURE, "falsche Signatur");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", Collections.emptySet(), 26, "arm64-v8a"),
			release, installed, 33, ARM64) == Problem.WRONG_SIGNATURE, "fehlende Signatur");
		Set<String> two = new HashSet<>(KEY);
		two.add(hex64('c'));
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", two, 26, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.WRONG_SIGNATURE, "zusätzlicher Unterzeichner");
		ApkFacts unsigned = new ApkFacts(TagForce3Update.PACKAGE, 15, "0.5.0", Collections.emptySet(), 0, Collections.emptySet());
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", KEY, 26, "arm64-v8a"), release, unsigned, 33, ARM64)
			== Problem.WRONG_SIGNATURE, "installierte App ohne lesbare Signatur");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 15, "0.5.1", KEY, 26, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.NOT_NEWER, "gleicher versionCode");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 14, "0.4.0", KEY, 26, "arm64-v8a"), Version.parse("0.4.0"), installed, 33, ARM64)
			== Problem.NOT_NEWER, "Downgrade-Versuch (versionCode 14 unter 15)");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.2 (x)", KEY, 26, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.VERSION_MISMATCH, "falsche APK-Version");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "test", KEY, 26, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.VERSION_MISMATCH, "unlesbare APK-Version");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", KEY, 34, "arm64-v8a"), release, installed, 33, ARM64)
			== Problem.ANDROID_TOO_OLD, "inkompatible Android-Version");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", KEY, 26, "armeabi-v7a"), release, installed, 33, ARM64)
			== Problem.ABI, "APK ohne arm64");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", KEY, 26), release, installed, 33, ARM64) == Problem.ABI,
			"APK ohne Bibliotheken");
		check(TagForce3Update.verify(apk(TagForce3Update.PACKAGE, 16, "0.5.1", KEY, 26, "arm64-v8a"), release, installed, 33,
			Arrays.asList("x86_64")) == Problem.ABI, "Gerät ohne arm64");
		check(TagForce3Update.packageAllowed(TagForce3Update.PACKAGE, false) && !TagForce3Update.packageAllowed(TagForce3Update.PACKAGE + ".updatetest", false)
			&& TagForce3Update.packageAllowed(TagForce3Update.PACKAGE + ".updatetest", true) && !TagForce3Update.packageAllowed("org.ppsspp.ppsspp", true),
			"Testpaket nur in Test-Builds");
	}

	// --- Downloads over a fake transport ---

	private static void downloads(Path work) throws Exception {
		byte[] data = new byte[300_000];
		for (int i = 0; i < data.length; i++) data[i] = (byte)(i * 31 + 7);
		String sha = TagForce3Download.hex(TagForce3Download.sha256().digest(data));
		String url = TagForce3Update.DOWNLOAD_PREFIX + "tagforce-v0.5.1/TagForce-Duo-0.5.1-arm64.apk";
		String asset = "https://release-assets.githubusercontent.com/github-production-release-asset/1/abc?sp=r";
		Asset apk = new Asset("TagForce-Duo-0.5.1-arm64.apk", url, data.length, "");
		File part = work.resolve("update.part").toFile();
		Fake fake = new Fake();
		fake.redirect(url, asset).ok(asset, data);
		long[] last = {-1};
		String got = TagForce3Download.download(fake, apk, part, () -> Long.MAX_VALUE, (d, t) -> last[0] = d, new Cancel(), () -> 0);
		check(got.equals(sha) && part.length() == data.length && last[0] == data.length, "Download über die GitHub-Weiterleitung mit SHA-256");
		check(fake.requests.equals(Arrays.asList(url, asset)), "Weiterleitung von github.com zum Asset-Host gefolgt");
		part.delete();

		expectDownload(new Fake().ok(url, Arrays.copyOf(data, data.length - 10)), apk, part, Problem.INCOMPLETE, "zu kurze Datei");
		expectDownload(new Fake().ok(url, data).length(url, data.length + 1), apk, part, Problem.INCOMPLETE, "falsche Content-Length");
		byte[] longer = Arrays.copyOf(data, data.length + 5);
		expectDownload(new Fake().ok(url, longer).length(url, -1), apk, part, Problem.INCOMPLETE, "zu lange Datei");
		expectDownload(new Fake().ok(url, data).breakAfter(url, 100_000), apk, part, Problem.NETWORK, "Netzwerkunterbrechung");
		expectDownload(new Fake().ok(url, data).breakAfter(url, 100_000, new SocketTimeoutException("read timed out")), apk, part,
			Problem.TIMEOUT, "Zeitüberschreitung beim Lesen");
		expectDownload(new Fake().fail(url, new SocketTimeoutException("connect timed out")), apk, part, Problem.TIMEOUT, "Zeitüberschreitung beim Verbinden");
		expectDownload(new Fake().fail(url, new java.net.UnknownHostException("github.com")), apk, part, Problem.NETWORK, "kein Netz");
		expectDownload(new Fake().fail(url, new SSLHandshakeException("bad certificate")), apk, part, Problem.TLS, "TLS-Prüfung fehlgeschlagen");
		expectDownload(new Fake().redirect(url, "http://release-assets.githubusercontent.com/x"), apk, part, Problem.UNSAFE_SOURCE,
			"Weiterleitung auf HTTP");
		expectDownload(new Fake().redirect(url, "https://evil.example/x"), apk, part, Problem.UNSAFE_SOURCE, "Weiterleitung auf fremden Host");
		Fake loop = new Fake();
		loop.redirect(url, url);
		expectDownload(loop, apk, part, Problem.UNSAFE_SOURCE, "Weiterleitungsschleife");
		check(loop.requests.size() == TagForce3Download.MAX_REDIRECTS + 1, "Schleife nach " + (TagForce3Download.MAX_REDIRECTS + 1) + " Anfragen beendet");
		expectDownload(new Fake().status(url, 404, Collections.emptyMap()), apk, part, Problem.HTTP, "fehlende Release-Datei (404)");
		Asset unsafe = new Asset(apk.name, "http://github.com/x.apk", data.length, "");
		Fake none = new Fake();
		expectDownload(none, unsafe, part, Problem.UNSAFE_SOURCE, "unsichere Download-Quelle");
		check(none.requests.isEmpty(), "unsichere Quelle ohne Verbindung abgelehnt");

		Fake space = new Fake().ok(url, data);
		try {
			TagForce3Download.download(space, apk, part, () -> TagForce3Update.spaceNeeded(data.length) - 1, (d, t) -> {}, new Cancel(), () -> 0);
			fail("fehlender Speicherplatz nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.NO_SPACE && space.requests.isEmpty() && !part.exists(), "fehlender Speicherplatz vor dem Download");
		}

		Cancel cancel = new Cancel();
		Fake slow = new Fake().ok(url, data);
		try {
			TagForce3Download.download(slow, apk, part, () -> Long.MAX_VALUE, (d, t) -> { if (d > 100_000) cancel.cancel(); }, cancel, () -> 0);
			fail("Abbruch nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.CANCELLED && !part.exists() && slow.closed.get() > 0, "abgebrochener Download gelöscht und Verbindung geschlossen");
		}
		// Repeat after a cancel: a new download works and writes the file anew.
		got = TagForce3Download.download(new Fake().ok(url, data), apk, part, () -> Long.MAX_VALUE, (d, t) -> {}, new Cancel(), () -> 0);
		check(got.equals(sha) && part.length() == data.length, "erneuter Download nach Abbruch");
		part.delete();

		// GitHub API limits and small answers.
		Map<String, String> limit = new HashMap<>();
		limit.put("X-RateLimit-Remaining", "0");
		limit.put("X-RateLimit-Reset", "1800000000");
		try {
			TagForce3Download.fetch(new Fake().status(TagForce3Update.LATEST_URL, 403, limit), TagForce3Update.LATEST_URL, "a", 1000, new Cancel(), () -> 1_700_000_000_000L);
			fail("Rate-Limit nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.RATE_LIMIT && e.detail == 1_800_000_000_000L, "GitHub-API-Limit (403, Reset-Zeit)");
		}
		try {
			TagForce3Download.fetch(new Fake().status(TagForce3Update.LATEST_URL, 429, Collections.singletonMap("Retry-After", "120")),
				TagForce3Update.LATEST_URL, "a", 1000, new Cancel(), () -> 1000);
			fail("429 nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.RATE_LIMIT && e.detail == 121_000, "GitHub-API-Limit (429, Retry-After)");
		}
		try {
			TagForce3Download.fetch(new Fake().status(TagForce3Update.LATEST_URL, 403, Collections.emptyMap()), TagForce3Update.LATEST_URL, "a", 1000,
				new Cancel(), () -> 0);
			fail("403 nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.HTTP && e.detail == 403, "403 ohne Limit ist ein HTTP-Fehler");
		}
		try {
			TagForce3Download.fetch(new Fake().status(TagForce3Update.LATEST_URL, 503, Collections.emptyMap()), TagForce3Update.LATEST_URL, "a", 1000,
				new Cancel(), () -> 0);
			fail("503 nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.HTTP && e.detail == 503, "Serverfehler 503");
		}
		try {
			TagForce3Download.fetch(new Fake().ok(TagForce3Update.LATEST_URL, new byte[2000]).length(TagForce3Update.LATEST_URL, -1),
				TagForce3Update.LATEST_URL, "a", 1000, new Cancel(), () -> 0);
			fail("zu große Antwort nicht erkannt");
		} catch (UpdateException e) {
			check(e.problem == Problem.BAD_RELEASE, "zu große API-Antwort abgelehnt");
		}
		byte[] small = TagForce3Download.fetch(new Fake().ok(TagForce3Update.LATEST_URL, "{}".getBytes(StandardCharsets.UTF_8)),
			TagForce3Update.LATEST_URL, "a", 1000, new Cancel(), () -> 0);
		check(new String(small, StandardCharsets.UTF_8).equals("{}"), "kleine Antwort gelesen");

		// Hash of a stored file (the second check before the installation) and a damaged APK.
		File stored = work.resolve("stored.apk").toFile();
		Files.write(stored.toPath(), data);
		check(TagForce3Download.sha256(stored, new Cancel()).equals(sha), "SHA-256 der gespeicherten Datei");
		expect(Problem.BROKEN_APK, () -> TagForce3Download.abis(stored), "beschädigte APK (kein ZIP)");
		File zip = work.resolve("libs.apk").toFile();
		try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new FileOutputStream(zip))) {
			for (String name : new String[] {"lib/arm64-v8a/libppsspp_jni.so", "lib/armeabi-v7a/libx.so", "lib/readme.txt", "classes.dex"}) {
				out.putNextEntry(new java.util.zip.ZipEntry(name));
				out.write(1);
				out.closeEntry();
			}
		}
		check(TagForce3Download.abis(zip).equals(new HashSet<>(Arrays.asList("arm64-v8a", "armeabi-v7a"))), "ABIs aus den Bibliotheken");
	}

	private static void expectDownload(Fake fake, Asset apk, File part, Problem problem, String name) {
		try {
			TagForce3Download.download(fake, apk, part, () -> Long.MAX_VALUE, (d, t) -> {}, new Cancel(), () -> 0);
			fail(name + ": kein Fehler");
		} catch (UpdateException e) {
			check(e.problem == problem && !part.exists(), name + " (" + e.problem + ", Teildatei entfernt)");
		}
	}

	// --- Settings across a restart ---

	private static void settings(Path work) throws Exception {
		File file = work.resolve("prefs.properties").toFile();
		TagForce3Update.Settings s = new TagForce3Update.Settings(new FileStore(file));
		check(!s.auto() && s.lastCheck() == 0 && s.found() == null && s.dismissed().isEmpty(), "Standard: automatische Suche aus");
		s.setAuto(true);
		s.checking(1234);
		s.found(Version.parse("0.5.1"));
		s.dismiss(Version.parse("0.5.1"));
		TagForce3Update.Settings restarted = new TagForce3Update.Settings(new FileStore(file));
		check(restarted.auto() && restarted.lastCheck() == 1234 && Version.parse("0.5.1").equals(restarted.found())
			&& restarted.dismissed().equals("0.5.1"), "Update-Einstellungen nach Neustart erhalten");
		restarted.setAuto(false);
		restarted.found(null);
		TagForce3Update.Settings again = new TagForce3Update.Settings(new FileStore(file));
		check(!again.auto() && again.found() == null, "Ausschalten und „aktuell“ bleiben gespeichert");
	}

	private static void autoCheck() {
		long day = TagForce3Update.CHECK_INTERVAL_MS, now = 10 * day;
		check(!TagForce3Update.autoCheckDue(false, false, now, 0), "automatische Suche aus: keine Prüfung");
		check(TagForce3Update.autoCheckDue(true, false, now, 0), "erste automatische Prüfung");
		check(!TagForce3Update.autoCheckDue(true, true, now, 0), "keine Prüfung während eines Duells");
		check(!TagForce3Update.autoCheckDue(true, false, now, now - day + 1), "höchstens einmal in 24 Stunden");
		check(TagForce3Update.autoCheckDue(true, false, now, now - day), "nach 24 Stunden wieder");
		check(TagForce3Update.autoCheckDue(true, false, now, now + 5000), "Uhr zurückgestellt: wieder prüfen");
		TagForce3Update.Settings s = new TagForce3Update.Settings(new MapStore());
		check(!s.autoDue(false, now), "Standard aus");
		s.setAuto(true);
		check(s.autoDue(false, now), "eingeschaltet fällig");
		s.checking(now);
		check(!s.autoDue(false, now + 1000), "nach einer Prüfung (auch fehlgeschlagen) nicht erneut");
	}

	private static void notices() {
		Version newer = Version.parse("0.5.1"), newest = Version.parse("0.5.2");
		check(TagForce3Update.notice(newer, INSTALLED, ""), "Hinweis für neue Version");
		check(!TagForce3Update.notice(newer, INSTALLED, "0.5.1"), "„Später“: kein erneuter Hinweis");
		check(TagForce3Update.notice(newest, INSTALLED, "0.5.1"), "neuere Version meldet sich wieder");
		check(!TagForce3Update.notice(INSTALLED, INSTALLED, ""), "installierte Version: kein Hinweis");
		check(!TagForce3Update.notice(null, INSTALLED, ""), "nichts gefunden: kein Hinweis");
		TagForce3Update.Settings s = new TagForce3Update.Settings(new MapStore());
		s.found(newer);
		check(newer.equals(s.notice(INSTALLED)), "Hinweis aus gespeichertem Fund");
		check(s.notice(newer) == null, "nach Installation verschwindet der Hinweis");
		s.dismiss(newer);
		check(s.notice(INSTALLED) == null, "abgelehnte Version bleibt still");
	}

	private static void installLock() {
		check(TagForce3Update.installBlock(true, false) == Problem.IN_DUEL, "keine Installation im Duell");
		check(TagForce3Update.installBlock(false, true) == Problem.SAVING, "keine Installation während des Speicherns");
		check(TagForce3Update.installBlock(true, true) == Problem.IN_DUEL, "Duell zuerst gemeldet");
		check(TagForce3Update.installBlock(false, false) == null, "Installation außerhalb erlaubt");
	}

	private static void cleanup() {
		String apk = "TagForce-Duo-0.5.1-arm64.apk", record = TagForce3Update.RECORD;
		List<String> files = Arrays.asList(apk, apk + ".part", record, "stray.tmp");
		check(TagForce3Update.cleanup(files, apk, 16, 15).equals(Arrays.asList(apk + ".part", "stray.tmp")), "geprüftes neueres Update bleibt");
		check(TagForce3Update.cleanup(files, apk, 16, 16).containsAll(files), "nach Installation alles entfernt");
		check(TagForce3Update.cleanup(files, apk, 14, 15).containsAll(files), "älteres APK entfernt");
		check(TagForce3Update.cleanup(files, "", -1, 15).containsAll(files), "ohne Eintrag alles entfernt");
		check(TagForce3Update.cleanup(files, apk, -1, 15).containsAll(files), "unlesbares APK entfernt");
		check(TagForce3Update.cleanup(Collections.emptyList(), apk, 16, 15).isEmpty(), "leerer Ordner");
	}

	private static void notes() {
		String text = TagForce3Update.notes("<!-- hidden\nlines -->\n# Title\n\n## New\n\n| Language | Cards |\n|---|---|\n| English | 3,553 |\n"
			+ "- **Bold** and `code` and [link](https://example.com)\n\n\n\nEnd");
		check(text.equals("Title\n\nNew\n\nLanguage · Cards\nEnglish · 3,553\n• Bold and code and link\n\nEnd"), "Release-Notizen als Text: " + text);
	}

	// --- A real APK (lab) ---

	private static void realApk(File apk, Path work) throws Exception {
		check(TagForce3Download.abis(apk).equals(Collections.singleton("arm64-v8a")), "echte APK: nur arm64-v8a");
		File cut = work.resolve("cut.apk").toFile();
		try (InputStream in = new FileInputStream(apk); OutputStream out = new FileOutputStream(cut)) {
			byte[] buffer = new byte[1 << 16];
			long left = apk.length() / 2;
			int n;
			while (left > 0 && (n = in.read(buffer, 0, (int)Math.min(buffer.length, left))) > 0) {
				out.write(buffer, 0, n);
				left -= n;
			}
		}
		expect(Problem.BROKEN_APK, () -> TagForce3Download.abis(cut), "abgeschnittene echte APK");
	}

	// --- A local release folder of tools/tf3_updatetest.py (updater test builds) ---

	private static void feed(File folder) throws Exception {
		Release r = TagForce3Update.parseLatest(new String(Files.readAllBytes(new File(folder, "release.json").toPath()), StandardCharsets.UTF_8));
		check(r != null && TagForce3Update.offered(r, INSTALLED), "Testquelle: Release " + (r != null ? r.tag : "-") + " wird 0.5.0 angeboten");
		File apk = new File(folder, r.apk.name), sum = new File(folder, r.checksum.name);
		check(apk.length() == r.apk.size && sum.length() == r.checksum.size, "Testquelle: Größen wie in release.json");
		String expected = TagForce3Update.checksum(Files.readAllBytes(sum.toPath()), r.apk.name);
		TagForce3Update.checkDigest(r.apk, expected);
		check(TagForce3Download.sha256(apk, new Cancel()).equals(expected), "Testquelle: SHA-256 der APK");
		check(r.apk.url.startsWith(TagForce3Update.DOWNLOAD_PREFIX + r.tag + "/") && TagForce3Update.allowed(r.apk.url),
			"Testquelle: dieselben GitHub-Adressen wie ein Release");
	}

	// --- Live lab test against GitHub ---

	private static void live(File folder) throws Exception {
		folder.mkdirs();
		Transport https = new TagForce3Download.HttpsTransport("TagForce-Duo-Updater/test");
		long start = System.currentTimeMillis();
		Release r = TagForce3Update.parseLatest(TagForce3Download.text(TagForce3Download.fetch(https, TagForce3Update.LATEST_URL,
			"application/vnd.github+json", TagForce3Update.MAX_JSON_BYTES, new Cancel(), System::currentTimeMillis)));
		System.out.println("Live: neuestes stabiles Release " + r.tag + ", APK " + r.apk.size + " Bytes, Digest " + r.apk.digest);
		check(r.version.compareTo(Version.parse("0.4.0")) >= 0, "live: Release ab 0.4.0");
		check(!TagForce3Update.offered(r, Version.parse("9.9.9")), "live: kein Downgrade angeboten");
		String expected = TagForce3Update.checksum(TagForce3Download.fetch(https, r.checksum.url, "application/octet-stream",
			TagForce3Update.MAX_CHECKSUM_BYTES, new Cancel(), System::currentTimeMillis), r.apk.name);
		TagForce3Update.checkDigest(r.apk, expected);
		File part = new File(folder, r.apk.name + ".part");
		AtomicInteger updates = new AtomicInteger();
		String sha = TagForce3Download.download(https, r.apk, part, folder::getUsableSpace, (d, t) -> updates.incrementAndGet(), new Cancel(),
			System::currentTimeMillis);
		check(sha.equals(expected), "live: APK-SHA-256 = Prüfsummendatei = GitHub-Digest");
		check(TagForce3Download.abis(part).equals(Collections.singleton("arm64-v8a")), "live: APK nur arm64-v8a");
		check(updates.get() >= 100, "live: Fortschritt in Prozentschritten (" + updates.get() + " Meldungen)");
		File apk = new File(folder, r.apk.name);
		check(part.renameTo(apk), "live: Datei abgeschlossen");
		System.out.println("Live: " + apk + " (" + apk.length() + " Bytes) in " + (System.currentTimeMillis() - start) + " ms, SHA-256 " + sha);
		expect(Problem.UNSAFE_SOURCE, () -> TagForce3Download.fetch(https, "http://api.github.com/repos/" + TagForce3Update.REPOSITORY,
			"a", 1000, new Cancel(), System::currentTimeMillis), "live: HTTP vor jeder Verbindung abgelehnt");
		System.out.println(checks + " Updater-Prüfungen bestanden (mit Live-Test)");
	}

	// --- Helpers ---

	private static Release release(String version) {
		Version v = Version.parse(version);
		Asset a = new Asset(Release.apkName(v), TagForce3Update.DOWNLOAD_PREFIX + "tagforce-v" + v + "/" + Release.apkName(v), 1000, "");
		return new Release(v, "tagforce-v" + v, "", a, a);
	}

	private static ApkFacts apk(String pkg, long code, String name, Set<String> certs, int minSdk, String... abis) {
		return new ApkFacts(pkg, code, name, certs, minSdk, new HashSet<>(Arrays.asList(abis)));
	}

	private static String hex64(char c) {
		char[] chars = new char[64];
		Arrays.fill(chars, c);
		return new String(chars);
	}

	private static String json(String version, boolean prerelease, boolean draft, boolean withApk, boolean withSum) {
		String tag = "tagforce-v" + version, name = "TagForce-Duo-" + version + "-arm64.apk";
		String base = "https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/" + tag + "/";
		List<String> assets = new ArrayList<>();
		assets.add("{\"name\":\"psp-tagforce-duo.yaml\",\"state\":\"uploaded\",\"size\":10,\"browser_download_url\":\"" + base + "psp-tagforce-duo.yaml\"}");
		if (withApk) {
			assets.add("{\"name\":\"" + name + "\",\"state\":\"uploaded\",\"size\":1000,\"digest\":\"sha256:" + hex64('a')
				+ "\",\"browser_download_url\":\"" + base + name + "\"}");
		}
		if (withSum) {
			assets.add("{\"name\":\"" + name + ".sha256\",\"state\":\"uploaded\",\"size\":95,\"browser_download_url\":\"" + base + name + ".sha256\"}");
		}
		return "{\"tag_name\":\"" + tag + "\",\"name\":\"TagForce-Duo " + version + "\",\"draft\":" + draft + ",\"prerelease\":" + prerelease
			+ ",\"body\":\"# TagForce-Duo " + version + "\\n\\nNotes \\u00e9\",\"assets\":[" + String.join(",", assets) + "]}";
	}

	private interface Action { void run() throws Exception; }

	private static void expect(Problem problem, Action action, String name) {
		try {
			action.run();
			fail(name + ": kein Fehler (erwartet " + problem + ")");
		} catch (UpdateException e) {
			check(e.problem == problem, name + " (" + e.problem + " statt " + problem + ")");
		} catch (Exception e) {
			fail(name + ": " + e);
		}
	}

	private static void check(boolean ok, String name) {
		if (!ok) fail(name);
		checks++;
	}

	private static void fail(String name) {
		throw new AssertionError("Updater-Test fehlgeschlagen: " + name);
	}

	/** Settings in a properties file, read anew by every instance (a restart). */
	private static final class FileStore implements TagForce3Update.Store {
		private final File file;
		private final Properties p = new Properties();

		FileStore(File file) throws IOException {
			this.file = file;
			if (file.isFile()) try (InputStream in = new FileInputStream(file)) { p.load(in); }
		}

		@Override public boolean getBoolean(String key, boolean fallback) { return Boolean.parseBoolean(p.getProperty(key, Boolean.toString(fallback))); }
		@Override public long getLong(String key, long fallback) { return Long.parseLong(p.getProperty(key, Long.toString(fallback))); }
		@Override public String getString(String key, String fallback) { return p.getProperty(key, fallback); }
		@Override public void putBoolean(String key, boolean value) { put(key, Boolean.toString(value)); }
		@Override public void putLong(String key, long value) { put(key, Long.toString(value)); }
		@Override public void putString(String key, String value) { put(key, value); }

		private void put(String key, String value) {
			p.setProperty(key, value);
			try (OutputStream out = new FileOutputStream(file)) {
				p.store(out, null);
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static final class MapStore implements TagForce3Update.Store {
		private final Map<String, Object> map = new HashMap<>();
		@Override public boolean getBoolean(String key, boolean fallback) { return (Boolean)map.getOrDefault(key, fallback); }
		@Override public long getLong(String key, long fallback) { return (Long)map.getOrDefault(key, fallback); }
		@Override public String getString(String key, String fallback) { return (String)map.getOrDefault(key, fallback); }
		@Override public void putBoolean(String key, boolean value) { map.put(key, value); }
		@Override public void putLong(String key, long value) { map.put(key, value); }
		@Override public void putString(String key, String value) { map.put(key, value); }
	}

	/** Answers per address: 200 with data (optionally a wrong length or a break), a status, a redirect or an exception. */
	private static final class Fake implements Transport {
		final List<String> requests = new ArrayList<>();
		final AtomicInteger closed = new AtomicInteger();
		private final Map<String, Object[]> answers = new HashMap<>();

		Fake ok(String url, byte[] data) { answers.put(url, new Object[] {200, data, (long)data.length, -1, null, Collections.emptyMap()}); return this; }
		Fake length(String url, long length) { answers.get(url)[2] = length; return this; }
		Fake breakAfter(String url, int bytes) { return breakAfter(url, bytes, new IOException("connection reset")); }
		Fake breakAfter(String url, int bytes, IOException e) { answers.get(url)[3] = bytes; answers.get(url)[4] = e; return this; }
		Fake status(String url, int code, Map<String, String> headers) { answers.put(url, new Object[] {code, null, -1L, -1, null, headers}); return this; }
		Fake redirect(String url, String to) { answers.put(url, new Object[] {302, null, 0L, -1, null, Collections.singletonMap("Location", to)}); return this; }
		Fake fail(String url, IOException e) { answers.put(url, new Object[] {-1, null, -1L, -1, e, Collections.emptyMap()}); return this; }

		@Override public Response get(String url, String accept) throws IOException {
			requests.add(url);
			Object[] a = answers.get(url);
			if (a == null) throw new IOException("unexpected request " + url);
			int code = (Integer)a[0];
			if (code < 0) throw (IOException)a[4];
			byte[] data = (byte[])a[1];
			long length = (Long)a[2];
			int breakAt = (Integer)a[3];
			IOException error = (IOException)a[4];
			@SuppressWarnings("unchecked") Map<String, String> headers = (Map<String, String>)a[5];
			return new Response() {
				@Override public int code() { return code; }
				@Override public String header(String name) { return headers.get(name); }
				@Override public long length() { return length; }
				@Override public InputStream body() {
					if (data == null) return null;
					ByteArrayInputStream in = new ByteArrayInputStream(data);
					return new InputStream() {
						private int pos;
						@Override public int read() throws IOException {
							byte[] one = new byte[1];
							return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
						}
						@Override public int read(byte[] b, int off, int len) throws IOException {
							if (breakAt >= 0 && pos >= breakAt) throw error;
							int n = in.read(b, off, Math.min(len, 4096));
							if (n > 0) pos += n;
							return n;
						}
					};
				}
				@Override public void close() { closed.incrementAndGet(); }
			};
		}
	}
}
