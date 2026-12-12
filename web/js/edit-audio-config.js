(() => {
    const field = document.getElementById('audio-config');
    const primary = document.getElementById('mp3filename');
    const alternate = document.getElementById('mp3filename2');
    const status = document.getElementById('audio-config-status');
    const insert = document.getElementById('audio-config-template');
    const preview = insert.querySelector('code');
    let filename = null;
    let cancelProbe = null;

    function showStatus(message) {
        status.textContent = message;
        status.hidden = !message;
    }

    function showTemplate(end) {
        preview.textContent = `{"repeat": {"start": 0, "end": ${end}, "crossfade": 0}}`;
        insert.hidden = false;
        showStatus(end === null ? 'Enter the end time in seconds.' : '');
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
            showTemplate(end);
        }

        audio.onloadedmetadata = () => {
            const duration = audio.duration;
            const end = Number.isFinite(duration) ? Math.round(duration * 1000) / 1000 : 0;
            finish(end > 0 ? end : null);
        };
        audio.onerror = () => finish(null);
        audio.src = '../audio/songs/' + encodeURIComponent(name);
        return cancel;
    }

    function updateSuggestion() {
        const prefix = field.value.trim().match(/^\{\s*"?([a-z]+)"?$/i)?.[1];
        const wantsRepeat = prefix && 'repeat'.startsWith(prefix.toLowerCase());
        const selected = wantsRepeat ? (primary.value.trim() || alternate.value.trim()) : null;
        if (selected === filename) return;

        cancelProbe?.();
        cancelProbe = null;
        filename = selected;
        insert.hidden = true;
        showStatus('');
        if (selected === null) return;

        if (!/^[^/\\]+\.mp3$/i.test(selected)) {
            showTemplate(null);
            return;
        }
        showStatus('Reading MP3 duration…');
        cancelProbe = probeDuration(selected);
    }

    insert.addEventListener('click', () => {
        const template = preview.textContent;
        const missingEnd = template.indexOf('null');
        field.value = template;
        field.focus();
        if (missingEnd !== -1) field.setSelectionRange(missingEnd, missingEnd + 4);
        field.dispatchEvent(new Event('input', { bubbles: true }));
    });

    field.addEventListener('input', updateSuggestion);
    field.addEventListener('focus', updateSuggestion);
    for (const input of [primary, alternate]) {
        input.addEventListener('input', updateSuggestion);
        input.addEventListener('change', updateSuggestion);
    }
    updateSuggestion();
})();
