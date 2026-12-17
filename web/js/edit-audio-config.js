(() => {
    const field = document.getElementById('audio-config');
    const editor = field.closest('.form-group');
    const status = document.getElementById('audio-config-status');
    const suggestions = document.getElementById('audio-config-templates');
    const alternateSuggestions = document.getElementById('audio-config-alternate-templates');
    const buttons = suggestions.querySelectorAll('[data-repeat-key][data-repeat-kind]');
    const tracks = {
        repeat: { input: document.getElementById('mp3filename') },
        repeat2: { input: document.getElementById('mp3filename2') }
    };

    function showStatus(message) {
        status.textContent = message;
        status.hidden = !message;
    }

    function readConfig() {
        let config;
        try {
            config = JSON.parse(field.value.trim() || '{}');
        } catch {
            return null;
        }
        const isObject = value => value !== null && typeof value === 'object' && !Array.isArray(value);
        if (!isObject(config) || Object.keys(tracks).some(key => Object.hasOwn(config, key) && !isObject(config[key]))) {
            return null;
        }
        return config;
    }

    function isMissing(repeat, kind) {
        if (kind === 'loop') return !Object.hasOwn(repeat, 'start') || !Object.hasOwn(repeat, 'end');
        return !Object.hasOwn(repeat, kind);
    }

    function updateButtons() {
        if (suggestions.hidden) return;
        const config = readConfig();
        const hasAlternate = Boolean(tracks.repeat2.input.value.trim());
        alternateSuggestions.hidden = !hasAlternate;
        let isReading = false;
        for (const button of buttons) {
            const key = button.dataset.repeatKey;
            const track = tracks[key];
            const hasTrack = key === 'repeat2' ? hasAlternate : Boolean(track.filename) || !hasAlternate;
            button.hidden = !config || !hasTrack || !isMissing(config[key] ?? {}, button.dataset.repeatKind);
            button.disabled = Boolean(track.cancelProbe);
            isReading ||= !button.hidden && button.disabled;
        }
        if (!config) {
            showStatus('Complete the JSON object before inserting repeat settings.');
        } else if (isReading) {
            showStatus('Reading MP3 duration…');
        } else {
            showStatus('');
        }
    }

    function probeDuration(track) {
        const audio = new Audio();
        audio.preload = 'metadata';
        const timer = window.setTimeout(() => finish(null), 10_000);

        function cancel() {
            window.clearTimeout(timer);
            audio.onloadedmetadata = null;
            audio.onerror = null;
            audio.removeAttribute('src');
            audio.load();
        }

        function finish(end) {
            cancel();
            track.cancelProbe = null;
            track.durationMillis = end;
            updateButtons();
        }

        audio.onloadedmetadata = () => {
            const duration = audio.duration;
            const end = Number.isFinite(duration) ? Math.round(duration * 1000) : 0;
            finish(end > 0 ? end : null);
        };
        audio.onerror = () => finish(null);
        audio.src = '../audio/songs/' + encodeURIComponent(track.filename);
        return cancel;
    }

    function updateDuration(track) {
        const selected = track.input.value.trim();
        if (selected === track.filename) return;
        track.cancelProbe?.();
        track.filename = selected;
        track.durationMillis = null;
        track.cancelProbe = /^[^/\\]+\.mp3$/i.test(selected) ? probeDuration(track) : null;
    }

    function repeatClosingBrace(source, key) {
        // Scan only structural tokens so quoted braces and nested repeat keys are ignored.
        let depth = 0;
        let insideRepeat = false;
        let close;
        for (const { 0: token, index } of source.matchAll(/"(?:\\.|[^"\\])*"|[{}\[\]]/g)) {
            if (token === '{' || token === '[') {
                depth++;
            } else if (token === '}' || token === ']') {
                if (insideRepeat && depth === 2) {
                    close = index;
                    insideRepeat = false;
                }
                depth--;
            } else if (depth === 1 && JSON.parse(token) === key
                && /^\s*:\s*\{/.test(source.slice(index + token.length))) {
                insideRepeat = true;
            }
        }
        return close;
    }

    function insertProperties(config, key, properties) {
        const source = field.value;
        const hasRepeat = Object.hasOwn(config, key);
        const target = hasRepeat ? config[key] : config;
        const added = JSON.stringify(hasRepeat ? properties : { [key]: properties }).slice(1, -1);
        const separator = Object.keys(target).length ? ', ' : '';
        const close = hasRepeat ? repeatClosingBrace(source, key) : source.lastIndexOf('}');
        const insertAt = close === -1 ? 1 : source.slice(0, close).trimEnd().length;
        field.value = close === -1
            ? `{${added}}`
            : source.slice(0, insertAt) + separator + added + source.slice(insertAt);
        field.focus();
        field.dispatchEvent(new Event('input', { bubbles: true }));

        const start = insertAt + separator.length;
        const missing = added.indexOf('null');
        if (missing !== -1) {
            field.setSelectionRange(start + missing, start + missing + 4);
            showStatus('Enter the missing times in seconds.');
        } else {
            const end = start + added.length;
            field.setSelectionRange(end, end);
        }
    }

    function insert(key, kind) {
        const config = readConfig();
        const repeat = config?.[key] ?? {};
        const { durationMillis } = tracks[key];
        if (!config || !isMissing(repeat, kind) || (key === 'repeat2' && !tracks[key].input.value.trim())) return;

        if (kind === 'loop') {
            const loop = { start: 0, end: durationMillis === null ? null : durationMillis / 1000, crossfade: 1 };
            const missing = Object.entries(loop).filter(([key]) => !Object.hasOwn(repeat, key));
            insertProperties(config, key, Object.fromEntries(missing));
            return;
        }

        const answer = window.prompt('Number of parts', '2');
        if (answer === null) return;
        const count = Number(answer);
        const max = Math.min(durationMillis ?? Infinity, 1000);
        if (!Number.isInteger(count) || count < 1 || count > max) {
            showStatus(`Enter a whole number from 1 to ${max}.`);
            return;
        }

        const boundary = index => {
            if (index === 0) return 0;
            return durationMillis === null ? null : Math.round(durationMillis * (index / count)) / 1000;
        };
        const parts = Array.from({ length: count }, (_, index) => ({
            start: boundary(index), end: boundary(index + 1), crossfade: 1
        }));
        insertProperties(config, key, { [kind]: parts });
    }

    for (const button of buttons) {
        // Keep focus in the editor even in browsers that do not focus buttons on mouse clicks.
        button.addEventListener('mousedown', event => event.preventDefault());
        button.addEventListener('click', () => insert(button.dataset.repeatKey, button.dataset.repeatKind));
    }
    field.addEventListener('input', updateButtons);
    field.addEventListener('focus', () => {
        suggestions.hidden = false;
        Object.values(tracks).forEach(updateDuration);
        updateButtons();
    });
    editor.addEventListener('focusout', event => {
        if (!editor.contains(event.relatedTarget)) suggestions.hidden = true;
    });
})();
