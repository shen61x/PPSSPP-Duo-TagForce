// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.Problem;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Update.UpdateException;

/**
 * Network side of the updater without Android: one GET at a time over HTTPS with the system's
 * certificate checks, redirects followed by hand (only to the GitHub hosts of TagForce3Update.allowed),
 * time-outs, GitHub's rate limit, size limits, and downloads streamed to a file while their SHA-256 is
 * computed (the APK is never held in memory). The transport is replaceable: tests use a fake, the test
 * builds of the updater a local one (TagForce3UpdateTestFeed); every check below applies to all of them.
 */
final class TagForce3Download {
	static final int CONNECT_TIMEOUT_MS = 15000, READ_TIMEOUT_MS = 20000, MAX_REDIRECTS = 5;
	private static final int BUFFER = 64 * 1024;

	private TagForce3Download() {}

	/** One HTTP answer. */
	interface Response extends AutoCloseable {
		int code();
		/** A header value, or null. */
		String header(String name);
		/** Content-Length, or -1. */
		long length();
		InputStream body() throws IOException;
		@Override void close();
	}

	/** Opens one GET without following redirects. */
	interface Transport {
		Response get(String url, String accept) throws IOException;
	}

	/** Progress of a download in bytes; called from the download thread. */
	interface Progress {
		void update(long done, long total);
	}

	/** Lets the UI thread stop a running request: closes the open answer and marks the download cancelled. */
	static final class Cancel {
		private volatile boolean cancelled;
		private volatile Response open;

		void cancel() {
			cancelled = true;
			Response r = open;
			if (r != null) r.close();
		}

		boolean cancelled() { return cancelled; }

		void check() throws UpdateException {
			if (cancelled) throw new UpdateException(Problem.CANCELLED);
		}
	}

	/** HTTPS with the platform's trust store and host name check (java.net, the same on Android and the host). */
	static final class HttpsTransport implements Transport {
		private final String userAgent;

		HttpsTransport(String userAgent) { this.userAgent = userAgent; }

		@Override public Response get(String url, String accept) throws IOException {
			URLConnection connection = new URL(url).openConnection();
			if (!(connection instanceof HttpsURLConnection https)) throw new SSLException("not HTTPS: " + url);
			https.setInstanceFollowRedirects(false);
			https.setConnectTimeout(CONNECT_TIMEOUT_MS);
			https.setReadTimeout(READ_TIMEOUT_MS);
			https.setUseCaches(false);
			https.setRequestProperty("User-Agent", userAgent);
			https.setRequestProperty("Accept", accept);
			if (url.startsWith("https://api.github.com/")) https.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
			int code;
			try {
				code = https.getResponseCode();
			} catch (IOException e) {
				https.disconnect();
				throw e;
			}
			return new Response() {
				@Override public int code() { return code; }
				@Override public String header(String name) { return https.getHeaderField(name); }
				@Override public long length() { return https.getContentLengthLong(); }
				@Override public InputStream body() throws IOException {
					return code >= 400 ? https.getErrorStream() : https.getInputStream();
				}
				@Override public void close() { https.disconnect(); }
			};
		}
	}

	/**
	 * GET with redirects: every address, the first and each redirect target, must pass
	 * TagForce3Update.allowed. Returns the open 200 answer; maps everything else to an UpdateException.
	 * now: wall clock (ms) for rate limit answers that only say "Retry-After".
	 */
	static Response open(Transport transport, String url, String accept, Cancel cancel, LongSupplier now) throws UpdateException {
		String current = url;
		for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
			if (!TagForce3Update.allowed(current)) throw new UpdateException(Problem.UNSAFE_SOURCE);
			cancel.check();
			Response response;
			try {
				response = transport.get(current, accept);
			} catch (IOException e) {
				throw failure(e, cancel);
			}
			cancel.open = response;
			int code = response.code();
			if (code == 200) return response;
			response.close();
			cancel.open = null;
			cancel.check();
			if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
				current = TagForce3Update.redirect(current, response.header("Location"));
				if (current == null) throw new UpdateException(Problem.UNSAFE_SOURCE);
				continue;
			}
			long retry = rateLimit(code, response, now.getAsLong());
			if (retry > 0) throw new UpdateException(Problem.RATE_LIMIT, retry, null);
			throw new UpdateException(Problem.HTTP, code, null);
		}
		throw new UpdateException(Problem.UNSAFE_SOURCE);
	}

	/** GitHub's limit for unauthenticated calls: 403 or 429 with no calls left or a Retry-After. 0 = no limit hit. */
	static long rateLimit(int code, Response response, long now) {
		if (code != 403 && code != 429) return 0;
		String retryAfter = response.header("Retry-After");
		if (retryAfter != null) {
			try {
				return now + Math.max(1, Long.parseLong(retryAfter.trim())) * 1000;
			} catch (NumberFormatException e) {
				// Fall through to the reset time.
			}
		}
		if (!"0".equals(trim(response.header("X-RateLimit-Remaining"))) && code == 403) return 0;
		try {
			long reset = Long.parseLong(trim(response.header("X-RateLimit-Reset"))) * 1000;
			return reset > now ? reset : now + 60_000;
		} catch (NumberFormatException e) {
			return now + 60 * 60_000;
		}
	}

	private static String trim(String s) { return s == null ? "" : s.trim(); }

	/** A small text answer (release JSON, checksum file), at most maxBytes. */
	static byte[] fetch(Transport transport, String url, String accept, int maxBytes, Cancel cancel, LongSupplier now) throws UpdateException {
		try (Response response = open(transport, url, accept, cancel, now)) {
			if (response.length() > maxBytes) throw new UpdateException(Problem.BAD_RELEASE);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			try (InputStream in = response.body()) {
				if (in == null) throw new UpdateException(Problem.NETWORK);
				int n;
				while ((n = in.read(buffer)) > 0) {
					cancel.check();
					if (out.size() + n > maxBytes) throw new UpdateException(Problem.BAD_RELEASE);
					out.write(buffer, 0, n);
				}
			} catch (IOException e) {
				throw failure(e, cancel);
			}
			cancel.check();
			if (response.length() >= 0 && out.size() != response.length()) throw new UpdateException(Problem.INCOMPLETE);
			return out.toByteArray();
		} finally {
			cancel.open = null;
		}
	}

	static String text(byte[] data) { return new String(data, StandardCharsets.UTF_8); }

	/**
	 * Streams the asset into part (created anew), checking free space first, the announced length and
	 * the exact size, and returns the SHA-256 (lower-case hex) of what was written. Any failure or a
	 * cancel deletes part.
	 */
	static String download(Transport transport, TagForce3Update.Asset asset, File part, LongSupplier freeSpace,
			Progress progress, Cancel cancel, LongSupplier now) throws UpdateException {
		boolean done = false;
		try {
			if (freeSpace.getAsLong() < TagForce3Update.spaceNeeded(asset.size)) throw new UpdateException(Problem.NO_SPACE, asset.size, null);
			try (Response response = open(transport, asset.url, "application/octet-stream", cancel, now)) {
				if (response.length() >= 0 && response.length() != asset.size) throw new UpdateException(Problem.INCOMPLETE);
				MessageDigest sha = sha256();
				long written = 0, reported = -1;
				byte[] buffer = new byte[BUFFER];
				try (InputStream in = response.body(); OutputStream out = new FileOutputStream(part, false)) {
					if (in == null) throw new UpdateException(Problem.NETWORK);
					int n;
					progress.update(0, asset.size);
					while ((n = in.read(buffer)) > 0) {
						cancel.check();
						if (written + n > asset.size) throw new UpdateException(Problem.INCOMPLETE);
						out.write(buffer, 0, n);
						sha.update(buffer, 0, n);
						written += n;
						if (written * 100 / asset.size != reported) {
							reported = written * 100 / asset.size;
							progress.update(written, asset.size);
						}
					}
					out.flush();
					if (out instanceof FileOutputStream file) file.getFD().sync();
				} catch (IOException e) {
					throw failure(e, cancel);
				}
				cancel.check();
				if (written != asset.size) throw new UpdateException(Problem.INCOMPLETE);
				done = true;
				return hex(sha.digest());
			}
		} finally {
			cancel.open = null;
			if (!done) part.delete();
		}
	}

	/** SHA-256 of a file, streamed; cancel stops it. */
	static String sha256(File file, Cancel cancel) throws IOException, UpdateException {
		MessageDigest sha = sha256();
		byte[] buffer = new byte[BUFFER];
		try (InputStream in = new java.io.FileInputStream(file)) {
			int n;
			while ((n = in.read(buffer)) > 0) {
				cancel.check();
				sha.update(buffer, 0, n);
			}
		}
		return hex(sha.digest());
	}

	/** ABIs with native libraries in the APK (lib/<abi>/<name>.so); a damaged archive throws BROKEN_APK. */
	static Set<String> abis(File apk) throws UpdateException {
		Set<String> abis = new HashSet<>();
		try (ZipFile zip = new ZipFile(apk)) {
			Enumeration<? extends ZipEntry> entries = zip.entries();
			while (entries.hasMoreElements()) {
				String name = entries.nextElement().getName();
				if (name.startsWith("lib/") && name.endsWith(".so") && name.indexOf('/', 4) > 4) {
					abis.add(name.substring(4, name.indexOf('/', 4)));
				}
			}
		} catch (IOException | RuntimeException e) {
			throw new UpdateException(Problem.BROKEN_APK, 0, e);
		}
		return abis;
	}

	static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	static String hex(byte[] bytes) {
		StringBuilder b = new StringBuilder(bytes.length * 2);
		for (byte x : bytes) b.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
		return b.toString();
	}

	/** Network failures: a cancel wins, then time-outs, TLS problems and everything else as "no connection". */
	static UpdateException failure(IOException e, Cancel cancel) {
		if (cancel.cancelled()) return new UpdateException(Problem.CANCELLED, 0, e);
		if (e instanceof SocketTimeoutException || e instanceof InterruptedIOException) return new UpdateException(Problem.TIMEOUT, 0, e);
		if (e instanceof SSLException) return new UpdateException(Problem.TLS, 0, e);
		return new UpdateException(Problem.NETWORK, 0, e);
	}
}
