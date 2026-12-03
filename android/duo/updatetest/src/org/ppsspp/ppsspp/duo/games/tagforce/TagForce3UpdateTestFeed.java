// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * ONLY IN UPDATER TEST BUILDS (Gradle property tagforceUpdaterTest, package org.tagforceduo.android.updatetest).
 * Release builds do not contain this class (marker TagForce-Duo-Updatertest-Feed; tools/build-fedora.sh
 * refuses a release APK that has it).
 *
 * Answers the GitHub addresses of TagForce3Update from files the tester copied to
 * Android/data/<package>/files/updatetest/ (made by tools/tf3_updatetest.py): release.json for
 * /releases/latest and the release's files for their download addresses. Everything else, and every
 * address while release.json is missing, goes to GitHub as in a release build. All checks of the
 * updater (addresses, sizes, SHA-256, package, signature, versions, Android version, ABI) apply
 * unchanged; only the bytes come from the local folder, slowed down so a download can be cancelled.
 * Optional settings.properties: rate (bytes per second, default 2000000), failAfter (bytes, simulates a
 * broken connection once per start), status (an HTTP status for /releases/latest, e.g. 403 or 500).
 */
public final class TagForce3UpdateTestFeed implements TagForce3Download.Transport {
	static final String MARKER = "TagForce-Duo-Updatertest-Feed";
	private static final String TAG = "PPSSPPDuo";
	private final File folder;
	private final TagForce3Download.Transport github;
	private boolean failed;

	public TagForce3UpdateTestFeed(Context context, TagForce3Download.Transport github) {
		File base = context.getExternalFilesDir(null);
		folder = new File(base != null ? base : context.getFilesDir(), "updatetest");
		this.github = github;
		Log.i(TAG, MARKER + ": local release folder " + folder);
	}

	@Override public TagForce3Download.Response get(String url, String accept) throws IOException {
		File release = new File(folder, "release.json");
		if (!release.isFile()) return github.get(url, accept);
		Properties settings = new Properties();
		File config = new File(folder, "settings.properties");
		if (config.isFile()) {
			try (InputStream in = new FileInputStream(config)) {
				settings.load(in);
			}
		}
		File file = null;
		if (url.equals(TagForce3Update.LATEST_URL)) {
			int status = Integer.parseInt(settings.getProperty("status", "200").trim());
			if (status != 200) return answer(status, null, 0, settings);
			file = release;
		} else if (url.startsWith(TagForce3Update.DOWNLOAD_PREFIX)) {
			String name = url.substring(url.lastIndexOf('/') + 1);
			File candidate = new File(folder, name);
			if (!name.isEmpty() && !name.contains("..") && candidate.isFile()) file = candidate;
		}
		if (file == null) return answer(404, null, 0, settings);
		Log.i(TAG, MARKER + ": " + url + " -> " + file.getName());
		return answer(200, file, file.length(), settings);
	}

	private TagForce3Download.Response answer(int code, File file, long length, Properties settings) {
		long rate = Math.max(1, Long.parseLong(settings.getProperty("rate", "2000000").trim()));
		long failAfter = Long.parseLong(settings.getProperty("failAfter", "-1").trim());
		return new TagForce3Download.Response() {
			private InputStream open;

			@Override public int code() { return code; }
			@Override public String header(String name) {
				if (code == 403 && "X-RateLimit-Remaining".equalsIgnoreCase(name)) return "0";
				if (code == 403 && "X-RateLimit-Reset".equalsIgnoreCase(name)) return Long.toString(System.currentTimeMillis() / 1000 + 600);
				return null;
			}
			@Override public long length() { return file != null ? length : -1; }
			@Override public InputStream body() throws IOException {
				if (file == null) return null;
				open = new Throttled(new FileInputStream(file), rate, failed ? -1 : failAfter);
				return open;
			}
			@Override public void close() {
				try {
					if (open != null) open.close();
				} catch (IOException e) {
					// Closing only.
				}
			}
		};
	}

	/** Paces reads to the rate and breaks once after failAfter bytes (a lost connection). */
	private final class Throttled extends FilterInputStream {
		private final long rate, failAfter, start = System.nanoTime();
		private long read;
		private volatile boolean closed;

		Throttled(InputStream in, long rate, long failAfter) {
			super(in);
			this.rate = rate;
			this.failAfter = failAfter;
		}

		@Override public int read(byte[] b, int off, int len) throws IOException {
			if (closed) throw new IOException("closed");
			if (failAfter >= 0 && read >= failAfter) {
				failed = true;
				throw new IOException("simulated connection loss after " + read + " bytes");
			}
			int n = super.read(b, off, (int)Math.min(len, 64 * 1024));
			if (n > 0) {
				read += n;
				long due = read * 1_000_000_000L / rate - (System.nanoTime() - start);
				if (due > 0) {
					try {
						Thread.sleep(due / 1_000_000, (int)(due % 1_000_000));
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new java.io.InterruptedIOException("interrupted");
					}
				}
			}
			return n;
		}

		@Override public void close() throws IOException {
			closed = true;
			super.close();
		}
	}
}
