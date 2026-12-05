let searchAbortController = new AbortController(); // Create a controller
let searchTimeout = null;
let currentSong = null;
let lastSearchResults = [];
let chordSheetResizeObserver;
let favoriteListActive = false;

function getAdminModule() {
	if (typeof window === "undefined") {
		return null;
	}

	return window.songbookAdmin || null;
}

function isAdminView() {
	return typeof document !== "undefined"
		&& document.body
		&& document.body.classList
		&& document.body.classList.contains("admin-view");
}

// functions related to song search
function songSearchUrl(query) {
	const path = isAdminView() ? "/admin/search.php" : "/search.php";
	return path + "?q=" + encodeURIComponent(query);
}

async function fetchSongs(query, signal) {
	const body = new URLSearchParams();
	if (isAdminView()) body.set("include_hidden", "1");
	const response = await fetch(songSearchUrl(query), { method: "POST", body, signal });
	if (!response.ok) throw new Error("Song search failed");
	return response.json();
}

function searchSongs(inputquery = null) {
	clearTimeout(searchTimeout); // Reset timeout on every keypress

	let query = inputquery == null ? document.getElementById("searchBox").value.trim() : inputquery;
	if (query === "") {
		query = "*";
	}

	if (query === "*") {
		performSearch(query);
	}
	else {
		searchTimeout = setTimeout(() => {
			performSearch(query); // Call the async function inside setTimeout
		}, 200); // Trigger search 100ms after typing stops
	}
}

async function performSearch(query) {
	// Abort the previous fetch request
	searchAbortController.abort();

	// Create a new AbortController for the current request
	searchAbortController = new AbortController();
	const signal = searchAbortController.signal;

	try {
		displayResult(await fetchSongs(query, signal));
	}
	catch (err) {
		if (err.name === "AbortError") {
			console.log("Previous request aborted");
		}
		else {
			console.error("Fetch error:", err);
		}
	}
}

function displayResult(songs) {
	lastSearchResults = Array.isArray(songs) ? songs : [];
	let displaySongs = lastSearchResults;
	const hasCurrentSong = currentSong && lastSearchResults.some(song => song.id === currentSong.id);

	if (currentSong && !hasCurrentSong && !favoriteListActive) {
		displaySongs = [currentSong, ...lastSearchResults];
	}

	let tableHTML = "";
	displaySongs.forEach((song, index) => {
		const language = texts[userLang];
		if (song.unavailable) {
			tableHTML += `<tr><td>${song.id}</td><td data-favorite-title="${index}"></td>
				<td class="author-col"></td><td>${language.favoriteSongUnavailable}</td></tr>`;
			return;
		}
		const adminModule = getAdminModule();
		const adminActions = adminModule && typeof adminModule.renderActionButtons === "function"
			? adminModule.renderActionButtons(song)
			: "";
		const isCurrentSong = currentSong && song.id === currentSong.id;
		const hasChordMarkup = Number(song.has_chordmarkup) === 1;
		tableHTML += `
                        <tr class="${isCurrentSong ? "playing-row" : ""}">
                                <td><a href="/?q=${song.id}" class="unformatted-link" target="_blank">${song.id}</a></td>
                                <td ${song.favoriteEntry?.customTitle ? `data-favorite-title="${index}"` : ""}>${song.title}</td>
                                <td class="author-col">${formatAuthors(song.author || "")}</td>
                                <td class="actions">
                                        <div class="actions-container">
                                                ${adminActions}
                                                <img src="/img/text2.png" alt="View Lyrics" class="icon-btn" onclick="showLyrics('${song.id}', '${song.title}')">
                                                ${song.tabfilename || hasChordMarkup ? `
                                                    <button type="button" class="chord-sheet-button" data-chord-index="${index}" aria-label="${language.viewChords}">
                                                        <img src="/img/chords2.png" alt="" class="icon-btn">
                                                    </button>` : ""}
								${song.mp3filename ? `
									${isCurrentSong
										? `<img src="/img/stop2.svg" alt="Stop Audio" class="icon-btn" onclick="stopAudio()">`
										: `<img src="/img/play2.png" alt="Play Audio" class="icon-btn"
										     onclick="playAudio('${song.mp3filename}',
						                        '${song.mp3filename2 ? song.mp3filename2 : ''}', 
													'${song.id}', 
						                        '${song.title}', 
						                        '${song.author ? song.author : ''}', 
						                        '${song.tabfilename ? song.tabfilename.replace('.txt', '.jpg') : ''}',
						                        ${hasChordMarkup})">`}
						` : ""}
					</div>
				</td>
			</tr>
		`;
	});

	const results = document.getElementById("results");
	results.innerHTML = tableHTML;
	results.querySelectorAll("[data-favorite-title]").forEach(cell => {
		const song = displaySongs[Number(cell.dataset.favoriteTitle)];
		cell.textContent = song.favoriteEntry.customTitle || song.id;
	});
	results.querySelectorAll("[data-chord-index]").forEach(button => {
		button.addEventListener("click", () => {
			showChords(displaySongs[Number(button.dataset.chordIndex)]);
		});
	});
}

function toggleClearButton() {
	const searchBox = document.getElementById("searchBox");
	const clearButton = document.getElementById("clearButton");

	if (!clearButton || !searchBox) {
		return;
	}

	clearButton.classList.add("visible"); // Button always visible

	const hasValue = searchBox.value.length > 0;
	const adminModule = getAdminModule();

	if (adminModule && typeof adminModule.updateClearButton === "function") {
		const handled = adminModule.updateClearButton(clearButton, hasValue);
		if (handled) {
			return;
		}
	}

	if (hasValue) {
		clearButton.textContent = "✕";
		clearButton.onclick = clearSearch;
		clearButton.title = "Clear search";
		clearButton.setAttribute("aria-label", "Clear search");
	} else {
		clearButton.textContent = "\uD83D\uDD00"; // Shuffle icon
		clearButton.onclick = shuffleSongs;
		clearButton.title = "Shuffle songs";
		clearButton.setAttribute("aria-label", "Shuffle songs");
	}
}

function clearSearch() {
	let searchBox = document.getElementById("searchBox");
	searchBox.value = ""; // Clear input field
	toggleClearButton();
	document.getElementById("searchBox").focus();
	searchSongs(); // Trigger search update
}

function shuffleSongs() {
	clearTimeout(searchTimeout);
	performSearch("@@shuffle@@");
}


function parseAuthorParts(authorStr) {
        if (!authorStr || !authorStr.trim()) {
                return [];
        }

        const parts = authorStr.split(',');

        return parts.map((rawPart, index) => {
                let trimmed = rawPart.trim();
                let useAmpersand = false;

                if (trimmed.endsWith('&')) {
                        useAmpersand = true;
                        trimmed = trimmed.slice(0, -1).trimEnd();
                }

                return {
                        value: trimmed,
                        separator: index < parts.length - 1 ? (useAmpersand ? ' & ' : ', ') : ''
                };
        });
}

if (typeof window !== "undefined") {
        window.parseAuthorParts = parseAuthorParts;
}

function formatAuthors(authorStr) {
        const authorParts = parseAuthorParts(authorStr);

        return authorParts
                .map((part) => {
                        const urlMatch = part.value.match(/^(.+?)\s*\[(https?:\/\/)?([^\]]+)\]$/);
                        if (urlMatch) {
                                const name = urlMatch[1].trim();
                                const url = (urlMatch[2] ? urlMatch[2] : "https://") + urlMatch[3].trim();
                                return `<a href="${url}" target="_blank" rel="noopener noreferrer">${name}</a>${part.separator}`;
                        }

                        // Just a name
                        return `${part.value}${part.separator}`;
                })
                .join('');
}

// functions related to audio popup

function playAudio(mp3filename1, mp3filename2 = "", id = "", title = "", author = "", imageFilename = "", hasChordMarkup = false) {
	if (!mp3filename1) return;

	currentSong = {
		id,
		title,
		author,
		tabfilename: imageFilename,
		has_chordmarkup: hasChordMarkup,
		mp3filename: mp3filename1,
		mp3filename2: mp3filename2 || "",
		mp3files: [mp3filename1, mp3filename2].filter(Boolean),
		currentIndex: 0
	};

	renderAudioPlayer();
	displayResult(lastSearchResults);
}

function renderAudioPlayer() {
	const audioSection = document.getElementById("audio-player-section");
	const audioPlayer = document.getElementById("audio-player");

	if (!audioSection || !audioPlayer) {
		return;
	}

	if (!currentSong) {
		audioSection.classList.add("hidden");
		audioPlayer.innerHTML = "";
		return;
	}

	const { mp3files, currentIndex } = currentSong;
	const audioFilename = mp3files[currentIndex];
	const isNarrowScreen = window.matchMedia("(max-width: 600px)").matches;
	const controlsList = isNarrowScreen ? 'controlslist="nodownload noplaybackrate noremoteplayback"' : 'controlslist="noremoteplayback"';

	let audioHTML = `
        <div class="audio-player-row">
            <audio id="audio-player-element" controls autoplay ${controlsList} disablepictureinpicture>
                <source src="/audio/songs/${encodeURIComponent(audioFilename)}" type="audio/mpeg">
                Your browser does not support the audio element.
            </audio>
            <div class="audio-player-controls">
    `;
	if (mp3files.length > 1) {
		audioHTML += `
			<button class="audio-control-btn" id="next-track-btn" onclick="playNextTrack()" aria-label="Next track">
				<img src="/img/next2.svg" alt="Next Track">
			</button>
		`;
	}
	audioHTML += `
				<button class="audio-control-btn" id="stop-track-btn" onclick="stopAudio()" aria-label="Stop">
					<img src="/img/stop2.svg" alt="Stop">
				</button>
            </div>
        </div>
    `;

	audioPlayer.innerHTML = audioHTML;
	audioSection.classList.remove("hidden");

	setTimeout(() => {
		const audioElement = document.getElementById("audio-player-element");
		if (audioElement) {
			audioElement.play();
		}
	}, 100);
}

function playNextTrack() {
	if (!currentSong || currentSong.mp3files.length < 2) {
		return;
	}

	currentSong.currentIndex = (currentSong.currentIndex + 1) % currentSong.mp3files.length;
	renderAudioPlayer();
}

function stopAudio() {
	const audioElement = document.getElementById("audio-player-element");
	if (audioElement) {
		audioElement.pause();
		audioElement.currentTime = 0;
	}

	currentSong = null;
	renderAudioPlayer();
	displayResult(lastSearchResults);
}

const lyricsResizeObservers = new Map();

function showLyrics(id, title, popupid = 'popup') {
	fetch(songSearchUrl(id))
		.then(response => response.json())
		.then(songs => {
			lyricsResizeObservers.get(popupid)?.disconnect();
			lyricsResizeObservers.delete(popupid);

			if (!songs || songs.length === 0 || !songs[0].lyrics) {
				document.getElementById(popupid + "-body").innerHTML = `<h2>${title}</h2><p>No lyrics available.</p>`;
			} else {
				document.getElementById(popupid + "-body").innerHTML = `
                    <div class="lyrics-popup-content">
                        <div class="lyrics-controls">
                        <div class="viewer-toolbar font-controls" id="font-controls">
							<div class="control-btn-grp">
	                            <button class="control-btn" onclick="adjustFontSize(0.8696)">A-</button>
	                            <button class="control-btn" onclick="adjustFontSize(1.15)">A+</button>
							</div>
							<div class="control-btn-grp">
								<button class="control-btn" onclick="adjustLineSpacing(-0.1)">
								    <svg width="24" height="24" viewBox="0 0 24 24" fill="black" xmlns="http://www.w3.org/2000/svg">
								        <path d="M12 10L8 4H16L12 10Z M12 14L16 20H8L12 14Z"/>
								    </svg>
								</button>
								<button class="control-btn" onclick="adjustLineSpacing(0.1)">
								    <svg width="24" height="24" viewBox="0 0 24 24" fill="black" xmlns="http://www.w3.org/2000/svg">
								        <path d="M12 3L8 9H16L12 3Z M12 21L8 15H16L12 21Z"/>
								    </svg>
								</button>
							</div>
							<div class="control-btn-grp">
								<button class="control-btn" id="toggle-align-btn" onclick="toggleTextAlignment()">
								    <svg id="toggle-align-icon" width="24" height="24" viewBox="0 0 24 24" fill="black" xmlns="http://www.w3.org/2000/svg">
								        <path d="M7 6h10M5 12h14M8 18h8" stroke="var(--text-color)" stroke-width="2" stroke-linecap="round"/>
								    </svg>
								</button>
							</div>
                        </div>
                        </div>
                        <div class="lyrics-content" id="lyrics-content" tabindex="0" aria-keyshortcuts="Enter Space"><div class="lyrics-text"></div></div>
                    </div>
                `;

			}

			document.getElementById(popupid).style.display = "flex";
			document.body.classList.add("no-scroll"); // Disable main page scrolling

			const viewer = document.querySelector(`#${popupid}-body .lyrics-popup-content`);
			if (viewer) {
				addMeaningsButton(viewer.querySelector(".font-controls"), songs[0].meanings);
				setupLyricsControls(viewer);
				lyricsResizeObservers.set(popupid, observeLyricsLayout(viewer, songs[0]));
			}
			enterFullscreen();
		});
}

function addLyricsPagingControls(controls, pagedLyrics, onPageChange) {
	const pages = pagedLyrics?.split("|").map(page => page.trim()) ?? [];
	if (!pages.some(Boolean)) return;

	const language = texts[userLang];
	const group = document.createElement("div");
	group.className = "lyrics-page-controls";
	group.setAttribute("role", "group");
	group.setAttribute("aria-label", language.lyricsPages);

	let selectedButton;
	[null, ...pages].forEach((page, index) => {
		const button = document.createElement("button");
		button.type = "button";
		button.className = "control-btn";
		const circledNumber = index === 0 ? 0x24ea : 0x245f + index;
		button.textContent = index <= 20 ? String.fromCodePoint(circledNumber) : String(index);
		button.title = index === 0 ? language.fullLyrics : language.lyricsPage(index);
		button.setAttribute("aria-label", button.title);
		button.setAttribute("aria-controls", "lyrics-content");
		button.setAttribute("aria-pressed", String(index === 0));
		if (index === 0) selectedButton = button;

		button.addEventListener("click", () => {
			if (selectedButton === button) return;
			selectedButton.setAttribute("aria-pressed", "false");
			button.setAttribute("aria-pressed", "true");
			selectedButton = button;
			onPageChange(page);
		});
		group.append(button);
	});

	controls.append(group);
}

function addMeaningsButton(toolbar, meanings) {
	if (!meanings?.length) return;
	const button = document.createElement("button");
	button.type = "button";
	button.className = "control-btn meanings-control";
	button.id = "show-meanings-btn";
	button.title = texts[userLang].songMeanings;
	button.setAttribute("aria-label", button.title);
	button.innerHTML = `<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
		<circle cx="12" cy="12" r="10" stroke="currentColor" fill="none"/>
		<path d="M12 11v6" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
		<circle cx="12" cy="7" r="1"/>
	</svg>`;
	button.addEventListener("click", () => showMeanings(meanings));
	toolbar.append(button);
}

function showMeanings(meanings) {
	let content = '';

	meanings.forEach(meaning => {
		content += `<h3>${meaning.title}</h3>`;
		content += `<p>${meaning.meaning.replace(/\n/g, '<br>')}</p>`;
	});

	document.getElementById('modal-content').innerHTML = content;
	document.getElementById('modal-main').style.display = 'block';
}

function observeLyricsLayout(viewer, song) {
	const lyrics = viewer.querySelector(".lyrics-content");
	const text = lyrics.querySelector(".lyrics-text");
	const controls = viewer.querySelector(".lyrics-controls");
	const alignIcon = viewer.querySelector("#toggle-align-icon");
	const onMobile = /Mobi|Android|iPhone|iPad|iPod/i.test(navigator.userAgent);
	const landscapeQuery = window.matchMedia("(orientation: landscape)");
	let wasLandscape;
	let selectedPage = null;

	function render() {
		const useShortLyrics = landscapeQuery.matches && onMobile && song.lyrics_short?.trim();
		const source = selectedPage ?? (useShortLyrics ? song.lyrics_short : song.lyrics);
		const lines = source.replaceAll("|", "").split(/\r\n?|\n/);
		const content = document.createDocumentFragment();
		lines.forEach((line, index) => {
			if (index > 0) content.append(document.createElement("br"));
			content.append(line);
		});
		text.replaceChildren(content);
		lyrics.scrollTop = 0;
		lyrics.scrollLeft = 0;
	}

	function update() {
		const landscape = landscapeQuery.matches;
		if (landscape !== wasLandscape) {
			wasLandscape = landscape;
			viewer.classList.toggle("lyrics-fit", landscape);
			setLyricsAlignment(lyrics, alignIcon, landscape);
			lyrics.style.removeProperty("font-size");
			lyrics.style.removeProperty("line-height");
			delete lyrics.dataset.manualSize;
			render();
		}
		if (!lyrics.dataset.manualSize) {
			fitLyrics(viewer, lyrics, text, landscape, controls.offsetHeight);
		}
	}

	addLyricsPagingControls(controls, song.lyrics_paged, page => {
		selectedPage = page;
		render();
		update();
	});

	const observer = new ResizeObserver(update);
	observer.observe(viewer);
	observer.observe(controls);
	update();
	return observer;
}

function fitLyrics(viewer, lyrics, text, landscape, controlsHeight) {
	if (!landscape) {
		lyrics.style.removeProperty("font-size");
		lyrics.style.removeProperty("line-height");
	}
	const sizingBox = landscape ? viewer : lyrics;
	const style = getComputedStyle(sizingBox);
	const width = sizingBox.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight) - 1;
	const height = viewer.clientHeight - controlsHeight - parseFloat(style.paddingTop) - parseFloat(style.paddingBottom) - 1;
	if (width <= 0 || height <= 0) return;

	const minFontSize = landscape ? 14 : parseFloat(style.fontSize);
	const minLineHeight = 1.02;
	const normalLineHeight = landscape ? 1.3 : parseFloat(style.lineHeight) / minFontSize;
	lyrics.style.lineHeight = minLineHeight;
	text.classList.add("lyrics-measuring");

	const originalWidth = text.getBoundingClientRect().width;
	if (landscape || (originalWidth > 0 && originalWidth < width)) {
		let low = Math.floor(minFontSize);
		let high = Math.max(low, Math.floor(landscape ? height : width));
		while (low < high) {
			const size = Math.ceil((low + high) / 2);
			lyrics.style.fontSize = size + "px";
			const bounds = text.getBoundingClientRect();
			if (bounds.width <= width && (!landscape || bounds.height <= height)) {
				low = size;
			} else {
				high = size - 1;
			}
		}
		lyrics.style.fontSize = Math.max(minFontSize, low) + "px";
	}

	text.classList.remove("lyrics-measuring");
	const textHeight = text.getBoundingClientRect().height;
	lyrics.style.lineHeight = Math.max(minLineHeight, Math.min(normalLineHeight, minLineHeight * height / textHeight));
}

function setupLyricsControls(viewer) {
	const lyrics = viewer.querySelector(".lyrics-content");
	const controls = viewer.querySelector(".lyrics-controls");

	function toggleControls() {
		viewer.classList.toggle("lyrics-controls-hidden");
	}

	viewer.addEventListener("click", event => {
		if (!controls.contains(event.target) && window.getSelection()?.isCollapsed !== false) {
			toggleControls();
		}
	});
	lyrics.addEventListener("keydown", event => {
		if (event.key !== "Enter" && event.key !== " ") return;
		event.preventDefault();
		if (!event.repeat) toggleControls();
	});
	lyrics.focus({ preventScroll: true });
}

function adjustFontSize(change) {
	const lyrics = document.getElementById("lyrics-content");
	if (!lyrics) return;

	const currentSize = parseFloat(getComputedStyle(lyrics).fontSize);
	lyrics.dataset.manualSize = "true";
	lyrics.style.fontSize = Math.max(10, Math.round(currentSize * change)) + "px";
}

function adjustLineSpacing(change) {
	const lyrics = document.getElementById("lyrics-content");
	if (!lyrics) return;

	const style = getComputedStyle(lyrics);
	const lineHeight = parseFloat(style.lineHeight) / parseFloat(style.fontSize);
	lyrics.dataset.manualSize = "true";
	lyrics.style.lineHeight = Math.max(1, lineHeight + change).toFixed(2);
}

function toggleTextAlignment() {
	const lyrics = document.getElementById("lyrics-content");
	const icon = document.getElementById("toggle-align-icon");
	if (!lyrics || !icon) return;

	setLyricsAlignment(lyrics, icon, !lyrics.classList.contains("text-centered"));
}

function setLyricsAlignment(lyrics, icon, centered) {
	lyrics.classList.toggle("text-centered", centered);
	const path = centered ? "M4 6h10M4 12h14M4 18h8" : "M7 6h10M5 12h14M8 18h8";
	icon.querySelector("path").setAttribute("d", path);
}

function autoRotateAndSizeImage() {
	const img = document.getElementById("popup-image");
	if (!img) return;

	// Determine if we need to rotate
	let isPortrait = window.innerHeight > window.innerWidth;
	let rotation = isPortrait ? 90 : 0;

	// Apply rotation first
	img.style.transform = `rotate(${rotation}deg)`;
	img.dataset.rotation = rotation; // Store rotation for touch interactions

	// Now apply correct sizing AFTER rotation
	setTimeout(() => {
		if (rotation === 90) {
			img.style.width = "100vh";  // Height becomes new width
			img.style.height = "100vw"; // Width becomes new height
		} else {
			img.style.width = "100vw";
			img.style.height = "100vh";
		}
		img.style.objectFit = "contain"; // Maintain aspect ratio
	}, 100);
}

async function showChords(song) {
	const popup = document.getElementById("popup");
	const body = document.getElementById("popup-body");
	let image;
	let status;
	if (Number(song.has_chordmarkup) === 1) {
		status = document.createElement("p");
		status.setAttribute("role", "status");
		status.textContent = texts[userLang].chordsLoading;
		body.replaceChildren(status);
		popup.style.display = "flex";
		document.body.classList.add("no-scroll");
		enterFullscreen();
	} else {
		image = showImage(song.tabfilename);
		if (!image) return;
	}

	let meanings;
	try {
		const response = await fetch(songSearchUrl(song.id), { cache: "no-store" });
		if (!response.ok) throw new Error("Chord sheet request failed");
		const [details] = await response.json();
		meanings = details?.meanings;
		if (image) {
			addImageMeanings(image, meanings);
			return;
		}
		if (!status.isConnected) return;
		const sheet = JSON.parse(details?.chordmarkup);
		const initialTransposition = song.favoriteEntry?.transposition ?? 0;
		const options = {
			importNotice: isAdminView() ? texts[userLang].chordParagraphsMissing : "",
			capoOverride: song.favoriteEntry?.capo ?? null
		};
		const viewport = renderChordSheet(transposeChordSheet(sheet, initialTransposition), options);
		let displayed = viewport;
		const controls = createChordTransposeControls(semitones => {
			const next = renderChordSheet(transposeChordSheet(sheet, semitones), options);
			const initialZoom = chordSheetResizeObserver.getZoom();
			const { scrollLeft, scrollTop } = displayed;
			chordSheetResizeObserver.disconnect();
			displayed.replaceWith(next);
			displayed = next;
			chordSheetResizeObserver = fitChordSheet(popup, displayed, { initialZoom, allowFocusMode: true });
			displayed.scrollTo(scrollLeft, scrollTop);
		}, initialTransposition);
		addMeaningsButton(controls, meanings);
		body.replaceChildren(viewport, controls);
		chordSheetResizeObserver?.disconnect();
		chordSheetResizeObserver = fitChordSheet(popup, viewport, { allowFocusMode: true });
		viewport.focus({ preventScroll: true });
	} catch (error) {
		if (!status?.isConnected) return;
		if (song.tabfilename) {
			addImageMeanings(showImage(song.tabfilename), meanings);
		} else {
			status.textContent = texts[userLang].chordsUnavailable;
		}
	}
}

function createChordTransposeControls(onTranspose, initialTransposition = 0) {
	const labels = texts[userLang];
	const controls = document.createElement("div");
	controls.className = "viewer-toolbar chord-transpose-controls";
	controls.setAttribute("role", "group");
	controls.setAttribute("aria-label", labels.chordControls);

	const reset = document.createElement("button");
	reset.type = "button";
	reset.className = "chord-transpose-reset";
	reset.title = labels.resetTransposition;
	reset.setAttribute("aria-live", "polite");

	let semitones = initialTransposition;
	function updateLabel() {
		const amount = semitones > 0 ? `+${semitones}` : String(semitones);
		reset.textContent = amount;
		reset.setAttribute("aria-label", `${labels.resetTransposition} (${labels.transposition}: ${amount})`);
	}
	function setTransposition(amount) {
		if (amount === semitones) return;
		semitones = amount;
		onTranspose(semitones);
		updateLabel();
	}
	updateLabel();
	reset.addEventListener("click", () => setTransposition(0));

	function button(step, label, path) {
		const control = document.createElement("button");
		control.type = "button";
		control.className = "control-btn";
		control.dataset.transposeStep = step;
		control.setAttribute("aria-label", label);
		control.title = label;
		control.innerHTML = `<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="${path}"/></svg>`;
		control.addEventListener("click", () => setTransposition(cycleChordTranspose(semitones, step)));
		return control;
	}
	controls.append(
		button(-7, labels.transposeFifthDown, "M5 6l2-2 5 5 5-5 2 2-7 7z M5 13l2-2 5 5 5-5 2 2-7 7z"),
		button(-1, labels.transposeDown, "M5 9l7 7 7-7z"),
		reset,
		button(1, labels.transposeUp, "M5 15l7-7 7 7z"),
		button(7, labels.transposeFifthUp, "M5 18l2 2 5-5 5 5 2-2-7-7z M5 11l2 2 5-5 5 5 2-2-7-7z")
	);
	return controls;
}

function addImageMeanings(image, meanings) {
	if (!image?.isConnected || !meanings?.length) return;
	const toolbar = document.createElement("div");
	toolbar.className = "viewer-toolbar";
	addMeaningsButton(toolbar, meanings);
	image.after(toolbar);
}

function showImage(tabfilename, popupid = 'popup') {
	if (!tabfilename) return;

	document.getElementById(popupid + "-body").innerHTML = `
         <img id="popup-image" src="/img/songs/${encodeURIComponent(tabfilename)}">
     `;
	document.getElementById(popupid).style.display = "flex";
	document.body.classList.add("no-scroll"); // Disable main page scrolling
	enterFullscreen();

	// Allow image to load first, then apply rotation, resizing, and touch interactions
	setTimeout(() => {
		autoRotateAndSizeImage();
		enableImageInteractions();
	}, 50);
	return document.getElementById("popup-image");
}

function enableImageInteractions() {
	const img = document.getElementById("popup-image");
	if (!img) return;
	let scale = 1; // Default zoom level
	let lastTouchDistance = 0;
	let isDragging = false;
	let startX = 0, startY = 0, translateX = 0, translateY = 0;

	// Store rotation angle (preserved during zoom & pan)
	let rotation = img.style.transform.includes("rotate(90deg)") ? 90 : 0;
	img.dataset.rotation = rotation; // Save rotation to dataset

	img.addEventListener("touchstart", (e) => {
		if (e.touches.length === 2) {
			lastTouchDistance = getTouchDistance(e.touches);
		} else if (e.touches.length === 1) {
			isDragging = true;
			startX = e.touches[0].clientX - translateX;
			startY = e.touches[0].clientY - translateY;
		}
	});

	img.addEventListener("touchmove", (e) => {
		if (e.touches.length === 2) {
			// Handle pinch-to-zoom
			e.preventDefault();
			const newDistance = getTouchDistance(e.touches);
			scale *= newDistance / lastTouchDistance;
			lastTouchDistance = newDistance;
		} else if (e.touches.length === 1 && isDragging) {
			// Handle panning (dragging)
			e.preventDefault();
			translateX = e.touches[0].clientX - startX;
			translateY = e.touches[0].clientY - startY;
		}

		// Apply transform with preserved rotation
		img.style.transform = `translate(${translateX}px, ${translateY}px) scale(${scale}) rotate(${rotation}deg)`;
	});

	img.addEventListener("touchend", () => {
		isDragging = false;
	});

	function getTouchDistance(touches) {
		const dx = touches[0].clientX - touches[1].clientX;
		const dy = touches[0].clientY - touches[1].clientY;
		return Math.sqrt(dx * dx + dy * dy);
	}
}

function enterFullscreen() {
	if (document.fullscreenElement) return;
	let elem = document.documentElement; // Fullscreen for the entire document

	if (elem.requestFullscreen) {
		elem.requestFullscreen().catch(() => {});
	} else if (elem.mozRequestFullScreen) { // Firefox
		elem.mozRequestFullScreen();
	} else if (elem.webkitRequestFullscreen) { // Chrome, Safari, Edge
		elem.webkitRequestFullscreen();
	} else if (elem.msRequestFullscreen) { // IE/Edge
		elem.msRequestFullscreen();
	}
}

function closePopup(id) {
	lyricsResizeObservers.get(id)?.disconnect();
	lyricsResizeObservers.delete(id);
	document.getElementById(id).style.display = "none";
	document.getElementById(id + "-body").innerHTML = "";

	if (id == "popup") {
		chordSheetResizeObserver?.disconnect();
		chordSheetResizeObserver = undefined;
		document.body.classList.remove("no-scroll"); // Re-enable main page scrolling after closing last popup
	}

	// Exit fullscreen mode when closing
	exitFullscreen();
}

function exitFullscreen() {
	if (document.fullscreenElement || document.mozFullScreenElement || document.webkitFullscreenElement) {
		if (document.exitFullscreen) {
			document.exitFullscreen();
		} else if (document.mozCancelFullScreen) { // Firefox
			document.mozCancelFullScreen();
		} else if (document.webkitExitFullscreen) { // Chrome, Safari, Edge
			document.webkitExitFullscreen();
		} else if (document.msExitFullscreen) { // IE/Edge
			document.msExitFullscreen();
		}
	}
}

// Close pop-up when pressing Escape key
document.addEventListener("keydown", function(event) {
	if (event.key === "Escape") {
		const openPopup = ["popup2", "popup"].find(id => document.getElementById(id).style.display !== "none");
		if (openPopup) closePopup(openPopup);
	}
});

// Function to get URL parameters
function getQueryParam(param) {
	let urlParams = new URLSearchParams(window.location.search);
	return urlParams.get(param) || "";
}

async function showFavoriteList(token) {
	clearTimeout(searchTimeout);
	searchAbortController.abort();
	searchAbortController = new AbortController();
	const { signal } = searchAbortController;
	const labels = texts[userLang];
	const view = document.getElementById("favorite-list-view");
	const heading = document.getElementById("favorite-list-heading");
	const importLink = document.getElementById("favorite-list-import");
	const status = document.getElementById("favorite-list-status");
	const list = decodeFavoriteList(token);
	view.hidden = false;
	heading.textContent = list?.name ?? labels.favoriteList;
	document.title = `${heading.textContent} – ${labels.heilsamelieder}`;
	document.getElementById("favorite-list-browse").textContent = labels.browseArchive;
	importLink.textContent = labels.importFavoriteList;
	importLink.hidden = !list;
	if (list) importLink.href = `songarchive://favorites/import#${token}`;
	else importLink.removeAttribute("href");
	displayResult([]);
	status.hidden = false;
	if (!list?.entries.length) {
		status.textContent = list ? labels.emptyFavoriteList : labels.invalidFavoriteList;
		return;
	}
	status.textContent = labels.favoriteListLoading;
	try {
		const publicIds = list.entries.map(entry => entry.id).filter(id => /^[0-9][0-9]{3}[A-Za-z]?$/.test(id));
		const songs = new Map();
		for (let index = 0; index < publicIds.length; index += 50) {
			const catalog = await fetchSongs(publicIds.slice(index, index + 50).join(","), signal);
			for (const song of catalog) songs.set(song.id, song);
		}
		if (signal.aborted) return;
		displayResult(list.entries.map(entry => ({
			id: entry.id,
			...songs.get(entry.id),
			favoriteEntry: entry,
			unavailable: !songs.has(entry.id)
		})));
		status.hidden = true;
	} catch {
		if (!signal.aborted) status.textContent = labels.favoriteListUnavailable;
	}
}

function showArchivePage() {
	const favoriteView = document.getElementById("favorite-list-view");
	if (favoriteView) {
		const prefix = "#favorites=";
		favoriteListActive = window.location.hash.startsWith(prefix);
		document.querySelector(".search-container").hidden = favoriteListActive;
		if (favoriteListActive) {
			showFavoriteList(window.location.hash.slice(prefix.length));
			return;
		}
		favoriteView.hidden = true;
		document.title = texts[userLang].heilsamelieder;
	}
	let query = getQueryParam("q"); // Get search term from URL
	document.getElementById("searchBox").value = query;
	toggleClearButton();
	performSearch(query || "*");
}

document.addEventListener("DOMContentLoaded", showArchivePage);
if (document.getElementById("favorite-list-view")) {
	window.addEventListener("hashchange", () => {
		if (favoriteListActive || window.location.hash.startsWith("#favorites=")) showArchivePage();
	});
}


// Define the text for English and German versions.
const texts = {
	en: {
		title: "Title",
		author: "Author(s)",
		actions: "Actions",
		impressum: "Imprint",
		searchBox: "Search...",
		heilsamelieder: "Circle Songs",
		viewChords: "View chords",
		chordControls: "Chord controls",
		songMeanings: "Song meanings",
		lyricsPages: "Lyrics pages",
		fullLyrics: "Full lyrics",
		lyricsPage: number => `Lyrics page ${number}`,
		transposition: "Transposition in semitones",
		resetTransposition: "Reset transposition",
		transposeDown: "Transpose down",
		transposeUp: "Transpose up",
		transposeFifthDown: "Transpose down a fifth (7 semitones)",
		transposeFifthUp: "Transpose up a fifth (7 semitones)",
		chordParagraphsMissing: "This import has no paragraph markers for some additional text. Reimport the song from Word to restore the spacing.",
		chordsLoading: "Loading chords…",
		chordsUnavailable: "Chords are unavailable.",
		favoriteList: "Favorite list",
		importFavoriteList: "Import in Android app",
		browseArchive: "Browse the archive",
		emptyFavoriteList: "This list is empty.",
		invalidFavoriteList: "This favorite list link is invalid or incomplete.",
		favoriteListLoading: "Loading songs…",
		favoriteListUnavailable: "The archive could not load these songs.",
		favoriteSongUnavailable: "Unavailable in the public archive"
	},
	de: {
		title: "Titel",
		author: "Urheber:innen",
		actions: "Aktionen",
		impressum: "Impressum",
		searchBox: "Suchen...",
		heilsamelieder: "Heilsame Lieder",
		viewChords: "Akkorde anzeigen",
		chordControls: "Akkordsteuerung",
		songMeanings: "Liedbedeutungen",
		lyricsPages: "Liedtextseiten",
		fullLyrics: "Vollständiger Liedtext",
		lyricsPage: number => `Liedtextseite ${number}`,
		transposition: "Transposition in Halbtönen",
		resetTransposition: "Transposition zurücksetzen",
		transposeDown: "Tiefer transponieren",
		transposeUp: "Höher transponieren",
		transposeFifthDown: "Um eine Quinte tiefer transponieren (7 Halbtöne)",
		transposeFifthUp: "Um eine Quinte höher transponieren (7 Halbtöne)",
		chordParagraphsMissing: "In diesem Import fehlen Absatzmarken für Zusatztext. Importiere das Lied erneut aus Word, um die Abstände wiederherzustellen.",
		chordsLoading: "Akkorde werden geladen …",
		chordsUnavailable: "Akkorde sind nicht verfügbar.",
		favoriteList: "Favoritenliste",
		importFavoriteList: "In Android-App importieren",
		browseArchive: "Archiv durchsuchen",
		emptyFavoriteList: "Diese Liste ist leer.",
		invalidFavoriteList: "Dieser Favoritenlisten-Link ist ungültig oder unvollständig.",
		favoriteListLoading: "Lieder werden geladen …",
		favoriteListUnavailable: "Diese Lieder konnten nicht geladen werden.",
		favoriteSongUnavailable: "Im öffentlichen Archiv nicht verfügbar"
	}
};

// Detect the browser language; default to English if not German.
const userLang = navigator.language.slice(0, 2) === 'de' ? 'de' : 'en';

// Update text content for each element based on the detected language.
document.getElementById("title").textContent = texts[userLang].title;
document.getElementById("author").textContent = texts[userLang].author;
document.getElementById("actions").textContent = texts[userLang].actions;
document.getElementById("impressum-link").textContent = texts[userLang].impressum;
document.getElementById("searchBox").placeholder = texts[userLang].searchBox;
document.getElementById("heilsame-lieder").textContent = texts[userLang].heilsamelieder;
document.title = texts[userLang].heilsamelieder;

// handle modal impressum

// Get the modal and related elements
const modal = document.getElementById('modal-main');
const openImpressumLink = document.getElementById('impressum-link');
const closeModalBtn = document.getElementById('close-modal');
const impressumContent = document.getElementById('modal-content');

function hideModal() {
	if (!modal) {
		return;
	}

	modal.style.display = 'none';

	if (impressumContent) {
		impressumContent.innerHTML = '';
	}

	if (modal.dataset) {
		delete modal.dataset.mode;
	}
}

// When the link is clicked, load the impressum.html file and display the modal
if (openImpressumLink) {
	openImpressumLink.addEventListener('click', function(event) {
		event.preventDefault();
		// Fetch the external impressum.html content
		fetch('/impressum.html')
			.then(response => {
				if (!response.ok) {
					throw new Error('Network response was not ok');
				}
				return response.text();
			})
			.then(data => {
				if (!impressumContent || !modal) {
					return;
				}
				// Insert the fetched content into the modal
				impressumContent.innerHTML = data;
				modal.dataset.mode = 'impressum';
				// Display the modal
				modal.style.display = 'block';
			})
			.catch(error => {
				if (impressumContent && modal) {
					impressumContent.innerHTML = '<p>Error loading content.</p>';
					modal.dataset.mode = 'impressum';
					modal.style.display = 'block';
				}
				console.error('Error fetching Impressum:', error);
			});
	});
}

// When the close button is clicked, hide the modal
if (closeModalBtn) {
	closeModalBtn.addEventListener('click', hideModal);
}

// Also hide the modal if the user clicks outside of the modal content
window.addEventListener('click', function(event) {
	if (modal && event.target === modal) {
		hideModal();
	}
});

let userAgent = navigator.userAgent || navigator.vendor || window.opera;
let linkElement = document.getElementById("androidapp-link");

if (/Android/i.test(userAgent)) {
	linkElement.style.display = "block"; // Show link
} else {
	linkElement.style.display = "none"; // Hide link
}

if (document.getElementById("clearButton")) {
	toggleClearButton();
}

if (typeof window !== "undefined") {
	window.songbookReady = true;

	if (typeof document !== "undefined") {
		let readyEvent = null;

		if (typeof window.CustomEvent === "function") {
			readyEvent = new CustomEvent("songbook:ready");
		} else if (document.createEvent) {
			readyEvent = document.createEvent("Event");
			readyEvent.initEvent("songbook:ready", true, true);
		}

		if (readyEvent) {
			document.dispatchEvent(readyEvent);
		}
	}
}
