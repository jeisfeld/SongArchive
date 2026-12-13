(() => {
    const field = document.getElementById('audio-config');
    const editor = field.closest('.form-group');
    const primary = document.getElementById('mp3filename');
    const alternate = document.getElementById('mp3filename2');
    const status = document.getElementById('audio-config-status');
    const suggestions = document.getElementById('audio-config-templates');
    const buttons = suggestions.querySelectorAll('[data-repeat-insert]');
    let filename = null;
    let cancelProbe = null;
    let durationMillis = null;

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
        if (!isObject(config) || (Object.hasOwn(config, 'repeat') && !isObject(config.repeat))) return null;
        return config;
    }

    function isMissing(repeat, kind) {
        if (kind === 'loop') return !Object.hasOwn(repeat, 'start') || !Object.hasOwn(repeat, 'end');
        return !Object.hasOwn(repeat, kind);
    }

    function updateButtons() {
        if (suggestions.hidden) return;
        const config = readConfig();
        let hasSuggestion = false;
        for (const button of buttons) {
            button.hidden = !config || !isMissing(config.repeat ?? {}, button.dataset.repeatInsert);
            button.disabled = cancelProbe !== null;
            hasSuggestion ||= !button.hidden;
        }
        if (!config) {
            showStatus('Complete the JSON object before inserting repeat settings.');
        } else if (hasSuggestion && cancelProbe) {
            showStatus('Reading MP3 duration…');
        } else {
            showStatus('');
        }
    }

    function probeDuration(name) {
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
            cancelProbe = null;
            durationMillis = end;
            updateButtons();
        }

        audio.onloadedmetadata = () => {
            const duration = audio.duration;
            const end = Number.isFinite(duration) ? Math.round(duration * 1000) : 0;
            finish(end > 0 ? end : null);
        };
        audio.onerror = () => finish(null);
        audio.src = '../audio/songs/' + encodeURIComponent(name);
        return cancel;
    }

    function updateDuration() {
        const selected = primary.value.trim() || alternate.value.trim();
        if (selected === filename) return;
        cancelProbe?.();
        filename = selected;
        durationMillis = null;
        cancelProbe = /^[^/\\]+\.mp3$/i.test(selected) ? probeDuration(selected) : null;
    }

    function repeatClosingBrace(source) {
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
            } else if (depth === 1 && JSON.parse(token) === 'repeat'
                && /^\s*:\s*\{/.test(source.slice(index + token.length))) {
                insideRepeat = true;
            }
        }
        return close;
    }

    function insertProperties(config, properties) {
        const source = field.value;
        const hasRepeat = Object.hasOwn(config, 'repeat');
        const target = hasRepeat ? config.repeat : config;
        const added = JSON.stringify(hasRepeat ? properties : { repeat: properties }).slice(1, -1);
        const separator = Object.keys(target).length ? ', ' : '';
        const close = hasRepeat ? repeatClosingBrace(source) : source.lastIndexOf('}');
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

    function insert(kind) {
        const config = readConfig();
        const repeat = config?.repeat ?? {};
        if (!config || !isMissing(repeat, kind)) return;

        if (kind === 'loop') {
            const loop = { start: 0, end: durationMillis === null ? null : durationMillis / 1000, crossfade: 1 };
            const missing = Object.entries(loop).filter(([key]) => !Object.hasOwn(repeat, key));
            insertProperties(config, Object.fromEntries(missing));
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
        insertProperties(config, { [kind]: parts });
    }

    for (const button of buttons) {
        // Keep focus in the editor even in browsers that do not focus buttons on mouse clicks.
        button.addEventListener('mousedown', event => event.preventDefault());
        button.addEventListener('click', () => insert(button.dataset.repeatInsert));
    }
    field.addEventListener('input', updateButtons);
    field.addEventListener('focus', () => {
        suggestions.hidden = false;
        updateDuration();
        updateButtons();
    });
    editor.addEventListener('focusout', event => {
        if (!editor.contains(event.relatedTarget)) suggestions.hidden = true;
    });
})();
