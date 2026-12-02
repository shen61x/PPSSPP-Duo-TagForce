// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.duo.games.tagforce;

/** Collects large metadata reads in small chunks without retaining a second copy for card art. */
final class TagForce3Read {
	static final int CHUNK_SIZE = 256 * 1024;
	private static final int MAX_FAILURES = 3;
	enum Failure { IO, CONTENT, WORKER }
	interface Task<T> { T run(); }
	interface Result<T> { void deliver(T data, Failure failure); }

	/** A new mount invalidates even an image reopened at the identical path. */
	record DiscKey(String path, String version, long generation) {}

	final String path;
	final int offset, size;
	private final byte[] buffer;
	private int position;
	private int failures;
	private long retryAt;

	TagForce3Read(String path, int offset, int size) {
		this.path = path;
		this.offset = offset;
		this.size = size;
		buffer = size > CHUNK_SIZE ? new byte[size] : null;
	}

	boolean matches(String file, int start, int length) {
		return path.equals(file) && offset == start && size == length;
	}

	int nextOffset() { return offset + position; }
	int nextSize() { return Math.min(CHUNK_SIZE, size - position); }
	boolean awaitingRetry() { return failures != 0; }
	boolean canTry(long now) { return failures < MAX_FAILURES && now >= retryAt; }

	/** An accepted chunk re-arms the budget. Rejections and short reads count together. */
	boolean retry(long now) {
		if (++failures >= MAX_FAILURES) return false;
		retryAt = now + (250L << (failures - 1));
		return true;
	}

	byte[] accept(byte[] chunk) {
		if (nextSize() == 0 || chunk.length != nextSize()) throw new IllegalArgumentException("Unvollständiger Disc-Block");
		failures = 0;
		retryAt = 0;
		if (buffer != null) System.arraycopy(chunk, 0, buffer, position, chunk.length);
		position += chunk.length;
		return position == size ? (buffer != null ? buffer : chunk) : null;
	}

	static <T> void decode(Task<T> task, Result<T> done) {
		T data = null;
		Failure failure = Failure.WORKER;
		try {
			data = task.run();
			failure = data == null ? Failure.CONTENT : null;
		} catch (IllegalArgumentException e) {
			failure = Failure.CONTENT;
		} catch (RuntimeException | OutOfMemoryError e) {
			failure = Failure.WORKER;
		} finally {
			done.deliver(data, failure);
		}
	}
}
