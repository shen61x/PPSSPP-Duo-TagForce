// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.ppsspp.ppsspp.R;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Download.Cancel;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Download.Transport;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.ApkFacts;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Problem;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Release;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.UpdateException;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Version;

/**
 * The APK updater on the device (Settings → System): checks GitHub's latest stable release on request
 * or, when switched on, at most once a day at start; downloads the APK only when asked, into the app's
 * own files folder; verifies checksum, package, certificates, versions, Android version and ABI; and
 * hands it to Android's package installer, which asks the player. Before Android's dialog, the
 * emulator closes the way PPSSPP's own "Exit" does. One worker thread at background priority, no
 * service, no connection kept open; nothing is sent but the requests themselves.
 *
 * Test builds (Gradle property tagforceUpdaterTest, separate package …updatetest) add
 * TagForce3UpdateTestFeed, which answers the same GitHub addresses from local files; release builds
 * do not contain that class and cannot load it.
 */
final class TagForce3Updater {
	private static final String TAG = "PPSSPPDuo";
	static final String AUTO = TagForce3Update.Settings.AUTO;
	static final String ACTION_STATUS = "org.ppsspp.ppsspp.duo.games.tagforce.UPDATE_STATUS";
	private static final String TEST_FEED = "org.ppsspp.ppsspp.duo.games.tagforce.TagForce3UpdateTestFeed";
	private static final String FOLDER = "tagforce-update";
	/** Actions the System tab offers, as bits. */
	static final int CHECK = 1, NOTES = 2, DOWNLOAD = 4, CANCEL = 8, INSTALL = 16, LATER = 32, ALLOW = 64;

	enum State { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, VERIFYING, READY, INSTALLING, ERROR }

	interface Listener {
		/** Something shown changed (state, progress); main thread. */
		void onUpdateChanged();
		/** Android shows its installation dialog: close the emulator now. */
		void onCloseForInstall();
	}

	private static TagForce3Updater instance;
	private final Context app;
	private final TagForce3Update.Settings settings;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService worker;
	private final Transport transport;
	private final boolean testBuild;
	private final File folder;
	/** The installed version; it cannot change while this process runs (an update ends the process). */
	private final Version installedVersion;
	private Listener listener;
	private boolean started, autoTried;
	// Shown state; written on the main thread only.
	private State state = State.IDLE;
	private Problem problem;
	private long problemDetail;
	private String problemText = "";
	private Release release;
	private Version latest;
	private long done, total;
	private Cancel cancel = new Cancel();
	private String readyFile = "", readySha = "";

	static TagForce3Updater get(Context context) {
		if (instance == null) instance = new TagForce3Updater(context.getApplicationContext());
		return instance;
	}

	private TagForce3Updater(Context app) {
		this.app = app;
		settings = new TagForce3Update.Settings(store(app.getSharedPreferences("duo_tagforce3", Context.MODE_PRIVATE)));
		folder = new File(app.getFilesDir(), FOLDER);
		installedVersion = readInstalledVersion();
		worker = Executors.newSingleThreadExecutor(action -> {
			Thread thread = new Thread(() -> {
				Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
				action.run();
			}, "TagForce3-Updater");
			thread.setDaemon(true);
			return thread;
		});
		Transport https = new TagForce3Download.HttpsTransport("TagForce-Duo-Updater/" + installedVersionText());
		Transport test = null;
		try {
			test = (Transport)Class.forName(TEST_FEED).getConstructor(Context.class, Transport.class).newInstance(app, https);
		} catch (ClassNotFoundException e) {
			// Release build: GitHub only.
		} catch (ReflectiveOperationException | RuntimeException e) {
			Log.w(TAG, "Tag Force 3: update test feed not usable: " + e);
		}
		testBuild = test != null;
		transport = testBuild ? test : https;
		if (testBuild) Log.i(TAG, "Tag Force 3: updater test build (local release feed)");
	}

	void setListener(Listener listener) { this.listener = listener; }

	/** Once per process: removes leftovers (partial downloads, installed or foreign APKs, stale installer sessions). */
	void start() {
		if (started) return;
		started = true;
		worker.execute(this::cleanupAndRestore);
	}

	// --- What the System tab and the main menu show ---

	State state() { return state; }

	/** SharedPreferences as the settings store (apply: written in the background, kept across restarts). */
	private static TagForce3Update.Store store(SharedPreferences p) {
		return new TagForce3Update.Store() {
			@Override public boolean getBoolean(String key, boolean fallback) { return p.getBoolean(key, fallback); }
			@Override public long getLong(String key, long fallback) { return p.getLong(key, fallback); }
			@Override public String getString(String key, String fallback) { return p.getString(key, fallback); }
			@Override public void putBoolean(String key, boolean value) { p.edit().putBoolean(key, value).apply(); }
			@Override public void putLong(String key, long value) { p.edit().putLong(key, value).apply(); }
			@Override public void putString(String key, String value) { p.edit().putString(key, value).apply(); }
		};
	}

	boolean auto() { return settings.auto(); }

	void setAuto(boolean on) {
		settings.setAuto(on);
		Log.i(TAG, "Tag Force 3: automatic update check " + (on ? "on" : "off"));
	}

	/** Bits of CHECK … ALLOW for the current state. */
	int actions() {
		int a = 0;
		boolean busy = state == State.CHECKING || state == State.DOWNLOADING || state == State.VERIFYING || state == State.INSTALLING;
		// At most three buttons at a time: "Check" only while nothing newer is known.
		if (!busy && (release == null || state == State.CURRENT)) a |= CHECK;
		if (release != null && !TagForce3Update.notes(release.notes).isEmpty()) a |= NOTES;
		if (release != null && (state == State.AVAILABLE || state == State.ERROR && downloadRetry())) a |= DOWNLOAD;
		if (state == State.DOWNLOADING) a |= CANCEL;
		if (state == State.READY) a |= INSTALL;
		if (state == State.READY && needsPermission()) a |= ALLOW;
		if (release != null && (state == State.AVAILABLE || state == State.READY || state == State.ERROR) && (a & ALLOW) == 0
				&& TagForce3Update.notice(release.version, installedVersion(), settings.dismissed())) {
			a |= LATER;
		}
		return a;
	}

	private boolean downloadRetry() {
		return problem != Problem.WRONG_PACKAGE && problem != Problem.WRONG_SIGNATURE && problem != Problem.NOT_NEWER
			&& problem != Problem.VERSION_MISMATCH && problem != Problem.ANDROID_TOO_OLD && problem != Problem.ABI;
	}

	String versions(Context c) {
		Version known = latest != null ? latest : settings.found();
		return c.getString(R.string.tagforce_update_versions, installedVersionText(),
			known != null ? known.toString() : c.getString(R.string.tagforce_update_unknown));
	}

	String message(Context c) {
		switch (state) {
			case CHECKING: return c.getString(R.string.tagforce_update_checking);
			case CURRENT: return c.getString(R.string.tagforce_update_current);
			case AVAILABLE: return c.getString(R.string.tagforce_update_available, release.version.toString());
			case DOWNLOADING:
				return c.getString(R.string.tagforce_update_downloading, total > 0 ? (int)(done * 100 / total) : 0,
					megabytes(c, done), megabytes(c, total));
			case VERIFYING: return c.getString(R.string.tagforce_update_verifying);
			case READY:
				if (problem != null && problem != Problem.PERMISSION) {
					return problemText(c) + "\n" + c.getString(R.string.tagforce_update_ready, release.version.toString());
				}
				return c.getString(needsPermission() ? R.string.tagforce_update_permission : R.string.tagforce_update_ready,
					release.version.toString());
			case INSTALLING: return c.getString(R.string.tagforce_update_installing);
			case ERROR: return problemText(c);
			default:
				long last = settings.lastCheck();
				return last > 0 ? c.getString(R.string.tagforce_update_last_check,
					DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale(c)).format(new Date(last)))
					: c.getString(R.string.tagforce_update_never);
		}
	}

	String notes() { return release != null ? TagForce3Update.notes(release.notes) : ""; }

	/** "Update 0.5.1" for the main menu, or "" (nothing found, already installed, or set aside with "Not now"). */
	String notice(Context c) {
		Version found = settings.notice(installedVersion());
		return found != null ? c.getString(R.string.tagforce_update_notice, found.toString()) : "";
	}

	private String problemText(Context c) {
		if (problem == null) return "";
		switch (problem) {
			case NETWORK: return c.getString(R.string.tagforce_update_error_network);
			case TIMEOUT: return c.getString(R.string.tagforce_update_error_timeout);
			case TLS: return c.getString(R.string.tagforce_update_error_tls);
			case RATE_LIMIT:
				return c.getString(R.string.tagforce_update_error_rate,
					DateFormat.getTimeInstance(DateFormat.SHORT, locale(c)).format(new Date(problemDetail)));
			case HTTP: return c.getString(R.string.tagforce_update_error_http, (int)problemDetail);
			case BAD_RELEASE: return c.getString(R.string.tagforce_update_error_release);
			case MISSING_FILES: return c.getString(R.string.tagforce_update_error_files);
			case UNSAFE_SOURCE: return c.getString(R.string.tagforce_update_error_source);
			case BAD_CHECKSUM_FILE: case CHECKSUM: return c.getString(R.string.tagforce_update_error_checksum);
			case INCOMPLETE: return c.getString(R.string.tagforce_update_error_incomplete);
			case NO_SPACE: return c.getString(R.string.tagforce_update_error_space, megabytes(c, TagForce3Update.spaceNeeded(problemDetail)));
			case CANCELLED: return c.getString(R.string.tagforce_update_cancelled);
			case WRONG_PACKAGE: return c.getString(R.string.tagforce_update_error_package);
			case WRONG_SIGNATURE: return c.getString(R.string.tagforce_update_error_signature);
			case VERSION_MISMATCH: return c.getString(R.string.tagforce_update_error_version);
			case NOT_NEWER: return c.getString(R.string.tagforce_update_error_not_newer);
			case ANDROID_TOO_OLD: return c.getString(R.string.tagforce_update_error_android);
			case ABI: return c.getString(R.string.tagforce_update_error_abi);
			case BROKEN_APK: return c.getString(R.string.tagforce_update_error_apk);
			case IN_DUEL: return c.getString(R.string.tagforce_update_duel);
			case SAVING: return c.getString(R.string.tagforce_update_saving);
			case PERMISSION: return c.getString(R.string.tagforce_update_permission, release != null ? release.version.toString() : "");
			case INSTALL_ABORTED: return c.getString(R.string.tagforce_update_error_aborted);
			case INSTALL_FAILED: return c.getString(R.string.tagforce_update_error_install, problemText.isEmpty() ? "?" : problemText);
			default: return problem.toString();
		}
	}

	private static Locale locale(Context c) { return c.getResources().getConfiguration().getLocales().get(0); }

	private static String megabytes(Context c, long bytes) {
		return String.format(locale(c), "%.1f MB", bytes / (1024.0 * 1024.0));
	}

	// --- Actions ---

	/** Automatic check at start: switched on, outside duels, once a day, once per process; quiet on failure. */
	void maybeAutoCheck(boolean inDuel) {
		if (autoTried || state != State.IDLE) return;
		if (!settings.autoDue(inDuel, System.currentTimeMillis())) return;
		autoTried = true;
		Log.i(TAG, "Tag Force 3: automatic update check");
		check();
	}

	/** Asks GitHub for the latest stable release (manual: any time outside duels; the caller checks that). */
	void check() {
		if (state == State.CHECKING || state == State.DOWNLOADING || state == State.VERIFYING || state == State.INSTALLING) return;
		Cancel request = new Cancel();
		cancel = request;
		set(State.CHECKING, null);
		settings.checking(System.currentTimeMillis());
		worker.execute(() -> {
			try {
				ApkFacts installed = installed();
				if (!TagForce3Update.packageAllowed(installed.packageName, testBuild)) throw new UpdateException(Problem.WRONG_PACKAGE);
				byte[] json = TagForce3Download.fetch(transport, TagForce3Update.LATEST_URL, "application/vnd.github+json",
					TagForce3Update.MAX_JSON_BYTES, request, System::currentTimeMillis);
				Release found = TagForce3Update.parseLatest(TagForce3Download.text(json));
				Version mine = Version.fromVersionName(installed.versionName);
				main.post(() -> checked(found, mine));
			} catch (UpdateException e) {
				// 404: no stable release at all, which is "nothing newer".
				if (e.problem == Problem.HTTP && e.detail == 404) main.post(() -> checked(null, installedVersion()));
				else fail(e);
			} catch (RuntimeException e) {
				Log.w(TAG, "Tag Force 3: update check failed", e);
				fail(new UpdateException(Problem.BAD_RELEASE, 0, e));
			}
		});
	}

	private void checked(Release found, Version mine) {
		latest = found != null ? found.version : mine;
		boolean newer = TagForce3Update.offered(found, mine);
		settings.found(newer ? found.version : null);
		Log.i(TAG, "Tag Force 3: update check: latest " + (found != null ? found.tag : "none") + ", installed " + mine);
		if (!newer) {
			release = null;
			set(State.CURRENT, null);
			return;
		}
		boolean sameReady = state == State.READY && release != null && release.version.equals(found.version);
		release = found;
		if (sameReady || readyFile.equals(Release.apkName(found.version)) && !readySha.isEmpty()) set(State.READY, null);
		else set(State.AVAILABLE, null);
	}

	/** Downloads and verifies the APK of the release found last. */
	void download() {
		Release target = release;
		if (target == null || (actions() & DOWNLOAD) == 0) return;
		Cancel request = new Cancel();
		cancel = request;
		done = 0;
		total = target.apk.size;
		set(State.DOWNLOADING, null);
		worker.execute(() -> {
			File part = new File(folder, target.apk.name + ".part"), apk = new File(folder, target.apk.name);
			try {
				if (!folder.isDirectory() && !folder.mkdirs()) throw new UpdateException(Problem.NO_SPACE, target.apk.size, null);
				deleteAll();
				String expected = TagForce3Update.checksum(TagForce3Download.fetch(transport, target.checksum.url, "application/octet-stream",
					TagForce3Update.MAX_CHECKSUM_BYTES, request, System::currentTimeMillis), target.apk.name);
				TagForce3Update.checkDigest(target.apk, expected);
				long[] lastPost = {0};
				String sha = TagForce3Download.download(transport, target.apk, part, folder::getUsableSpace, (now, all) -> {
					long time = android.os.SystemClock.uptimeMillis();
					if (now == all || time - lastPost[0] >= 250) {
						lastPost[0] = time;
						main.post(() -> progress(request, now, all));
					}
				}, request, System::currentTimeMillis);
				if (!sha.equals(expected)) throw new UpdateException(Problem.CHECKSUM);
				if (!part.renameTo(apk)) throw new UpdateException(Problem.INCOMPLETE);
				main.post(() -> { if (cancel == request) set(State.VERIFYING, null); });
				Problem bad = TagForce3Update.verify(facts(apk), target.version, installed(), Build.VERSION.SDK_INT, deviceAbis());
				if (bad != null) throw new UpdateException(bad);
				writeRecord(target, apk.getName(), sha);
				Log.i(TAG, "Tag Force 3: update " + target.version + " downloaded and verified (" + apk.length() + " bytes, SHA-256 " + sha + ")");
				main.post(() -> {
					readyFile = apk.getName();
					readySha = sha;
					if (cancel == request) set(State.READY, null);
				});
			} catch (UpdateException e) {
				deleteAll();
				Log.w(TAG, "Tag Force 3: update download: " + e.problem);
				fail(e);
			} catch (IOException | RuntimeException e) {
				deleteAll();
				Log.w(TAG, "Tag Force 3: update download failed", e);
				fail(new UpdateException(Problem.INCOMPLETE, 0, e));
			}
		});
	}

	private void progress(Cancel request, long now, long all) {
		if (cancel != request || state != State.DOWNLOADING) return;
		done = now;
		total = all;
		notifyListener();
	}

	/** Stops a running download; the partial file is deleted by the download itself. */
	void cancel() {
		if (state != State.DOWNLOADING) return;
		cancel.cancel();
		Log.i(TAG, "Tag Force 3: update download cancelled");
	}

	/** "Not now": the main menu stops mentioning this version (a newer one shows again). */
	void dismiss() {
		if (release == null) return;
		settings.dismiss(release.version);
		notifyListener();
	}

	boolean needsPermission() {
		return !app.getPackageManager().canRequestPackageInstalls();
	}

	/** Android's page "Install unknown apps" for this app. */
	void openPermissionSettings() {
		Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName()));
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		try {
			app.startActivity(intent);
		} catch (RuntimeException e) {
			Log.w(TAG, "Tag Force 3: unknown sources settings not available: " + e);
		}
	}

	/**
	 * Verifies the downloaded APK once more and hands it to Android's installer, which asks the player.
	 * Refused during a duel or while the game saves (utilityDialog: a PSP utility dialog is active).
	 */
	void install(boolean inDuel, boolean utilityDialog) {
		if (state != State.READY || release == null) return;
		Problem block = TagForce3Update.installBlock(inDuel, utilityDialog);
		if (block == null && needsPermission()) block = Problem.PERMISSION;
		if (block != null) {
			set(State.READY, block);
			return;
		}
		Release target = release;
		String sha = readySha;
		File apk = new File(folder, readyFile);
		set(State.INSTALLING, null);
		worker.execute(() -> {
			PackageInstaller installer = app.getPackageManager().getPackageInstaller();
			int session = -1;
			try {
				Problem bad = TagForce3Update.verify(facts(apk), target.version, installed(), Build.VERSION.SDK_INT, deviceAbis());
				if (bad != null) throw new UpdateException(bad);
				PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
				params.setAppPackageName(app.getPackageName());
				params.setSize(apk.length());
				params.setInstallReason(PackageManager.INSTALL_REASON_USER);
				if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
				session = installer.createSession(params);
				MessageDigest digest = TagForce3Download.sha256();
				try (PackageInstaller.Session open = installer.openSession(session)) {
					try (InputStream in = new FileInputStream(apk); OutputStream out = open.openWrite("base.apk", 0, apk.length())) {
						byte[] buffer = new byte[64 * 1024];
						int n;
						while ((n = in.read(buffer)) > 0) {
							out.write(buffer, 0, n);
							digest.update(buffer, 0, n);
						}
						open.fsync(out);
					}
					// The bytes Android received are the verified ones (nothing changed the file meanwhile).
					if (!TagForce3Download.hex(digest.digest()).equals(sha)) throw new UpdateException(Problem.CHECKSUM);
					Intent status = new Intent(ACTION_STATUS).setClass(app, TagForce3UpdateReceiver.class).setPackage(app.getPackageName());
					int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
					open.commit(PendingIntent.getBroadcast(app, session, status, flags).getIntentSender());
				}
				Log.i(TAG, "Tag Force 3: update " + target.version + " handed to the package installer (session " + session + ")");
			} catch (UpdateException e) {
				abandon(installer, session);
				if (e.problem == Problem.CHECKSUM || e.problem == Problem.BROKEN_APK) deleteAll();
				fail(e);
			} catch (IOException | RuntimeException e) {
				abandon(installer, session);
				Log.w(TAG, "Tag Force 3: update installation failed", e);
				main.post(() -> {
					problemText = e.getClass().getSimpleName();
					set(State.READY, Problem.INSTALL_FAILED);
				});
			}
		});
	}

	private static void abandon(PackageInstaller installer, int session) {
		if (session < 0) return;
		try {
			installer.abandonSession(session);
		} catch (RuntimeException e) {
			Log.w(TAG, "Tag Force 3: installer session " + session + " not abandoned: " + e);
		}
	}

	/** From TagForce3UpdateReceiver: the installer's answer for our session. */
	static void onStatus(Context context, Intent intent) {
		int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
		String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
		Log.i(TAG, "Tag Force 3: installer status " + status + (message != null ? " (" + message + ")" : ""));
		TagForce3Updater updater = instance;
		if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
			Intent confirm = confirmIntent(intent);
			if (confirm == null) {
				if (updater != null) updater.installResult(PackageInstaller.STATUS_FAILURE, "no confirmation");
				return;
			}
			confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
			try {
				context.startActivity(confirm);
			} catch (RuntimeException e) {
				Log.w(TAG, "Tag Force 3: installer dialog not shown: " + e);
				if (updater != null) updater.installResult(PackageInstaller.STATUS_FAILURE, e.getClass().getSimpleName());
				return;
			}
			if (updater != null) updater.main.postDelayed(updater::closeForInstall, 400);
			return;
		}
		if (updater != null) updater.installResult(status, message);
	}

	@SuppressWarnings("deprecation")
	private static Intent confirmIntent(Intent intent) {
		return Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
			: (Intent)intent.getParcelableExtra(Intent.EXTRA_INTENT);
	}

	private void closeForInstall() {
		if (listener != null) listener.onCloseForInstall();
	}

	private void installResult(int status, String message) {
		main.post(() -> {
			if (status == PackageInstaller.STATUS_SUCCESS) {
				set(State.CURRENT, null);
			} else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
				set(State.READY, Problem.INSTALL_ABORTED);
			} else {
				problemText = message != null && !message.isEmpty() ? message : "status " + status;
				set(State.READY, Problem.INSTALL_FAILED);
			}
		});
	}

	// --- Files ---

	private void cleanupAndRestore() {
		try {
			PackageInstaller installer = app.getPackageManager().getPackageInstaller();
			for (PackageInstaller.SessionInfo session : installer.getMySessions()) abandon(installer, session.getSessionId());
			String[] names = folder.list();
			if (names == null || names.length == 0) return;
			Properties record = readRecord();
			String kept = record.getProperty("file", "");
			ApkFacts installed = installed();
			long keptCode = -1;
			File apk = new File(folder, kept);
			if (!kept.isEmpty() && apk.isFile()) {
				ApkFacts facts = factsOrNull(apk);
				keptCode = facts != null ? facts.versionCode : -1;
			}
			List<String> remove = TagForce3Update.cleanup(Arrays.asList(names), kept, keptCode, installed.versionCode);
			for (String name : remove) {
				if (new File(folder, name).delete()) Log.i(TAG, "Tag Force 3: update leftover removed: " + name);
			}
			if (remove.contains(kept) || kept.isEmpty() || !apk.isFile()) return;
			// A checked download from before: check it again completely, then offer the installation.
			Version version = Version.parse(record.getProperty("version", ""));
			String sha = record.getProperty("sha256", "");
			Cancel none = new Cancel();
			if (version == null || !sha.equals(TagForce3Download.sha256(apk, none))
					|| TagForce3Update.verify(facts(apk), version, installed, Build.VERSION.SDK_INT, deviceAbis()) != null) {
				deleteAll();
				return;
			}
			long size = apk.length();
			TagForce3Update.Asset asset = new TagForce3Update.Asset(kept, TagForce3Update.DOWNLOAD_PREFIX + "tagforce-v" + version + "/" + kept, size, "");
			Release restored = new Release(version, "tagforce-v" + version, record.getProperty("notes", ""), asset, asset);
			main.post(() -> {
				if (state != State.IDLE) return;
				release = restored;
				readyFile = kept;
				readySha = sha;
				set(State.READY, null);
			});
		} catch (UpdateException | IOException | RuntimeException e) {
			Log.w(TAG, "Tag Force 3: update cleanup: " + e);
			deleteAll();
		}
	}

	private Properties readRecord() {
		Properties p = new Properties();
		try (InputStream in = new FileInputStream(new File(folder, TagForce3Update.RECORD))) {
			p.load(in);
		} catch (IOException e) {
			// No record: everything in the folder goes.
		}
		return p;
	}

	private void writeRecord(Release target, String file, String sha) throws IOException {
		Properties p = new Properties();
		p.setProperty("version", target.version.toString());
		p.setProperty("file", file);
		p.setProperty("sha256", sha);
		p.setProperty("notes", target.notes);
		File record = new File(folder, TagForce3Update.RECORD), part = new File(folder, TagForce3Update.RECORD + ".part");
		try (OutputStream out = new FileOutputStream(part)) {
			p.store(out, null);
		}
		if (!part.renameTo(record)) throw new IOException("record not written");
	}

	private void deleteAll() {
		String[] names = folder.list();
		if (names != null) for (String name : names) new File(folder, name).delete();
		main.post(() -> {
			readyFile = "";
			readySha = "";
		});
	}

	// --- Package facts ---

	Version installedVersion() { return installedVersion; }

	private Version readInstalledVersion() {
		try {
			return Version.fromVersionName(app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName);
		} catch (PackageManager.NameNotFoundException e) {
			return null;
		}
	}

	private String installedVersionText() {
		Version v = installedVersion();
		return v != null ? v.toString() : "?";
	}

	@SuppressWarnings("deprecation")
	private static int signatureFlags() {
		return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
	}

	private ApkFacts installed() throws UpdateException {
		try {
			PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), signatureFlags());
			return new ApkFacts(info.packageName, versionCode(info), info.versionName, certificates(info), 0, Collections.emptySet());
		} catch (PackageManager.NameNotFoundException e) {
			throw new UpdateException(Problem.WRONG_PACKAGE, 0, e);
		}
	}

	private ApkFacts facts(File apk) throws UpdateException {
		ApkFacts facts = factsOrNull(apk);
		if (facts == null) throw new UpdateException(Problem.BROKEN_APK);
		return facts;
	}

	private ApkFacts factsOrNull(File apk) throws UpdateException {
		PackageInfo info = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), signatureFlags());
		if (info == null || info.applicationInfo == null) return null;
		return new ApkFacts(info.packageName, versionCode(info), info.versionName, certificates(info),
			info.applicationInfo.minSdkVersion, TagForce3Download.abis(apk));
	}

	@SuppressWarnings("deprecation")
	private static long versionCode(PackageInfo info) {
		return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
	}

	/** SHA-256 of every signing certificate; empty when Android gives none (the check then fails). */
	@SuppressWarnings("deprecation")
	private static Set<String> certificates(PackageInfo info) {
		Signature[] signatures = null;
		if (Build.VERSION.SDK_INT >= 28) {
			SigningInfo signing = info.signingInfo;
			if (signing != null) signatures = signing.hasMultipleSigners() ? signing.getApkContentsSigners() : signing.getSigningCertificateHistory();
		} else {
			signatures = info.signatures;
		}
		Set<String> digests = new HashSet<>();
		if (signatures != null) {
			for (Signature signature : signatures) {
				if (signature != null) digests.add(TagForce3Download.hex(TagForce3Download.sha256().digest(signature.toByteArray())));
			}
		}
		return digests;
	}

	private static List<String> deviceAbis() { return Arrays.asList(Build.SUPPORTED_64_BIT_ABIS); }

	// --- State ---

	private void fail(UpdateException e) {
		main.post(() -> {
			problemDetail = e.detail;
			if (release != null && (state == State.DOWNLOADING || state == State.VERIFYING) && e.problem == Problem.CANCELLED) {
				set(State.ERROR, Problem.CANCELLED);
			} else {
				set(State.ERROR, e.problem);
			}
		});
	}

	private void set(State next, Problem why) {
		state = next;
		problem = why;
		if (why != Problem.INSTALL_FAILED) problemText = "";
		notifyListener();
	}

	private void notifyListener() {
		if (listener != null) listener.onUpdateChanged();
	}
}
