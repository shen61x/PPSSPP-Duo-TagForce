// Copyright (c) 2026 TagForce-Duo contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.ppsspp.ppsspp.savedata;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.ppsspp.ppsspp.R;
import org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Localization;

/** Opened from the emulator main menu, while PSP savedata is idle. */
public final class TagForceSaveActivity extends Activity {
	private static final int OPEN_SAVE = 1, CREATE_SAVE = 2;
	private static final Executor TRANSFERS = Executors.newSingleThreadExecutor();
	private Context language;
	private String exportSlot;
	private Button importButton, exportButton;
	private TextView status;
	private boolean busy;

	@Override protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (savedInstanceState != null) exportSlot = savedInstanceState.getString("exportSlot");
		language = TagForce3Localization.context(this, getIntent().getStringExtra("tagforce_language"));
		setTitle(text(R.string.tagforce_transfer_title));
		LinearLayout panel = new LinearLayout(this);
		panel.setOrientation(LinearLayout.VERTICAL);
		int padding = Math.round(getResources().getDisplayMetrics().density * 24);
		panel.setPadding(padding, padding, padding, padding);
		importButton = addButton(panel, text(R.string.tagforce_transfer_import), () -> pick(OPEN_SAVE));
		exportButton = addButton(panel, text(R.string.tagforce_transfer_export), this::chooseSlot);
		status = new TextView(this);
		status.setText(text(R.string.tagforce_transfer_backup));
		status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
		panel.addView(status);
		setContentView(panel);
	}

	@Override protected void onSaveInstanceState(Bundle state) {
		super.onSaveInstanceState(state);
		state.putString("exportSlot", exportSlot);
	}

	private Button addButton(LinearLayout panel, String label, Runnable action) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> action.run());
		panel.addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		return button;
	}

	private void chooseSlot() {
		try {
			List<String> slots = TagForceSaveArchive.list(savedata());
			if (slots.isEmpty()) {
				status.setText(text(R.string.tagforce_transfer_empty));
				return;
			}
			new AlertDialog.Builder(this).setTitle(text(R.string.tagforce_transfer_choose))
				.setItems(slots.toArray(new String[0]), (dialog, selection) -> {
					exportSlot = slots.get(selection);
					pick(CREATE_SAVE);
				}).setNegativeButton(text(R.string.tagforce_cancel), null).show();
		} catch (IOException e) {
			status.setText(text(R.string.tagforce_transfer_list_error));
		}
	}

	@SuppressWarnings("deprecation")
	private void pick(int action) {
		Intent picker = new Intent(action == OPEN_SAVE ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
		picker.setType(action == OPEN_SAVE ? "*/*" : "application/zip");
		picker.addCategory(Intent.CATEGORY_OPENABLE);
		picker.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
		if (action == CREATE_SAVE) picker.putExtra(Intent.EXTRA_TITLE, exportSlot + ".zip");
		try {
			startActivityForResult(picker, action);
		} catch (ActivityNotFoundException e) {
			status.setText(text(R.string.tagforce_transfer_picker_error));
		}
	}

	@Override protected void onActivityResult(int request, int result, Intent data) {
		super.onActivityResult(request, result, data);
		if (request != OPEN_SAVE && request != CREATE_SAVE) return;
		String slot = exportSlot;
		exportSlot = null;
		if (result != RESULT_OK || data == null || data.getData() == null || busy) return;
		Uri uri = data.getData();
		if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) || (request == CREATE_SAVE && slot == null)) return;
		setBusy(true);
		status.setText(text(request == OPEN_SAVE ? R.string.tagforce_transfer_importing : R.string.tagforce_transfer_exporting));
		TRANSFERS.execute(() -> {
			String message;
			try {
				if (request == OPEN_SAVE) {
					try (InputStream input = getContentResolver().openInputStream(uri)) {
						if (input == null) throw new IOException("Datei ist nicht lesbar");
						message = language.getString(R.string.tagforce_transfer_imported, TagForceSaveArchive.read(input, getCacheDir().toPath(), savedata()));
					}
				} else {
					writeDocument(uri, slot);
					message = text(R.string.tagforce_transfer_exported);
				}
			} catch (FileAlreadyExistsException e) {
				message = text(R.string.tagforce_transfer_conflict);
			} catch (TagForceSaveArchive.InvalidSaveException | java.util.zip.ZipException e) {
				message = text(R.string.tagforce_transfer_invalid);
			} catch (IOException | RuntimeException e) {
				message = text(request == OPEN_SAVE ? R.string.tagforce_transfer_import_error : R.string.tagforce_transfer_export_error);
			}
			final String feedback = message;
			runOnUiThread(() -> {
				if (isDestroyed()) return;
				setBusy(false);
				status.setText(feedback);
			});
		});
	}

	private void writeDocument(Uri uri, String slot) throws IOException {
		Path archive = Files.createTempFile(getCacheDir().toPath(), "tf3-export-", ".zip");
		try {
			try (OutputStream staged = Files.newOutputStream(archive)) {
				TagForceSaveArchive.write(savedata(), slot, staged);
			}
			try (OutputStream document = getContentResolver().openOutputStream(uri, "w")) {
				if (document == null) throw new IOException("Datei ist nicht beschreibbar");
				Files.copy(archive, document);
			}
		} finally {
			Files.deleteIfExists(archive);
		}
	}

	private String text(int resource) { return language.getString(resource); }

	private Path savedata() {
		return getFilesDir().toPath().resolve("memstick/PSP/SAVEDATA");
	}

	private void setBusy(boolean active) {
		busy = active;
		importButton.setEnabled(!active);
		exportButton.setEnabled(!active);
	}
}
