(() => {
    const field = document.getElementById('audio-config');
    const primary = document.getElementById('mp3filename');
    const alternate = document.getElementById('mp3filename2');
    const status = document.getElementById('audio-config-status');
    const suggestions = document.getElementById('audio-config-templates');
    const single = document.getElementById('audio-config-template');
    const multiple = document.getElementById('audio-config-parts-template');
    const singlePreview = single.querySelector('code');
    const multiplePreview = multiple.querySelector('code');
    let filename = null;
    let cancelProbe = null;

    function showStatus(message) {
        status.textContent = message;
        status.hidden = !message;
    }

    function showTemplates(end) {
        const midpoint = end === null ? null : Math.round(end * 500) / 1000;
        singlePreview.textContent = `{"repeat": {"start": 0, "end": ${end}, "crossfade": 0}}`;
        multiplePreview.textContent = `{"repeat": {"parts": [{"start": 0, "end": ${midpoint}, "crossfade": 0}, {"start": ${midpoint}, "end": ${end}, "crossfade": 0}]}}`;
        suggestions.hidden = false;
        showStatus(end === null ? 'Enter the missing times in seconds.' : '');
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
            showTemplates(end);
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
        suggestions.hidden = true;
        showStatus('');
        if (selected === null) return;

        if (!/^[^/\\]+\.mp3$/i.test(selected)) {
            showTemplates(null);
            return;
        }
        showStatus('Reading MP3 duration…');
        cancelProbe = probeDuration(selected);
    }

    function insertTemplate(template) {
        const missingTime = template.indexOf('null');
        field.value = template;
        field.focus();
        if (missingTime !== -1) field.setSelectionRange(missingTime, missingTime + 4);
        field.dispatchEvent(new Event('input', { bubbles: true }));
    }

    single.addEventListener('click', () => insertTemplate(singlePreview.textContent));
    multiple.addEventListener('click', () => insertTemplate(multiplePreview.textContent));

    field.addEventListener('input', updateSuggestion);
    field.addEventListener('focus', updateSuggestion);
    for (const input of [primary, alternate]) {
        input.addEventListener('input', updateSuggestion);
        input.addEventListener('change', updateSuggestion);
    }
    updateSuggestion();
})();
