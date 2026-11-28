(() => {
	const input = document.getElementById("song-chordmarkup");
	if (!input) return;

	const preview = document.getElementById("chord-editor-preview");
	const previewStatus = document.getElementById("chord-preview-status");
	const importButton = document.getElementById("import-chord-sheet");
	const importStatus = document.getElementById("chord-import-status");
	let observer;
	let previewAssets;
	let previewTimer;
	let previewRequest = 0;

	function message(element, text) {
		element.textContent = text;
		element.hidden = !text;
	}

	function loadAsset(element) {
		return new Promise((resolve, reject) => {
			element.addEventListener("load", resolve, { once: true });
			element.addEventListener("error", reject, { once: true });
			document.head.append(element);
		});
	}

	function loadPreview() {
		if (!previewAssets) {
			const css = document.createElement("link");
			css.rel = "stylesheet";
			css.href = "/css/chord-sheet.css";
			const renderer = document.createElement("script");
			renderer.src = "/js/chord-sheet.js";
			previewAssets = Promise.all([loadAsset(css), loadAsset(renderer)]);
		}
		return previewAssets;
	}

	function showPlaceholder(text) {
		const placeholder = document.createElement("p");
		placeholder.textContent = text;
		preview.replaceChildren(placeholder);
	}

	async function renderPreview() {
		const request = ++previewRequest;
		observer?.disconnect();
		observer = undefined;
		const source = input.value.trim();
		if (source) {
			try {
				const sheet = JSON.parse(source);
				try {
					await loadPreview();
				} catch {
					if (request === previewRequest && source === input.value.trim()) {
						showPlaceholder("Could not load the chord preview files. Reload the editor to try again.");
						message(previewStatus, "");
					}
					return;
				}
				if (request !== previewRequest || source !== input.value.trim()) return;
				const viewport = renderChordSheet(sheet, { preview: true });
				preview.replaceChildren(viewport);
				observer = fitChordSheet(preview, viewport, { allowSideways: false });
				message(previewStatus, sheet.enabled === false ? "Chord text is disabled for viewers." : "");
				return;
			} catch {
				message(previewStatus, "Enter valid version 1 chord markup with at least one chord row.");
			}
		} else {
			message(previewStatus, "");
		}
		showPlaceholder(source ? "Preview unavailable." : "Add markup to see the landscape preview.");
	}

	function schedulePreview() {
		clearTimeout(previewTimer);
		previewTimer = setTimeout(renderPreview, 100);
	}

	input.addEventListener("input", schedulePreview);
	const visibility = new IntersectionObserver(entries => {
		if (entries.some(entry => entry.isIntersecting)) {
			visibility.disconnect();
			schedulePreview();
		}
	}, { rootMargin: "200px" });
	const observePreview = () => visibility.observe(preview);
	if (document.readyState === "complete") {
		observePreview();
	} else {
		window.addEventListener("load", observePreview, { once: true });
	}
	importButton.addEventListener("click", async () => {
		const previous = input.value;
		if (previous.trim() && !window.confirm("Replace the markup in the editor with the Word version?")) return;

		importButton.disabled = true;
		message(importStatus, "Extracting chord markup…");
		try {
			const response = await fetch("/admin/extract_chord_markup.php", {
				method: "POST",
				body: new URLSearchParams({ id: importButton.dataset.songId })
			});
			const { sheet, error, diagnostics } = await response.json().catch(() => {
				throw new Error(`The extraction endpoint returned an unreadable response (HTTP ${response.status}). Check the PHP error log.`);
			});
			if (!response.ok || !sheet) {
				throw new Error([error || "Could not extract the Word chord sheet.", ...(diagnostics ?? [])].join("\n"));
			}
			if (input.value !== previous) {
				message(importStatus, "The markup changed during extraction. Extract again to replace it.");
				return;
			}
			let wasDisabled = false;
			try {
				wasDisabled = JSON.parse(previous)?.enabled === false;
			} catch {
				// There is no enabled setting to carry over from an empty or invalid draft.
			}
			if (wasDisabled) sheet.enabled = false;
			input.value = JSON.stringify(sheet, null, 2);
			schedulePreview();
			message(importStatus, "Word markup loaded. Save the song to apply it.");
		} catch (error) {
			message(importStatus, error.message);
		} finally {
			importButton.disabled = false;
		}
	});
})();
