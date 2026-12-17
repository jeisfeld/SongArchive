import { expect, test } from '@playwright/test';
import { fileURLToPath } from 'node:url';

const credentials = { username: 'fixture', password: 'fixture-password' };
const publicSongIds = ['4000', '3000', '2000', '1000', '0012a', '0011', '0010', '5000', '6000'];

function resultIds(page) {
    return page.locator('#results tr td:first-child a');
}

async function search(request, query, options = {}) {
    const response = await request.get('/search.php', { params: { q: query }, ...options });
    expect(response.status()).toBe(200);
    return response.json();
}

test('the public site advertises a standalone web app with Home Screen icons', async ({ page, request }) => {
    await page.goto('/?q=0012a');
    const manifestLink = page.locator('link[rel="manifest"]');
    const touchIcon = page.locator('link[rel="apple-touch-icon"]');
    await expect(manifestLink).toHaveAttribute('href', '/manifest.webmanifest');
    await expect(touchIcon).toHaveAttribute('sizes', '180x180');
    await expect(page.locator('meta[name="apple-mobile-web-app-title"]')).toHaveAttribute('content', 'Heilsame Lieder');

    const response = await request.get(await manifestLink.getAttribute('href'));
    expect(response.ok()).toBe(true);
    expect(response.headers()['content-type']).toContain('application/manifest+json');
    const manifest = await response.json();
    expect(manifest).toMatchObject({
        id: '/',
        name: 'Heilsame Lieder',
        start_url: '/',
        scope: '/',
        display: 'standalone',
    });

    const icons = [...manifest.icons, { src: await touchIcon.getAttribute('href'), sizes: '180x180' }];
    expect(icons.map(icon => icon.sizes).sort()).toEqual(['180x180', '192x192', '512x512']);
    const decodedSizes = await page.evaluate(sources => Promise.all(sources.map(async src => {
        const image = new Image();
        image.src = src;
        await image.decode();
        return `${image.naturalWidth}x${image.naturalHeight}`;
    })), icons.map(icon => icon.src));
    expect(decodedSizes).toEqual(icons.map(icon => icon.sizes));
});

test('PHP search ranks text, keeps requested ID order and groups meanings', async ({ request }) => {
    const ranked = await search(request, 'Morning river');
    expect(ranked.map(song => song.id)).toEqual(['0012a', '0011', '0010']);

    const requested = await search(request, '0010; 0012a, 0010');
    expect(requested.map(song => song.id)).toEqual(['0010', '0012a']);
    expect(requested[0].lyrics_paged).toBeNull();
    expect(requested[1].lyrics_paged).toBe('Morning river|Carry me home');
    expect(requested[0].meanings).toEqual([]);
    expect(requested[1].meanings).toEqual(expect.arrayContaining([
        { title: 'Context', meaning: 'A fictional translation' },
        { title: 'Pronunciation', meaning: 'Sing gently' },
    ]));
    expect(requested[1].meanings).toHaveLength(2);
    expect((await search(request, '0012a'))[0]).toEqual(requested[1]);
});

test('a favorite list link displays a snapshot and opens the stored chord settings', async ({ page }) => {
    const name = 'Lieder für Zürich & Freunde';
    const customTitle = 'Morgen <leise>';
    const payload = {
        v: 1, name, ordered: true,
        entries: [['0010'], ['Y001'], ['0012a', customTitle, 2, 0], ['X001'], ['9999']]
    };
    const token = Buffer.from(JSON.stringify(payload)).toString('base64url');
    const queries = [];
    page.on('request', request => {
        const url = new URL(request.url());
        if (url.pathname === '/search.php') queries.push(url.searchParams.get('q'));
    });
    await page.goto(`/#favorites=${token}`);
    await expect(page.getByRole('heading', { name })).toBeVisible();
    await expect(page.locator('#results tr td:first-child')).toHaveText(['0010', 'Y001', '0012a', 'X001', '9999']);
    await expect(page.locator('#results tr td:nth-child(2)')).toHaveText(['Morning Light', 'Y001', customTitle, 'X001', '9999']);
    await expect(page.getByText('Unavailable in the public archive')).toHaveCount(3);
    await expect(page.getByRole('link', { name: 'Import in Android app' }))
        .toHaveAttribute('href', `songarchive://favorites/import#${token}`);
    expect(queries).toEqual(['0010,0012a,9999']);

    const song = page.getByRole('row').filter({ hasText: customTitle });
    await song.getByAltText('View Lyrics').click();
    await expect(page.locator('#lyrics-content')).toContainText('Morning river');
    await page.keyboard.press('Escape');
    await song.getByRole('button', { name: 'View chords' }).click();
    await expect(page.locator('.chord-transpose-reset')).toHaveText('+2');
    await expect(page.locator('.chord-sheet-capo')).toHaveText('¾Capo 0');
    await expect(page.locator('.chord-sheet-chords .chord-sheet-main')).toHaveText('Bm A');
    await page.keyboard.press('Escape');

    await page.getByRole('link', { name: 'Browse the archive' }).click();
    await expect(resultIds(page)).toHaveText(publicSongIds);
    await page.goBack();
    await expect(page.getByRole('heading', { name })).toBeVisible();
});

test('a broken favorite list link shows an error without running an archive search', async ({ page }) => {
    const queries = [];
    page.on('request', request => { if (new URL(request.url()).pathname === '/search.php') queries.push(request.url()); });
    await page.goto('/#favorites=broken');
    await expect(page.getByRole('status')).toHaveText('This favorite list link is invalid or incomplete.');
    await expect(page.getByRole('link', { name: 'Import in Android app' })).toBeHidden();
    expect(queries).toHaveLength(0);
});

test('lyrics offer numbered pages and a return to the full song', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 700 });
    await page.goto('/?q=0012a');
    const open = page.getByAltText('View Lyrics');
    await open.click();

    const lyrics = page.locator('#lyrics-content');
    const pages = page.getByRole('group', { name: 'Lyrics pages' });
    const full = pages.getByRole('button', { name: 'Full lyrics' });
    const first = pages.getByRole('button', { name: 'Lyrics page 1' });
    const second = pages.getByRole('button', { name: 'Lyrics page 2' });
    await expect(pages.getByRole('button')).toHaveText(['⓪', '①', '②']);
    await expect(full).toHaveAttribute('aria-pressed', 'true');
    await expect(lyrics).toHaveText('Morning riverCarry me home');
    expect((await pages.boundingBox()).y).toBeGreaterThan((await page.locator('#font-controls').boundingBox()).y);

    await first.click();
    await expect(lyrics).toHaveText('Morning river');
    await expect(first).toHaveAttribute('aria-pressed', 'true');
    await expect(full).toHaveAttribute('aria-pressed', 'false');
    await second.focus();
    await second.press('Enter');
    await expect(lyrics).toHaveText('Carry me home');
    await expect(second).toHaveAttribute('aria-pressed', 'true');
    await expect(first).toHaveAttribute('aria-pressed', 'false');

    await lyrics.click();
    await expect(pages).toBeHidden();
    await lyrics.press('Space');
    await expect(pages).toBeVisible();
    await expect(second).toHaveAttribute('aria-pressed', 'true');
    await full.click();
    await expect(lyrics).toHaveText('Morning riverCarry me home');
    await expect(lyrics.locator('br')).toHaveCount(1);

    await first.click();
    await page.locator('#popup .popup-close').click();
    await open.click();
    await expect(full).toHaveAttribute('aria-pressed', 'true');
    await expect(lyrics).toHaveText('Morning riverCarry me home');
});

test('many lyric pages wrap on a narrow screen and preserve line breaks and literal text', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 700 });
    await page.route('**/search.php?q=0012a', async route => {
        const response = await route.fetch();
        const [song] = await response.json();
        song.lyrics_paged = [...Array.from({ length: 20 }, (_, index) => `Verse ${index + 1}`), 'Sing <softly>\nAgain'].join('|');
        await route.fulfill({ response, json: [song] });
    });
    await page.goto('/?q=0012a');
    await page.getByAltText('View Lyrics').click();
    const pages = page.getByRole('group', { name: 'Lyrics pages' });
    const first = pages.getByRole('button', { name: 'Lyrics page 1', exact: true });
    const last = pages.getByRole('button', { name: 'Lyrics page 21' });
    await expect(last).toHaveText('21');
    expect((await last.boundingBox()).y).toBeGreaterThan((await first.boundingBox()).y);
    await last.click();
    const lyrics = page.locator('#lyrics-content');
    await expect(lyrics).toHaveText('Sing <softly>Again');
    await expect(lyrics.locator('br')).toHaveCount(1);
});

test('public browse uses the default ID order and shuffle keeps the same songs', async ({ page }) => {
    await page.goto('/');
    await expect(resultIds(page)).toHaveText(publicSongIds);
    await expect(page.getByAltText('Edit Song')).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'Ada Example' })).toHaveAttribute('href', 'https://example.test');

    const shuffled = page.waitForResponse(response =>
        new URL(response.url()).searchParams.get('q') === '@@shuffle@@' && response.ok());
    await page.getByRole('button', { name: 'Shuffle songs' }).click();
    await shuffled;
    await expect.poll(async () => (await resultIds(page).allTextContents()).sort())
        .toEqual([...publicSongIds].sort());
});

test('a shared song link initializes search and opens lyrics, meanings and chords', async ({ page }) => {
    await page.goto('/?q=0012a');
    await expect(page.locator('#searchBox')).toHaveValue('0012a');
    await expect(resultIds(page)).toHaveText(['0012a']);

    await page.getByAltText('View Lyrics').click();
    const lyrics = page.locator('#lyrics-content');
    await expect(lyrics).toBeVisible();
    await expect(lyrics).toHaveText('Morning riverCarry me home');
    await expect(lyrics.locator('br')).toHaveCount(1);
    const showMeanings = async toolbar => {
        const info = toolbar.getByRole('button', { name: 'Song meanings' });
        await expect(toolbar.getByRole('button').last()).toHaveAccessibleName('Song meanings');
        await expect(info).toHaveCSS('margin-inline-start', '4px');
        const close = page.locator('#popup .popup-close');
        expect((await info.boundingBox()).x).toBeLessThan((await close.boundingBox()).x);
        await info.click();
        await expect(page.getByText('A fictional translation')).toBeVisible();
        await page.locator('#close-modal').click();
    };
    await showMeanings(page.locator('#font-controls'));
    await expect(lyrics).toBeVisible();
    await page.locator('#popup .popup-close').click();
    await expect(page.locator('#popup')).toBeHidden();

    await page.getByRole('button', { name: 'View chords', exact: true }).click();
    const chordHeading = page.locator('.chord-sheet h2');
    await expect(chordHeading).toHaveText('Morning River');
    await showMeanings(page.locator('.chord-transpose-controls'));
    await expect(chordHeading).toBeVisible();
    await page.locator('#popup .popup-close').click();

    await page.getByRole('button', { name: 'Clear search' }).click();
    await expect(resultIds(page)).toHaveText(publicSongIds);
});

test('an image chord sheet shows linked song meanings', async ({ page }) => {
    await page.route('**/search.php?q=0011', async route => {
        const response = await route.fetch();
        const songs = await response.json();
        songs[0].meanings = [{ title: 'Image context', meaning: "A singer's explanation" }];
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0011');
    await page.getByRole('button', { name: 'View chords', exact: true }).click();
    await expect(page.locator('#popup-image')).toBeVisible();
    await page.getByRole('button', { name: 'Song meanings' }).click();
    await expect(page.getByText("A singer's explanation")).toBeVisible();
});

test('lyrics use the chord toolbar styling and keep the controls visible until tapped', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.clock.install();
    await page.setViewportSize({ width: 320, height: 700 });
    await page.goto('/?q=0012a');
    await page.getByAltText('View Lyrics').click();

    const toolbar = page.locator('#font-controls');
    const lyrics = page.locator('#lyrics-content');
    const close = page.locator('#popup .popup-close');
    const increase = toolbar.getByRole('button', { name: 'A+', exact: true });
    await expect(lyrics).toBeFocused();
    await expect(lyrics).toHaveCSS('outline-style', 'none');
    await expect(toolbar).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    await expect(increase).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    await expect(increase).toHaveCSS('width', '36px');
    await expect(increase).toHaveCSS('height', '36px');
    const bounds = await toolbar.boundingBox();
    expect(bounds.x).toBeGreaterThanOrEqual(0);
    expect(bounds.x + bounds.width).toBeCloseTo(266);
    expect(bounds.height).toBe(36);

    await page.clock.fastForward(5000);
    await expect(toolbar).toBeVisible();
    await increase.click();
    await expect(toolbar).toBeVisible();

    await lyrics.click();
    await expect(toolbar).toBeHidden();
    await expect(close).toBeHidden();
    await page.keyboard.press('Tab');
    await lyrics.focus();
    await expect(lyrics).toBeFocused();
    await expect.poll(() => lyrics.evaluate(element => element.matches(':focus-visible'))).toBe(true);
    await expect(lyrics).toHaveCSS('outline-style', 'none');
    await lyrics.press('Space');
    await expect(toolbar).toBeVisible();
    await expect(close).toBeVisible();
    await close.click();
    await expect(page.locator('#popup')).toBeHidden();

    const searchBox = page.locator('#searchBox');
    await searchBox.fill('0011');
    await searchBox.press('Enter');
    await page.clock.fastForward(250);
    await page.getByRole('row', { name: /Evening Song/ }).getByAltText('View Lyrics').click();
    await expect(lyrics).toBeFocused();
    await expect(lyrics).toHaveCSS('outline-style', 'none');
    await expect(page.getByRole('group', { name: 'Lyrics pages' })).toHaveCount(0);
});

test('landscape lyrics fit the available width and height and keep manual controls', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 1200, height: 600 });
    await page.goto('/?q=0012a');
    await page.getByAltText('View Lyrics').click();

    const lyrics = page.locator('#lyrics-content');
    const fontSize = () => lyrics.evaluate(element => parseFloat(getComputedStyle(element).fontSize));
    await expect(lyrics).toHaveCSS('text-align', 'center');
    await expect.poll(fontSize).toBeGreaterThan(50);
    const initialSize = await fontSize();

    await page.setViewportSize({ width: 1200, height: 280 });
    await expect.poll(fontSize).toBeLessThan(initialSize);
    await expect.poll(() => lyrics.evaluate(element => element.scrollHeight - element.clientHeight)).toBe(0);
    await expect.poll(() => lyrics.evaluate(element => element.scrollWidth - element.clientWidth)).toBe(0);
    await expect.poll(() => lyrics.evaluate(element => {
        const toolbar = element.parentElement.querySelector('.lyrics-controls');
        return element.getBoundingClientRect().top - toolbar.getBoundingClientRect().bottom;
    })).toBeGreaterThanOrEqual(0);
    await expect.poll(() => lyrics.evaluate(element => element.getBoundingClientRect().bottom)).toBeGreaterThan(270);

    const fittedSize = await fontSize();
    await page.getByRole('button', { name: 'A+', exact: true }).click();
    await expect.poll(fontSize).toBeGreaterThan(fittedSize);
    const manualSize = await fontSize();
    await page.setViewportSize({ width: 750, height: 330 });
    await expect.poll(fontSize).toBe(manualSize);

    await page.setViewportSize({ width: 360, height: 700 });
    await expect(lyrics).toHaveCSS('text-align', 'left');
    await expect.poll(fontSize).toBeGreaterThan(18);
});

test('portrait lyrics grow to fit the width and keep the default size for wide lines', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 360, height: 700 });
    await page.goto('/?q=0012a');
    const open = page.getByAltText('View Lyrics');
    await open.click();

    const lyrics = page.locator('#lyrics-content');
    const fontSize = () => lyrics.evaluate(element => parseFloat(getComputedStyle(element).fontSize));
    await expect.poll(fontSize).toBeGreaterThan(18);
    await expect.poll(() => lyrics.locator('.lyrics-text').evaluate(element => {
        const range = document.createRange();
        range.selectNodeContents(element);
        const longestLine = Math.max(...Array.from(range.getClientRects(), rect => rect.width));
        return element.clientWidth - longestLine;
    })).toBeLessThan(8);

    const fittedSize = await fontSize();
    await page.setViewportSize({ width: 360, height: 500 });
    await expect.poll(fontSize).toBe(fittedSize);

    await page.locator('#popup .popup-close').click();
    await page.route('**/search.php?q=0012a', async route => {
        const response = await route.fetch();
        const [song] = await response.json();
        song.lyrics = 'A fictional lyric with a long line that already wraps at the default font size.';
        await route.fulfill({ response, json: [song] });
    });
    await open.click();
    await expect(lyrics).toHaveText(/already wraps/);
    await expect(lyrics).toHaveCSS('font-size', '18px');
});

test('portrait lyrics tighten spacing before scrolling and keep the width-fitted font size', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 360, height: 920 });
    await page.goto('/?q=0012a');
    await page.route('**/search.php?q=0012a', async route => {
        const response = await route.fetch();
        const [song] = await response.json();
        song.lyrics = Array.from({ length: 12 }, (_, index) => `Fictional verse ${index + 1}`).join('\n');
        await route.fulfill({ response, json: [song] });
    });
    await page.getByAltText('View Lyrics').click();

    const lyrics = page.locator('#lyrics-content');
    const fontSize = () => lyrics.evaluate(element => parseFloat(getComputedStyle(element).fontSize));
    const lineSpacing = () => lyrics.evaluate(element => {
        const style = getComputedStyle(element);
        return parseFloat(style.lineHeight) / parseFloat(style.fontSize);
    });
    const overflow = () => lyrics.evaluate(element => element.scrollHeight - element.clientHeight);
    await expect.poll(lineSpacing).toBeCloseTo(1.5);
    const fittedSize = await fontSize();
    expect(fittedSize).toBeGreaterThan(18);

    await page.setViewportSize({ width: 360, height: 680 });
    await expect.poll(lineSpacing).toBeLessThan(1.5);
    expect(await lineSpacing()).toBeGreaterThan(1.02);
    expect(await fontSize()).toBe(fittedSize);
    await expect.poll(overflow).toBe(0);

    await page.setViewportSize({ width: 360, height: 450 });
    await expect.poll(lineSpacing).toBeCloseTo(1.02);
    expect(await fontSize()).toBe(fittedSize);
    await expect.poll(overflow).toBeGreaterThan(0);
    await lyrics.evaluate(element => element.scrollTop = element.scrollHeight);
    await expect.poll(() => lyrics.evaluate(element => element.scrollTop)).toBeGreaterThan(0);

    await page.setViewportSize({ width: 360, height: 920 });
    await expect.poll(lineSpacing).toBeCloseTo(1.5);
});

test('mobile lyrics switch formats on rotation and long lyrics remain readable and scrollable', async ({ browser }) => {
    const context = await browser.newContext({
        isMobile: true,
        hasTouch: true,
        userAgent: 'Mozilla/5.0 (Linux; Android 15) Mobile',
        viewport: { width: 390, height: 700 },
    });
    try {
        const page = await context.newPage();
        await page.addInitScript(() => {
            Element.prototype.requestFullscreen = () => Promise.resolve();
        });
        await page.goto('/?q=0012a');
        await page.getByAltText('View Lyrics').click();
        const lyrics = page.locator('#lyrics-content');
        await expect(lyrics).toHaveText('Morning riverCarry me home');

        await page.setViewportSize({ width: 700, height: 390 });
        await expect(lyrics).toHaveText('Carry me home');
        await expect(lyrics).toHaveCSS('text-align', 'center');

        const first = page.getByRole('button', { name: 'Lyrics page 1' });
        await first.click();
        await expect(lyrics).toHaveText('Morning river');
        await page.setViewportSize({ width: 390, height: 700 });
        await expect(lyrics).toHaveText('Morning river');
        await expect(first).toHaveAttribute('aria-pressed', 'true');
        await page.setViewportSize({ width: 700, height: 390 });
        await expect(lyrics).toHaveText('Morning river');
        await page.getByRole('button', { name: 'Full lyrics' }).click();
        await expect(lyrics).toHaveText('Carry me home');

        await page.locator('#popup .popup-close').click();
        await page.route('**/search.php?q=0012a', async route => {
            const response = await route.fetch();
            const [song] = await response.json();
            song.lyrics_short = Array.from({ length: 70 }, (_, index) => `Fictional verse ${index + 1}`).join('\n');
            await route.fulfill({ response, json: [song] });
        });
        await page.getByAltText('View Lyrics').click();
        await expect(lyrics).toHaveCSS('font-size', '14px');
        await expect.poll(() => lyrics.evaluate(element => element.scrollHeight - element.clientHeight))
            .toBeGreaterThan(0);
        await lyrics.evaluate(element => element.scrollTop = element.scrollHeight);
        await expect.poll(() => lyrics.evaluate(element => element.scrollTop)).toBeGreaterThan(0);
    } finally {
        await context.close();
    }
});

test('the chord button uses enabled text or falls back to the existing image', async ({ page }) => {
    const listed = await search(page.request, '*');
    expect(Object.fromEntries(listed.map(song => [song.id, song.has_chordmarkup]))).toMatchObject({
        '0012a': true, '0011': false, '0010': false, '1000': true,
    });
    expect(listed.every(song => !Object.hasOwn(song, 'chordmarkup'))).toBe(true);

    await page.goto('/');
    const chords = id => page.locator('#results tr')
        .filter({ has: page.getByRole('link', { name: id, exact: true }) })
        .getByRole('button', { name: 'View chords' });
    for (const id of ['0011', '0010']) {
        await chords(id).click();
        const image = page.locator('#popup-image');
        await expect(image).toBeVisible();
        await expect(page.getByRole('button', { name: 'Transpose up', exact: true })).toHaveCount(0);
        await expect(page.getByRole('button', { name: /a fifth/ })).toHaveCount(0);
        await expect.poll(() => image.evaluate(element => element.naturalWidth)).toBeGreaterThan(0);
        await page.locator('#popup .popup-close').click();
    }
    await chords('1000').click();
    await expect(page.locator('.chord-sheet h2')).toHaveText('Morning Sky');

    await page.goto('/?q=Y001');
    await expect(resultIds(page)).toHaveText(['Y001']);
    await expect(chords('Y001')).toHaveCount(0);
});

test('clicking the chord sheet hides controls and asides and refits the text', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 900, height: 420 });
    await page.route('**/search.php?q=0012a', async route => {
        if (route.request().method() !== 'GET') return route.continue();
        const response = await route.fetch();
        const songs = await response.json();
        const sheet = JSON.parse(songs[0].chordmarkup);
        sheet.lines = [
            { kind: 'chords', runs: [{ text: 'Am      Dm' }], aside: 'Long pitch reminder '.repeat(5) },
            { kind: 'lyrics', runs: [{ text: 'Morning river' }], aside: '2x' },
            { kind: 'note', runs: [{ text: 'Sing softly' }] },
        ];
        songs[0].chordmarkup = JSON.stringify(sheet);
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0012a');
    await page.getByRole('button', { name: 'View chords' }).click();
    await page.getByRole('button', { name: 'Transpose up', exact: true }).click();

    const viewport = page.locator('.chord-sheet-viewport');
    const fontSize = () => viewport.locator('article').evaluate(element => parseFloat(getComputedStyle(element).fontSize));
    const controls = page.locator('.chord-transpose-controls');
    const close = page.locator('#popup .popup-close');
    const asides = viewport.locator('.chord-sheet-aside');
    await expect(asides.first()).toBeVisible();
    await expect(asides.last()).toBeVisible();
    const originalSize = await fontSize();

    await viewport.click({ position: { x: 120, y: 180 } });
    await expect(controls).toBeHidden();
    await expect(close).toBeHidden();
    await expect(asides.first()).toBeHidden();
    await expect(asides.last()).toBeHidden();
    await expect(viewport.locator('.chord-sheet-note')).toHaveText('Sing softly');
    await expect(viewport.locator('.chord-sheet-lyrics .chord-sheet-main')).toHaveText('Morning river');
    await expect.poll(fontSize).toBeGreaterThan(originalSize);

    await viewport.press('Space');
    await expect(controls).toBeVisible();
    await expect(controls.getByRole('button', { name: /^Reset transposition/ })).toHaveText('+1');
    await expect(close).toBeVisible();
    await expect(asides.first()).toBeVisible();
    await expect.poll(fontSize).toBeCloseTo(originalSize);
});

test('short chord sheets can use larger text when the viewport has room', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 580, height: 420 });
    await page.route('**/search.php?q=0012a', async route => {
        if (route.request().method() !== 'GET') return route.continue();
        const response = await route.fetch();
        const songs = await response.json();
        const sheet = JSON.parse(songs[0].chordmarkup);
        sheet.title = 'Short song';
        sheet.details = [];
        sheet.lines = [{ kind: 'chords', runs: [{ text: 'Am' }] }];
        songs[0].chordmarkup = JSON.stringify(sheet);
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0012a');
    await page.getByRole('button', { name: 'View chords' }).click();

    const viewport = page.locator('.chord-sheet-viewport');
    const fontSize = () => viewport.locator('article').evaluate(element => parseFloat(getComputedStyle(element).fontSize));
    await expect.poll(fontSize).toBeGreaterThan(40);
    await expect.poll(() => viewport.evaluate(element => element.scrollWidth - element.clientWidth)).toBe(0);
});

test('a short chord sheet fits vertically when the default minimum would leave a scrollbar', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 1000, height: 205 });
    await page.route('**/search.php?q=0012a', async route => {
        if (route.request().method() !== 'GET') return route.continue();
        const response = await route.fetch();
        const songs = await response.json();
        const sheet = JSON.parse(songs[0].chordmarkup);
        sheet.title = 'Short song';
        sheet.details = [];
        const pair = [
            { kind: 'chords', runs: [{ text: 'Am' }] },
            { kind: 'lyrics', runs: [{ text: 'La' }] },
        ];
        sheet.lines = [...pair, ...pair, ...pair, ...pair];
        songs[0].chordmarkup = JSON.stringify(sheet);
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0012a');
    await page.getByRole('button', { name: 'View chords' }).click();

    const viewport = page.locator('.chord-sheet-viewport');
    await expect.poll(() => viewport.evaluate(element => element.scrollHeight - element.clientHeight)).toBe(0);
    const fontSize = await viewport.locator('article').evaluate(element => parseFloat(getComputedStyle(element).fontSize));
    expect(fontSize).toBeGreaterThan(12);
});

test('transpose cycles and keeps chord columns aligned with every lyric line', async ({ page }) => {
    await page.addInitScript(() => {
        Element.prototype.requestFullscreen = () => Promise.resolve();
    });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.route('**/search.php?q=0012a', async route => {
        if (route.request().method() !== 'GET') return route.continue();
        const response = await route.fetch();
        const songs = await response.json();
        const sheet = JSON.parse(songs[0].chordmarkup);
        sheet.lines = [
            { kind: 'chords', runs: [{ text: 'F  G C' }], aside: 'F' },
            { kind: 'chords', runs: [{ text: 'A  ' }, { text: 'B', tone: 'alternate' }, { text: ' D' }] },
            { kind: 'lyrics', runs: [{ text: 'la la ' }, { text: 'la', underline: 'single' }] },
            { kind: 'lyrics', runs: [{ text: 'do do do' }] },
            { kind: 'note', runs: [{ text: 'Fmaj7/E' }], paragraphStart: true },
            { kind: 'chords', runs: [{ text: 'Bb Fmaj7/E' }] },
        ];
        songs[0].chordmarkup = JSON.stringify(sheet);
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0012a');
    const open = page.getByRole('button', { name: 'View chords' });
    await open.click();
    const up = page.getByRole('button', { name: 'Transpose up', exact: true });
    const down = page.getByRole('button', { name: 'Transpose down', exact: true });
    const fifthUp = page.getByRole('button', { name: 'Transpose up a fifth (7 semitones)' });
    const fifthDown = page.getByRole('button', { name: 'Transpose down a fifth (7 semitones)' });
    const value = page.getByRole('button', { name: /^Reset transposition/ });
    const chordRows = page.locator('.chord-sheet-chords .chord-sheet-main');
    const lyricRows = page.locator('.chord-sheet-lyrics .chord-sheet-main');
    await expect(value).toHaveText('0');
    await expect(page.locator('.chord-sheet-viewport')).toHaveClass(/chord-sheet-sideways/);
    const controls = page.locator('.chord-transpose-controls');
    await expect(controls).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    await expect(up).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    await expect(down).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    await expect(fifthDown).toHaveCSS('margin-inline-end', '2px');
    await expect(fifthUp).toHaveCSS('margin-inline-start', '2px');
    const toolbar = await controls.boundingBox();
    expect(toolbar.x).toBeGreaterThan(346);
    expect(toolbar.x + toolbar.width).toBeLessThanOrEqual(390);
    await up.click();
    await expect(value).toHaveText('+1');
    expect(await chordRows.allTextContents()).toEqual(['F# G# C#', 'A# C  D#', 'B  F#maj7/F']);
    expect(await lyricRows.allTextContents()).toEqual(['la la  la', 'do do  do']);
    await expect(chordRows.nth(1).locator('.chord-sheet-tone-alternate')).toHaveText('C');
    await expect(lyricRows.first().locator('span[style]')).toHaveText('la');
    await expect(page.locator('.chord-sheet-note')).toHaveText('Fmaj7/E');
    await expect(page.locator('.chord-sheet-aside')).toHaveText('F');

    for (let step = 0; step < 6; step++) await up.click();
    await expect(value).toHaveText('-5');
    await down.click();
    await expect(value).toHaveText('+6');
    for (let step = 0; step < 6; step++) await down.click();
    await expect(value).toHaveText('0');
    const originalChords = ['F  G C', 'A  B D', 'Bb Fmaj7/E'];
    expect(await chordRows.allTextContents()).toEqual(originalChords);

    await fifthUp.click();
    await expect(value).toHaveText('-5');
    await expect(chordRows.first()).toHaveText('C D G');
    await expect(chordRows.last()).toHaveText('F Cmaj7/B');
    await fifthUp.click();
    await expect(value).toHaveText('+2');
    await fifthDown.click();
    await expect(value).toHaveText('-5');
    await fifthDown.click();
    await expect(value).toHaveText('0');
    expect(await chordRows.allTextContents()).toEqual(originalChords);
    await fifthDown.click();
    await expect(value).toHaveText('+5');
    await up.click();
    await expect(value).toHaveText('+6');
    await fifthUp.click();
    await expect(value).toHaveText('+1');
    await value.click();
    await expect(value).toHaveText('0');
    expect(await chordRows.allTextContents()).toEqual(originalChords);
    expect(await lyricRows.allTextContents()).toEqual(['la la la', 'do do do']);

    await page.setViewportSize({ width: 820, height: 1100 });
    await expect(fifthDown).toHaveCSS('margin-inline-end', '4px');
    await expect(fifthUp).toHaveCSS('margin-inline-start', '4px');
    await fifthUp.click();
    await page.locator('#popup .popup-close').click();
    await open.click();
    await expect(value).toHaveText('0');
});

test('transposition inserts a hyphen before extra spaces inside lyric words', async ({ page }) => {
    await page.route('**/search.php?q=0012a', async route => {
        if (route.request().method() !== 'GET') return route.continue();
        const response = await route.fetch();
        const songs = await response.json();
        const sheet = JSON.parse(songs[0].chordmarkup);
        sheet.lines = [
            { kind: 'chords', runs: [{ text: 'Fm G' }] },
            { kind: 'lyrics', runs: [{ text: 'sis' }, { text: 'ters', underline: 'single' }] },
            { kind: 'lyrics', runs: [{ text: 'sis ters' }] },
            { kind: 'chords', runs: [{ text: 'F/C G' }] },
            { kind: 'lyrics', runs: [{ text: ' sisters' }] },
            { kind: 'chords', alignLyrics: false, runs: [{ text: 'F/C G' }] },
            { kind: 'lyrics', runs: [{ text: ' sisters' }] },
            { kind: 'chords', runs: [{ text: 'Fm G' }] },
            { kind: 'chords', alignLyrics: false, runs: [{ text: 'F/C G' }] },
            { kind: 'lyrics', runs: [{ text: ' sisters' }] },
        ];
        songs[0].chordmarkup = JSON.stringify(sheet);
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0012a');
    await page.getByRole('button', { name: 'View chords' }).click();
    const lyrics = page.locator('.chord-sheet-lyrics .chord-sheet-main');

    await page.getByRole('button', { name: 'Transpose up', exact: true }).click();
    expect(await lyrics.allTextContents()).toEqual(['sis-ters', 'sis  ters', ' sis- ters', ' sisters', ' si-sters']);
    const chords = page.locator('.chord-sheet-chords .chord-sheet-main');
    expect(await chords.allTextContents()).toEqual(['F#m G#', 'F#/C# G#', 'F#/C# G#', 'F#m G#', 'F#/C# G#']);
    await expect(lyrics.first().locator('span[style]').last()).toHaveText('ters');

    await page.getByRole('button', { name: /^Reset transposition/ }).click();
    expect(await lyrics.allTextContents()).toEqual(['sisters', 'sis ters', ' sisters', ' sisters', ' sisters']);
});

test('transposition chooses one accidental spelling for the entire sheet', async ({ page }) => {
    let chords;
    await page.route('**/search.php?q=0012a', async route => {
        if (route.request().method() !== 'GET') return route.continue();
        const response = await route.fetch();
        const songs = await response.json();
        const sheet = JSON.parse(songs[0].chordmarkup);
        sheet.lines = chords.flatMap(text => [
            { kind: 'chords', runs: [{ text }] },
            { kind: 'lyrics', runs: [{ text: 'la' }] },
        ]);
        songs[0].chordmarkup = JSON.stringify(sheet);
        await route.fulfill({ response, json: songs });
    });
    await page.goto('/?q=0012a');
    for (const [source, expected] of [
        [['C D F'], ['C# D# F#']],
        [['A C', 'D'], ['Bb Db', 'Eb']],
        [['Fmaj7b5/D'], ['F#maj7b5/D#']],
    ]) {
        chords = source;
        await page.getByRole('button', { name: 'View chords' }).click();
        await page.getByRole('button', { name: 'Transpose up', exact: true }).click();
        await expect(page.locator('.chord-sheet-chords .chord-sheet-main')).toHaveText(expected);
        await page.locator('#popup .popup-close').click();
    }
});

test('the audio player follows track controls and keeps a playing song visible during a search', async ({ page }) => {
    // This checks player state and track selection independently of media decoding.
    await page.addInitScript(() => {
        HTMLMediaElement.prototype.play = () => Promise.resolve();
    });
    await page.route('**/audio/songs/**', route => route.fulfill({ status: 204 }));
    await page.goto('/');
    await page.getByAltText('Play Audio').click();
    const source = page.locator('#audio-player-element source');
    await expect(source).toHaveAttribute('src', '/audio/songs/river.mp3');

    await page.getByRole('button', { name: 'Next track' }).click();
    await expect(source).toHaveAttribute('src', '/audio/songs/river-alternate.mp3');
    await page.getByRole('button', { name: 'Next track' }).click();
    await expect(source).toHaveAttribute('src', '/audio/songs/river.mp3');

    const input = page.locator('#searchBox');
    await input.fill('Evening Song');
    await input.press('End');
    await expect(resultIds(page)).toHaveText(['0012a', '0011']);
    await expect(page.locator('#results .playing-row td').first()).toHaveText('0012a');

    await page.locator('#stop-track-btn').click();
    await expect(page.locator('#audio-player-section')).toBeHidden();
    await expect(resultIds(page)).toHaveText(['0011']);
});

test('VIP entry preserves the query and expands browse in the same browser session', async ({ browser, request }) => {
    expect((await request.get('/vip/', { maxRedirects: 0 })).status()).toBe(401);
    expect((await search(request, 'X001'))[0]).toMatchObject({ chordmarkup: null, has_chordmarkup: false });
    const context = await browser.newContext({ httpCredentials: credentials });
    try {
        const page = await context.newPage();
        await page.goto('/vip/?q=Rehearsal');
        await expect(page).toHaveURL(/\/\?q=Rehearsal$/);
        await expect(resultIds(page)).toHaveText(['X001', 'Y001']);
        await page.getByRole('button', { name: 'View chords' }).click();
        await expect(page.locator('.chord-sheet h2')).toHaveText('Hidden Rehearsal');
        await page.locator('#popup .popup-close').click();
        await page.getByRole('button', { name: 'Clear search' }).click();
        await expect(resultIds(page)).toHaveText([...publicSongIds, 'X001', 'X002', 'Y001']);
        expect((await search(request, '*')).map(song => song.id)).toEqual(publicSongIds);
    } finally {
        await context.close();
    }
});

test('Word source, extraction and the audio manifest are protected from public requests', async ({ request }) => {
    expect((await request.get('/Chants.docx')).status()).toBe(403);
    expect((await request.post('/admin/extract_chord_markup.php', { form: { id: 'Y911' } })).status()).toBe(401);
    expect((await request.get('/admin/audio_manifest.php')).status()).toBe(401);
});

test.describe('admin', () => {
    test.use({ httpCredentials: credentials });

    test('the admin lyrics viewer can open a stored page', async ({ page }) => {
        await page.goto('/admin/?q=0012a');
        await page.getByAltText('View Lyrics').click();
        await page.getByRole('button', { name: 'Lyrics page 2' }).click();
        await expect(page.locator('#lyrics-content')).toHaveText('Carry me home');
    });

    test('the edit form is usable while the preview loads and shows extraction diagnostics', async ({ page }) => {
        let releaseRenderer;
        const rendererReady = new Promise(resolve => { releaseRenderer = resolve; });
        await page.route('**/js/chord-sheet.js', async route => {
            await rendererReady;
            await route.continue();
        });

        try {
            await page.goto('/admin/editsong.php?id=X001', { waitUntil: 'load' });
            const title = page.locator('#song-title');
            const input = page.getByLabel('Chord markup (JSON)');
            const preview = page.getByRole('region', { name: 'Landscape chord preview' });
            await title.fill('A usable edit form');
            const sheet = JSON.parse(await input.inputValue());
            sheet.title = 'Updated while the preview loads';
            await input.fill(JSON.stringify(sheet));
            await expect(preview.locator('h2')).toHaveCount(0);
            await expect(title).toHaveValue('A usable edit form');

            const extract = page.getByRole('button', { name: 'Extract from Chants.docx' });
            page.once('dialog', dialog => dialog.accept());
            await extract.click();
            const status = page.locator('#chord-import-status');
            await expect(status).toContainText('No chord sheet for X001');
            await expect(status).toContainText('Song ID: X001');
            await expect(status).toContainText(/Word source: .*\/Chants\.docx/);
            await expect(status).toContainText(/Python importer: .*\/import_chants\.py/);
            await expect(status).toContainText('Python exit status: 3');
            await expect(status).toContainText(/Python output: stdout 0 bytes, stderr [1-9]\d* bytes\./);
            await expect(status).toContainText('Python stderr');
            await expect(status).toContainText('No chord sheet in the selected export for song IDs: X001');
            await expect(input).toHaveValue(JSON.stringify(sheet));

            releaseRenderer();
            await expect(preview.locator('h2')).toHaveText(sheet.title);
        } finally {
            releaseRenderer();
        }
    });

    test('the song editor previews, extracts, validates and saves chord markup', async ({ page, request }) => {
        const id = 'Y911a';
        const endpoint = '/admin/extract_chord_markup.php';
        const extract = songId => request.post(endpoint, { form: { id: songId } });
        const getChords = async () => (await search(request, id))[0].chordmarkup;
        expect((await request.get('/admin/chord-import/import_chants.py')).status()).toBe(403);
        expect((await request.get(endpoint)).status()).toBe(405);
        expect((await extract('../0012')).status()).toBe(400);
        expect((await extract('Y999')).status()).toBe(404);
        expect((await extract('0159a')).status()).toBe(404);
        const duplicate = await extract('0159');
        expect(duplicate.status()).toBe(422);
        expect((await duplicate.json()).diagnostics.join('\n')).toContain('Multiple Word headings use the same song ID: 0159');

        const created = await request.post('/admin/addsong_external.php', {
            form: { id, title: 'Editing fixture', lyrics: 'A fictional lyric' },
        });
        expect(created.status()).toBe(201);
        try {
            await page.setViewportSize({ width: 1200, height: 850 });
            await page.goto('/admin/editsong.php?id=' + id);
            const input = page.getByLabel('Chord markup (JSON)');
            const preview = page.getByRole('region', { name: 'Landscape chord preview' });
            const save = page.getByRole('button', { name: 'Save', exact: true });
            const inputBox = await input.boundingBox();
            const previewBox = await preview.boundingBox();
            expect(previewBox.x).toBeGreaterThan(inputBox.x + inputBox.width);
            expect(previewBox.width / previewBox.height).toBeCloseTo(16 / 9, 1);

            await input.fill(JSON.stringify({
                version: 1, enabled: false, title: 'Edited preview', details: [],
                lines: [{ kind: 'chords', runs: [{ text: 'D' }] }],
            }));
            await expect(preview.locator('h2')).toHaveText('Edited preview');
            await expect(page.getByText('Chord text is disabled for viewers.')).toBeVisible();
            page.once('dialog', dialog => dialog.accept());
            await page.getByRole('button', { name: 'Extract from Chants.docx' }).click();
            await expect(preview.locator('h2')).toHaveText('Word Practice Song [Rehearsal]');
            await expect(preview.locator('.chord-sheet-lyrics')).toHaveText('A fictional verse');
            expect(JSON.parse(await input.inputValue()).enabled).toBe(false);
            expect(await getChords()).toBeNull();

            const draft = JSON.parse(await input.inputValue());
            expect(draft).toMatchObject({ version: 1, title: 'Word Practice Song', comment: '[Rehearsal]', details: [] });
            expect(draft).not.toHaveProperty('headingRuns');
            draft.enabled = true;
            await input.fill(JSON.stringify(draft));
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            expect(JSON.parse(await getChords())).toMatchObject({ title: 'Word Practice Song', comment: '[Rehearsal]', enabled: true });

            await input.fill('{"version":1}');
            await expect(preview).toContainText('Preview unavailable.');
            await save.click();
            await expect(page.locator('.alert-error')).toContainText('Enter valid version 1 chord markup');
            await expect(input).toHaveValue('{"version":1}');
            expect(JSON.parse(await getChords()).title).toBe('Word Practice Song');

            await input.fill('');
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            expect(await getChords()).toBeNull();
        } finally {
            await request.post('/admin/deletesong.php', { form: { id, confirm_delete: 'on' } });
        }
    });

    test('the regular admin chord button displays imported text and formatting', async ({ page }) => {
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();
        await expect(page.getByRole('button', { name: 'Preview chord text' })).toHaveCount(0);
        await expect(page.locator('.chord-sheet h2')).toHaveText('Morning River');
        const heading = page.locator('.chord-sheet header');
        const credits = heading.locator('.chord-sheet-credits');
        const capo = heading.locator('.chord-sheet-capo');
        await expect(credits).toHaveText('(Ada Example)');
        await expect(credits).toHaveCSS('text-align', 'center');
        await expect(capo).toHaveText('¾Capo 2');
        const headingBounds = await heading.boundingBox();
        const titleBounds = await heading.locator('h2').boundingBox();
        const creditsBounds = await credits.boundingBox();
        const capoBounds = await capo.boundingBox();
        expect(Math.abs(capoBounds.x + capoBounds.width - headingBounds.x - headingBounds.width)).toBeLessThan(1);
        expect(creditsBounds.x).toBeGreaterThan(titleBounds.x + titleBounds.width);
        expect(creditsBounds.x + creditsBounds.width).toBeLessThan(capoBounds.x);
        expect(creditsBounds.x + creditsBounds.width / 2)
            .toBeCloseTo((titleBounds.x + titleBounds.width + capoBounds.x) / 2, 0);
        const chords = page.locator('.chord-sheet-chords .chord-sheet-main');
        expect(await chords.textContent()).toBe('    Am  G');
        await expect(chords.locator('span').first()).toHaveCSS('color', 'rgb(0, 100, 158)');
        const alternate = chords.locator('.chord-sheet-tone-alternate');
        await expect(alternate).toHaveText('G');
        await expect(alternate).toHaveCSS('color', 'rgb(98, 172, 230)');
        const aside = page.locator('.chord-sheet-chords .chord-sheet-aside');
        await expect(aside).toHaveText('123');
        await expect(aside).toHaveCSS('color', 'rgb(191, 143, 0)');
        const repeat = page.locator('.chord-sheet-lyrics .chord-sheet-aside');
        await expect(repeat).toHaveText('2x');
        await expect(repeat).toHaveCSS('color', 'rgb(95, 85, 55)');
        const fontSize = locator => locator.evaluate(element => parseFloat(getComputedStyle(element).fontSize));
        expect(await fontSize(aside)).toBeCloseTo((await fontSize(chords)) * 0.78, 1);
        await expect(page.locator('#popup-image')).toHaveCount(0);
    });

    test('wide chord text fills a landscape layout and refits as the viewport resizes', async ({ page }) => {
        await page.addInitScript(() => {
            Element.prototype.requestFullscreen = () => Promise.resolve();
        });
        await page.route('**/admin/search.php?q=0012a', async route => {
            if (route.request().method() !== 'GET') return route.continue();
            const response = await route.fetch();
            const songs = await response.json();
            const sheet = JSON.parse(songs[0].chordmarkup);
            sheet.lines[0].runs = [{ text: '    Am         G             C          F' }];
            sheet.lines.push(...sheet.lines);
            songs[0].chordmarkup = JSON.stringify(sheet);
            await route.fulfill({ response, json: songs });
        });
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();

        const viewport = page.locator('.chord-sheet-viewport');
        const sheet = viewport.locator('article');
        const fontSize = () => sheet.evaluate(element => parseFloat(getComputedStyle(element).fontSize));
        const sheetWidth = () => sheet.evaluate(element => element.offsetWidth);
        await expect(viewport).toHaveClass(/chord-sheet-sideways/);
        await expect(viewport).toHaveCSS('padding-left', '4px');
        await expect(viewport).toHaveCSS('padding-bottom', '4px');
        await expect(viewport).toHaveCSS('padding-top', '44px');
        await expect.poll(sheetWidth).toBeGreaterThan(830);
        const initialFontSize = await fontSize();
        expect(initialFontSize).toBeGreaterThan(16);
        const phoneBounds = await sheet.boundingBox();
        expect(phoneBounds.x).toBeGreaterThan(0);
        expect(phoneBounds.x + phoneBounds.width).toBeLessThan(390);

        await page.setViewportSize({ width: 844, height: 390 });
        await expect(viewport).not.toHaveClass(/chord-sheet-sideways/);
        await expect(viewport).toHaveCSS('padding-left', '4px');
        await expect(viewport).toHaveCSS('padding-bottom', '4px');
        await expect.poll(sheetWidth).toBeGreaterThan(830);

        await page.setViewportSize({ width: 1200, height: 780 });
        await expect(viewport).not.toHaveClass(/chord-sheet-sideways/);
        await expect(viewport).toHaveCSS('padding-left', '23.4px');
        await expect(viewport).toHaveCSS('padding-bottom', '16px');
        await expect.poll(fontSize).toBeGreaterThan(initialFontSize);
        const bounds = await sheet.boundingBox();
        expect(bounds.width).toBeGreaterThan(1100);
        expect(bounds.y).toBeGreaterThan(150);
        expect(bounds.y + bounds.height).toBeLessThan(780);
        const nextChords = sheet.locator('.chord-sheet-lyrics + .chord-sheet-chords');
        const gap = () => nextChords.evaluate(element => parseFloat(getComputedStyle(element).marginTop));
        expect(await gap()).toBeGreaterThan(0);

        await page.setViewportSize({ width: 1200, height: 140 });
        await expect.poll(gap).toBe(0);
    });

    test('a sideways chord sheet can pinch to zoom and drag in both directions', async ({ page }) => {
        await page.addInitScript(() => {
            Element.prototype.requestFullscreen = () => Promise.resolve();
        });
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();

        const viewport = page.locator('.chord-sheet-viewport');
        const fontSize = () => viewport.locator('article').evaluate(element => parseFloat(getComputedStyle(element).fontSize));
        const scroll = () => viewport.evaluate(element => [element.scrollLeft, element.scrollTop]);
        await expect(viewport).toHaveClass(/chord-sheet-sideways/);
        const initialSize = await fontSize();

        const session = await page.context().newCDPSession(page);
        await session.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 2 });
        const touch = (type, xs) => session.send('Input.dispatchTouchEvent', {
            type, touchPoints: xs.map((x, id) => ({ x, y: 420, id })),
        });
        await touch('touchStart', [160, 230]);
        await touch('touchMove', [50, 340]);
        await touch('touchEnd', []);
        await expect.poll(fontSize).toBeGreaterThan(initialSize * 3);
        await session.send('Emulation.setTouchEmulationEnabled', { enabled: false });

        const [beforeLeft, beforeTop] = await scroll();
        await page.mouse.move(195, 420);
        await page.mouse.down();
        await page.mouse.move(245, 355, { steps: 5 });
        await page.mouse.up();
        await expect.poll(scroll).toEqual([beforeLeft + 65, beforeTop + 50]);

        await session.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 2 });
        await touch('touchStart', [245]);
        await touch('touchMove', [195]);
        await touch('touchMove', [145]);
        await expect.poll(async () => (await scroll())[1]).toBeLessThan(beforeTop + 50);
        await touch('touchEnd', []);
        await session.send('Emulation.setTouchEmulationEnabled', { enabled: false });

        await page.keyboard.press('0');
        await expect.poll(fontSize).toBeCloseTo(initialSize);
        await session.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 2 });
        await touch('touchStart', [50, 340]);
        await touch('touchMove', [150, 240]);
        await touch('touchEnd', []);
        await expect.poll(fontSize).toBeCloseTo(initialSize * 0.5);
        await session.send('Emulation.setTouchEmulationEnabled', { enabled: false });
        await page.keyboard.press('0');
        await expect.poll(fontSize).toBeCloseTo(initialSize);
        await page.keyboard.down('Control');
        await page.mouse.wheel(0, -200);
        await page.keyboard.up('Control');
        await expect.poll(fontSize).toBeGreaterThan(initialSize * 1.3);
        await expect(viewport).not.toHaveClass(/chord-sheet-focused/);

        await session.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 2 });
        await touch('touchStart', [195]);
        await touch('touchEnd', []);
        await expect(viewport).toHaveClass(/chord-sheet-sideways.*chord-sheet-focused/);
        await touch('touchStart', [195]);
        await touch('touchEnd', []);
        await expect(viewport).not.toHaveClass(/chord-sheet-focused/);
    });

    test('the heading shrinks onto one line and renders Word comments in regular gray text', async ({ page }) => {
        await page.route('**/admin/search.php?q=0012a', async route => {
            if (route.request().method() !== 'GET') return route.continue();
            const response = await route.fetch();
            const songs = await response.json();
            const sheet = JSON.parse(songs[0].chordmarkup);
            const title = 'Morning River';
            sheet.title = title;
            sheet.comment = '[A long explanation of the song and its original title, which would otherwise wrap]';
            sheet.details = ['(Ada Example) [Translation]', 'Capo 2'];
            sheet.lines[0].runs.push({ text: ' [F F F F]', tone: 'comment' });
            sheet.lines.push(
                { kind: 'note', runs: [{ text: '  ' }, { text: 'Comment-only row', tone: 'comment' }] },
                { kind: 'lyrics', runs: [], aside: 'Aside-only row' },
                { kind: 'lyrics', runs: [{ text: 'Comment and aside row', tone: 'comment' }], aside: 'Repeat softly' },
                { kind: 'lyrics', runs: [{ text: '  ' }] },
            );
            songs[0].chordmarkup = JSON.stringify(sheet);
            await route.fulfill({ response, json: songs });
        });
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();

        const heading = page.locator('.chord-sheet header');
        const titleComment = heading.locator('h2 .chord-sheet-tone-comment');
        const rowComment = page.locator('.chord-sheet-chords .chord-sheet-tone-comment');
        const commentOnlyRow = page.locator('.chord-sheet-row').filter({ hasText: 'Comment-only row' });
        const asideOnlyRow = page.locator('.chord-sheet-row').filter({ hasText: 'Aside-only row' });
        const commentAndAsideRow = page.locator('.chord-sheet-row').filter({ hasText: 'Comment and aside row' });
        const blankRow = page.locator('.chord-sheet-lyrics').last();
        const alternate = page.locator('.chord-sheet-main .chord-sheet-tone-alternate');
        await expect(titleComment).toHaveCSS('color', 'rgb(117, 117, 117)');
        await expect(titleComment).toHaveCSS('font-weight', '400');
        const commentFont = await titleComment.evaluate(element => getComputedStyle(element).fontFamily);
        await expect(rowComment).toHaveCSS('font-family', commentFont);
        await expect(rowComment).toHaveCSS('color', 'rgb(117, 117, 117)');
        await expect(commentOnlyRow).toBeVisible();
        await expect(asideOnlyRow).toBeVisible();
        await expect(commentAndAsideRow).toBeVisible();
        await expect(alternate).toHaveCSS('font-family', 'ui-monospace, monospace');
        await expect(alternate).toHaveCSS('color', 'rgb(98, 172, 230)');
        await expect(heading.locator('h2')).toHaveCSS('font-weight', '700');
        await expect(heading.locator('.chord-sheet-credits')).toHaveText('(Ada Example) [Translation]');
        await expect(heading.locator('.chord-sheet-capo')).toHaveText('Capo 2');
        const sizes = await heading.evaluate(element => ({
            font: parseFloat(getComputedStyle(element).fontSize),
            bodyFont: parseFloat(getComputedStyle(element.parentElement).fontSize),
            width: element.clientWidth,
            scrollWidth: element.scrollWidth,
            commentLines: element.querySelector('h2 span').getClientRects().length,
        }));
        expect(sizes.font).toBeLessThan(sizes.bodyFont);
        expect(sizes.scrollWidth).toBeLessThanOrEqual(sizes.width + 1);
        expect(sizes.commentLines).toBe(1);

        const viewport = page.locator('.chord-sheet-viewport');
        const title = heading.locator('h2');
        const credits = heading.locator('.chord-sheet-credits');
        const capo = heading.locator('.chord-sheet-capo');
        await viewport.press('Enter');
        await expect(title).toHaveText('Morning River', { useInnerText: true });
        await expect(titleComment).toBeHidden();
        await expect(rowComment).toBeHidden();
        await expect(commentOnlyRow).toHaveCSS('display', 'none');
        await expect(asideOnlyRow).toHaveCSS('display', 'none');
        await expect(commentAndAsideRow).toHaveCSS('display', 'none');
        await expect(blankRow).toBeVisible();
        await expect(alternate).toBeVisible();
        await expect(credits).toBeHidden();
        await expect(capo).toBeHidden();
        await expect(heading).toHaveCSS('font-size', await viewport.locator('article').evaluate(el => getComputedStyle(el).fontSize));

        await viewport.press('Enter');
        await expect(titleComment).toBeVisible();
        await expect(rowComment).toBeVisible();
        await expect(commentOnlyRow).toBeVisible();
        await expect(asideOnlyRow).toBeVisible();
        await expect(commentAndAsideRow).toBeVisible();
        await expect(credits).toBeVisible();
        await expect(capo).toBeVisible();
        await page.getByRole('button', { name: 'Transpose up', exact: true }).click();
        await expect(rowComment).toHaveText('[F F F F]');
        await expect(alternate).toHaveText('G#');
    });

    test('additional text fits one line and adds space only at paragraph boundaries', async ({ page }) => {
        await page.setViewportSize({ width: 740, height: 420 });
        await page.route('**/admin/search.php?q=0012a', async route => {
            if (route.request().method() !== 'GET') return route.continue();
            const response = await route.fetch();
            const songs = await response.json();
            const sheet = JSON.parse(songs[0].chordmarkup);
            const longLine = 'This additional text has to stay on one line even with a very long sentence and a pitch hint.';
            sheet.lines.push(
                { kind: 'note', runs: [{ text: longLine }], aside: '123456', asideTone: 'pitch', paragraphStart: true },
                { kind: 'note', runs: [{ text: 'After Shift+Return' }], paragraphStart: false },
                { kind: 'note', runs: [{ text: 'After Return' }], paragraphStart: true },
                { kind: 'lyrics', runs: [{ text: 'Next verse' }] },
            );
            songs[0].chordmarkup = JSON.stringify(sheet);
            await route.fulfill({ response, json: songs });
        });
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();

        const notes = page.locator('.chord-sheet-note');
        await expect(notes).toHaveCount(3);
        const layout = await notes.evaluateAll(rows => rows.map(row => {
            const text = row.querySelector('.chord-sheet-main');
            const rowStyle = getComputedStyle(row);
            return {
                fontSize: parseFloat(getComputedStyle(text).fontSize),
                overflow: text.scrollWidth - text.clientWidth,
                lines: text.firstElementChild.getClientRects().length,
                before: parseFloat(rowStyle.paddingTop),
                after: parseFloat(rowStyle.paddingBottom),
            };
        }));
        expect(layout[0].fontSize).toBeLessThan(layout[1].fontSize);
        expect(layout[0].overflow).toBeLessThanOrEqual(0);
        expect(layout[0].lines).toBe(1);
        expect(layout[0].before).toBeGreaterThan(0);
        expect(layout[0].after).toBe(0);
        expect(layout[1].before).toBe(0);
        expect(layout[1].after).toBe(0);
        expect(layout[2].before).toBeGreaterThan(0);
        expect(layout[2].after).toBeGreaterThan(0);
        const noteAside = notes.first().locator('.chord-sheet-aside');
        await expect(noteAside).toHaveText('123456');
        await expect(noteAside).toHaveCSS('color', 'rgb(191, 143, 0)');
        const sizeRatio = await noteAside.evaluate(element =>
            parseFloat(getComputedStyle(element).fontSize) / parseFloat(getComputedStyle(element.closest('.chord-sheet')).fontSize));
        expect(sizeRatio).toBeCloseTo(0.78, 2);
    });

    test('the admin chord viewer identifies an older import and shows the gap after a refresh', async ({ page }) => {
        let hasParagraphs = false;
        await page.route('**/admin/search.php?q=0012a', async route => {
            if (route.request().method() !== 'GET') return route.continue();
            const response = await route.fetch();
            const songs = await response.json();
            const sheet = JSON.parse(songs[0].chordmarkup);
            sheet.lines.push(...['First line', 'Continuation', 'New paragraph'].map((text, index) => ({
                kind: 'note', runs: [{ text }],
                ...(hasParagraphs ? { paragraphStart: index !== 1 } : {}),
            })));
            songs[0].chordmarkup = JSON.stringify(sheet);
            await route.fulfill({ response, json: songs });
        });
        await page.goto('/admin/?q=0012a');

        const chords = page.getByRole('button', { name: 'View chords' });
        const notice = page.locator('.chord-sheet-import-notice');
        const notes = page.locator('.chord-sheet-note .chord-sheet-main');
        const distances = () => notes.evaluateAll(elements => {
            const [first, second, third] = elements.map(element => element.getBoundingClientRect().top);
            return [second - first, third - second];
        });

        await chords.click();
        await expect(notice).toContainText('no paragraph markers');
        await expect(notes).toHaveCount(3);
        const [oldFirst, oldSecond] = await distances();
        expect(oldFirst).toBeCloseTo(oldSecond, 0);
        await page.locator('#popup .popup-close').click();

        hasParagraphs = true;
        await chords.click();
        await expect(notes).toHaveCount(3);
        await expect(notice).toHaveCount(0);
        const [freshFirst, freshSecond] = await distances();
        expect(freshSecond).toBeGreaterThan(freshFirst + 5);
    });

    test('a wide song presents all three additional verses on a compact display', async ({ page }) => {
        await page.addInitScript(() => {
            Element.prototype.requestFullscreen = () => Promise.resolve();
        });
        await page.setViewportSize({ width: 390, height: 844 });
        await page.route('**/admin/search.php?q=0012a', async route => {
            if (route.request().method() !== 'GET') return route.continue();
            const response = await route.fetch();
            const songs = await response.json();
            const sheet = JSON.parse(songs[0].chordmarkup);
            const chord = { kind: 'chords', runs: [{ text: 'C        Dm      F              G7       Am         Dm       G7         C' }] };
            const lyric = { kind: 'lyrics', runs: [{ text: 'The quiet river moves through fields and carries the morning into the day.' }] };
            const verses = Array.from({ length: 9 }, (_, index) => ({
                kind: 'note',
                runs: [{ text: 'The next verse follows the river under the trees and into the open valley.' }],
                paragraphStart: index % 3 === 0,
            }));
            sheet.lines = [...Array.from({ length: 5 }, () => [chord, lyric]).flat(), ...verses];
            songs[0].chordmarkup = JSON.stringify(sheet);
            await route.fulfill({ response, json: songs });
        });
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();

        const viewer = page.locator('.chord-sheet-viewport');
        await expect(viewer).toHaveClass(/chord-sheet-sideways/);
        await expect(viewer.locator('.chord-sheet-note')).toHaveCount(9);
        const metrics = await viewer.evaluate(element => {
            const lyrics = element.querySelector('.chord-sheet-lyrics .chord-sheet-main');
            const notes = [...element.querySelectorAll('.chord-sheet-note')];
            return {
                extraHeight: element.scrollHeight - element.clientHeight,
                paragraphStarts: notes.flatMap((row, index) =>
                    parseFloat(getComputedStyle(row).paddingTop) > 0 ? [index] : []),
                lyricFont: parseFloat(getComputedStyle(lyrics).fontSize),
                noteFont: parseFloat(getComputedStyle(notes[0].firstElementChild).fontSize),
            };
        });
        expect(metrics.extraHeight).toBe(0);
        expect(metrics.paragraphStarts).toEqual([0, 3, 6]);
        expect(metrics.noteFont).toBeCloseTo(metrics.lyricFont * 0.85, 1);
    });

    test('a long chord sheet stays upright and can scroll at a readable size', async ({ page }) => {
        await page.addInitScript(() => {
            Element.prototype.requestFullscreen = () => Promise.resolve();
        });
        await page.setViewportSize({ width: 390, height: 844 });
        await page.route('**/admin/search.php?q=0012a', async route => {
            if (route.request().method() !== 'GET') return route.continue();
            const response = await route.fetch();
            const songs = await response.json();
            const sheet = JSON.parse(songs[0].chordmarkup);
            const [chords, lyrics] = sheet.lines;
            sheet.lines = [...Array.from({ length: 80 }, () => [chords, lyrics]).flat(), chords, chords];
            songs[0].chordmarkup = JSON.stringify(sheet);
            await route.fulfill({ response, json: songs });
        });
        await page.goto('/admin/?q=0012a');
        await page.getByRole('button', { name: 'View chords' }).click();

        const viewport = page.locator('.chord-sheet-viewport');
        await expect(viewport).toBeVisible();
        await expect(viewport).not.toHaveClass(/chord-sheet-sideways/);
        await expect(viewport.locator('article')).toHaveCSS('font-size', '12.8px');
        const spacing = await viewport.locator('article').evaluate(article => {
            const rows = [...article.querySelectorAll('.chord-sheet-row')];
            const gap = (from, to) => to.getBoundingClientRect().top - from.getBoundingClientRect().bottom;
            return {
                pairedGap: gap(rows[0], rows[1]),
                betweenPairs: gap(rows[1], rows[2]),
                unpairedGap: gap(rows.at(-2), rows.at(-1)),
                fontSize: parseFloat(getComputedStyle(article).fontSize)
            };
        });
        expect(spacing.pairedGap / spacing.fontSize).toBeCloseTo(-0.2, 2);
        expect(spacing.betweenPairs).toBe(0);
        expect(spacing.unpairedGap).toBe(0);
        const scroll = await viewport.evaluate(element => {
            element.scrollTop = element.scrollHeight;
            return element.scrollTop;
        });
        expect(scroll).toBeGreaterThan(0);
    });

    test('sync endpoints include media metadata and filter private songs and their links', async ({ request }) => {
        const standardResponse = await request.get('/admin/download_data.php');
        expect(standardResponse.status()).toBe(200);
        const standard = await standardResponse.json();
        expect(standard.songs.map(song => song.id).sort()).toEqual([...publicSongIds, 'Y001'].sort());
        expect(standard.songs.find(song => song.id === '0012a')).toMatchObject({
            lyrics_short: 'Carry me home',
            lyrics_paged: 'Morning river|Carry me home',
            chordmarkup: expect.any(String),
            tabfilename: 'river.jpg',
            mp3filename2: 'river-alternate.mp3',
        });
        expect(JSON.parse(standard.songs.find(song => song.id === '0011').chordmarkup).enabled).toBe(false);
        expect(standard.chord_markup_revision).toMatch(/^[0-9a-f]{64}$/);
        expect(standard.meanings.map(meaning => ({ ...meaning, id: Number(meaning.id) })))
            .toContainEqual({ id: 17, title: 'Context', meaning: 'A fictional translation' });
        expect(standard.song_meanings.map(link => ({ ...link, meaning_id: Number(link.meaning_id) })))
            .toContainEqual({ song_id: '0012a', meaning_id: 17 });
        expect(standard.song_meanings.map(link => link.song_id)).not.toContain('X001');

        const privateResponse = await request.get('/admin/download_data.php?user=private');
        expect(privateResponse.status()).toBe(200);
        const privateArchive = await privateResponse.json();
        expect(privateArchive.songs.find(song => song.id === 'X001').chordmarkup).toContain('Hidden Rehearsal');
        expect(privateArchive.chord_markup_revision).not.toBe(standard.chord_markup_revision);
        expect(privateArchive.song_meanings.map(link => ({ ...link, meaning_id: Number(link.meaning_id) })))
            .toContainEqual({ song_id: 'X001', meaning_id: 18 });

        const chords = await request.get('/admin/download_chords.php');
        expect(chords.status()).toBe(200);
        expect(chords.headers()['content-type']).toBe('application/zip');
        const archive = await chords.body();
        expect(archive.subarray(0, 4)).toEqual(Buffer.from([0x50, 0x4b, 0x03, 0x04]));
        expect(archive.includes(Buffer.from('river.jpg'))).toBe(true);

        const metadata = await request.get('/admin/check_update.php');
        expect(metadata.status()).toBe(200);
        expect(await metadata.json()).toEqual({
            tab_count: 5, chords_zip_size: archive.length, chord_markup_revision: standard.chord_markup_revision,
        });
        const privateMetadata = await request.get('/admin/check_update.php?user=private');
        expect((await privateMetadata.json()).chord_markup_revision).toBe(privateArchive.chord_markup_revision);
        const legacyDownload = await request.get('/download_data.php?user=private');
        const legacy = await legacyDownload.json();
        expect(legacy.songs.find(song => song.id === 'X001').chordmarkup).toBeNull();
        const legacyMetadata = await request.get('/check_update.php');
        expect((await legacyMetadata.json()).chord_markup_revision).toBe(legacy.chord_markup_revision);
    });

    test('audio repeat buttons insert only missing sections and use the selected part count', async ({ page }) => {
        const recording = fileURLToPath(new URL('../../app/src/androidTest/assets/loop-crossfade-tones.mp3', import.meta.url));
        await page.route('**/audio/songs/**', route => route.fulfill({ path: recording, contentType: 'audio/mpeg' }));
        await page.goto('/admin/editsong.php?id=0012a');

        const input = page.getByLabel('Audio configuration (JSON)');
        const loop = page.getByRole('button', { name: 'Insert loop', exact: true });
        const parts = page.getByRole('button', { name: 'Insert parts', exact: true });
        const parts2 = page.getByRole('button', { name: 'Insert parts2', exact: true });
        await expect(loop).toBeHidden();
        const durationMillis = await page.evaluate(() => new Promise((resolve, reject) => {
            const audio = new Audio();
            audio.preload = 'metadata';
            audio.onloadedmetadata = () => resolve(Math.round(audio.duration * 1000));
            audio.onerror = () => reject(new Error('Could not read the test MP3 duration'));
            audio.src = '../audio/songs/river.mp3';
        }));

        await input.focus();
        for (const button of [loop, parts, parts2]) await expect(button).toBeVisible();
        await loop.click();
        await expect(loop).toBeHidden();
        const directLoop = { start: 0, end: durationMillis / 1000, crossfade: 1 };
        expect(JSON.parse(await input.inputValue())).toEqual({ repeat: directLoop });

        // Include unknown settings and numbers that cannot round-trip through JSON.stringify.
        const existing = '{\n  "extras": {"repeat": {"brace": "}", "large": 9007199254740993}},\n'
            + '  "repeat": {"start": 0.1, "end": 0.9, "crossfade": 0, "marker": "keep"}\n}';
        await input.fill(existing);
        await expect(loop).toBeHidden();
        await input.press('Tab');
        await expect(parts).toBeFocused();
        page.once('dialog', async dialog => {
            expect(dialog.defaultValue()).toBe('2');
            await dialog.accept(dialog.defaultValue());
        });
        await parts.press('Enter');
        await expect(parts).toBeHidden();

        const afterParts = await input.inputValue();
        expect(afterParts).toContain('"large": 9007199254740993');
        expect(afterParts).toContain('"start": 0.1, "end": 0.9, "crossfade": 0, "marker": "keep"');
        const expectedParts = count => {
            const boundary = index => Math.round(durationMillis * index / count) / 1000;
            return Array.from({ length: count }, (_, index) => ({
                start: boundary(index), end: boundary(index + 1), crossfade: 1,
            }));
        };
        expect(JSON.parse(afterParts).repeat.parts).toEqual(expectedParts(2));

        page.once('dialog', dialog => dialog.dismiss());
        await parts2.click();
        await expect(input).toHaveValue(afterParts);
        page.once('dialog', dialog => dialog.accept('3'));
        await parts2.click();
        await expect(parts2).toBeHidden();
        expect(JSON.parse(await input.inputValue())).toEqual({
            ...JSON.parse(afterParts),
            repeat: { ...JSON.parse(afterParts).repeat, parts2: expectedParts(3) },
        });

        await input.fill('{"repeat":{"parts2":[{"start":0,"end":1}],"crossfade":0.25},"keep":true}');
        await expect(loop).toBeVisible();
        await expect(parts2).toBeHidden();
        await loop.click();
        expect(JSON.parse(await input.inputValue())).toEqual({
            repeat: { ...directLoop, crossfade: 0.25, parts2: [{ start: 0, end: 1 }] },
            keep: true,
        });

        const alternate = page.getByLabel('MP3 Filename 2');
        await alternate.fill('alternate.mp3');
        const alternateMetadata = page.waitForRequest('**/audio/songs/alternate.mp3');
        await input.focus();
        await alternateMetadata;
        const alternateLoop = page.getByRole('button', { name: 'Insert loop for MP3 2', exact: true });
        await alternateLoop.click();
        expect(JSON.parse(await input.inputValue())).toEqual({
            repeat: { ...directLoop, crossfade: 0.25, parts2: [{ start: 0, end: 1 }] },
            repeat2: directLoop,
            keep: true,
        });
        await expect(alternateLoop).toBeHidden();
    });

    test('the second MP3 gets its own repeat buttons and JSON block', async ({ page }) => {
        await page.route('**/audio/songs/**', route => route.fulfill({ status: 404 }));
        await page.route(url => url.pathname.endsWith('/edit-audio-config.js') && !url.searchParams.has('v'),
            route => route.abort());
        await page.goto('/admin/editsong.php?id=0012a');

        const input = page.getByLabel('Audio configuration (JSON)');
        const alternate = page.getByLabel('MP3 Filename 2');
        const alternateButtons = page.locator('#audio-config-alternate-templates');
        const repeat = { start: 5, end: 15, parts: [{ start: 3, end: 7 }], parts2: [{ start: 0, end: 10 }] };

        await alternate.fill('  ');
        await input.fill(JSON.stringify({ repeat, keep: true }));
        await expect(alternateButtons).toBeHidden();

        await alternate.fill('alternate.mp3');
        await input.focus();
        const loop = page.getByRole('button', { name: 'Insert loop for MP3 2', exact: true });
        const parts = page.getByRole('button', { name: 'Insert parts for MP3 2', exact: true });
        const parts2 = page.getByRole('button', { name: 'Insert parts2 for MP3 2', exact: true });
        for (const kind of ['loop', 'parts', 'parts2']) {
            await expect(page.getByRole('button', { name: 'Insert ' + kind, exact: true })).toBeHidden();
        }
        await expect(loop).toBeVisible();
        await expect(parts).toBeVisible();
        await expect(parts2).toBeVisible();

        await loop.click();
        await expect(loop).toBeHidden();
        await expect(parts).toBeVisible();
        await expect(parts2).toBeVisible();
        page.once('dialog', dialog => dialog.accept('1'));
        await parts.click();
        await expect(parts).toBeHidden();
        await expect(parts2).toBeVisible();
        page.once('dialog', dialog => dialog.accept('1'));
        await parts2.click();
        await expect(parts2).toBeHidden();

        const newSection = { start: 0, end: null, crossfade: 1 };
        const both = { repeat, keep: true, repeat2: { ...newSection, parts: [newSection], parts2: [newSection] } };
        expect(JSON.parse(await input.inputValue())).toEqual(both);

        await alternate.clear();
        await input.focus();
        await expect(alternateButtons).toBeHidden();
        expect(JSON.parse(await input.inputValue())).toEqual(both);
    });

    test('repeat insertion leaves invalid JSON alone and selects missing times without MP3 metadata', async ({ page }) => {
        await page.route('**/audio/songs/**', route => route.fulfill({ status: 404 }));
        await page.goto('/admin/editsong.php?id=0012a');
        const input = page.getByLabel('Audio configuration (JSON)');
        const loop = page.getByRole('button', { name: 'Insert loop', exact: true });
        const parts = page.getByRole('button', { name: 'Insert parts', exact: true });
        const status = page.locator('#audio-config-status');

        await input.fill('{"repeat": {');
        await expect(loop).toBeHidden();
        await expect(parts).toBeHidden();
        await expect(status).toContainText('Complete the JSON object');
        await expect(input).toHaveValue('{"repeat": {');

        await input.fill('{"repeat":{"start":0.25},"custom":true}');
        await loop.click();
        expect(JSON.parse(await input.inputValue())).toEqual({
            repeat: { start: 0.25, end: null, crossfade: 1 }, custom: true,
        });
        await expect(status).toHaveText('Enter the missing times in seconds.');
        const selected = await input.evaluate(field => field.value.slice(field.selectionStart, field.selectionEnd));
        expect(selected).toBe('null');

        await page.getByLabel('MP3 Filename 2').focus();
        await expect(parts).toBeHidden();
    });

    test('the admin editor validates, saves and syncs audio configuration', async ({ page, request }) => {
        const id = 'Y912';
        const config = '{"repeat":{"start":34.567,"end":56.432,"crossfade":0.1},"futureOption":true}';
        const getArchive = async () => (await request.get('/admin/download_data.php?fallback_chords=1')).json();
        const getMetadata = async () => (await request.get('/admin/check_update.php?fallback_chords=1')).json();
        const created = await request.post('/admin/addsong_external.php', {
            form: { id, title: 'Loop practice', lyrics: 'A fictional lyric', audio_config: config },
        });
        expect(created.status()).toBe(201);

        try {
            await page.goto('/admin/editsong.php?id=' + id);
            const input = page.getByLabel('Audio configuration (JSON)');
            const save = page.getByRole('button', { name: 'Save', exact: true });
            await expect(input).toHaveValue(config);
            await expect(input).toHaveAttribute('rows', '1');
            expect((await input.boundingBox()).height).toBeLessThan(60);
            const before = await getArchive();

            await input.fill('{"repeat":{"start":2,"end":1}}');
            await save.click();
            await expect(page.locator('.alert-error')).toContainText('valid repeat times');
            expect((await getMetadata()).audio_config_revision).toBe(before.audio_config_revision);

            const updated = config.replace('56.432', '55.123');
            await input.fill(updated);
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            const after = await getArchive();
            expect(after.songs.find(song => song.id === id).audio_config).toBe(updated);
            expect(after.audio_config_revision).not.toBe(before.audio_config_revision);
            expect((await getMetadata()).audio_config_revision).toBe(after.audio_config_revision);

            const parts = '{"repeat":{"parts":[{"start":5,"end":10,"crossfade":1},{"start":15,"end":20,"crossfade":0.5}]}}';
            await input.fill(parts);
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(parts);

            await input.fill('{"repeat":{"parts":[]}}');
            await save.click();
            await expect(page.locator('.alert-error')).toContainText('valid repeat times');
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(parts);

            const parts2 = '{"repeat":{"parts2":[{"start":5,"end":15},{"start":10,"end":20}]}}';
            await input.fill(parts2);
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(parts2);

            await input.fill('{"repeat":{"parts2":[{"start":10,"end":5}]}}');
            await save.click();
            await expect(page.locator('.alert-error')).toContainText('valid repeat times');
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(parts2);

            await input.fill('{"repeat":{"parts2":[{"start":5,"end":20},{"start":10,"end":15}]}}');
            await save.click();
            await expect(page.locator('.alert-error')).toContainText('end times in parts2 must be strictly increasing');
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(parts2);

            const alternate = '{"repeat":{"start":5,"end":15},"repeat2":{"parts":[{"start":2,"end":8}]}}';
            await input.fill(alternate);
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(alternate);

            await input.fill('{"repeat":{"start":5,"end":15},"repeat2":{"parts2":[{"start":5,"end":20},{"start":10,"end":15}]}}');
            await save.click();
            await expect(page.locator('.alert-error')).toContainText('end times in parts2 must be strictly increasing');
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBe(alternate);

            await input.fill('');
            await save.click();
            await expect(page.getByText('Song updated successfully.')).toBeVisible();
            expect((await getArchive()).songs.find(song => song.id === id).audio_config).toBeNull();
        } finally {
            await request.post('/admin/deletesong.php', { form: { id, confirm_delete: 'on' } });
        }
    });

    test('audio manifest matches the selected catalog and existing MP3 downloads', async ({ request }) => {
        const standard = await request.get('/admin/audio_manifest.php');
        expect(standard.status()).toBe(200);
        const { files } = await standard.json();
        expect(files.map(file => file.filename)).toEqual(['river-alternate.mp3', 'river.mp3']);
        const privateCatalog = await request.get('/admin/audio_manifest.php?user=private');
        expect(privateCatalog.status()).toBe(200);
        const privateFiles = (await privateCatalog.json()).files;
        expect(privateFiles.map(file => file.filename)).toEqual(['private rehearsal.mp3', 'river-alternate.mp3', 'river.mp3']);
        expect(privateFiles.slice(1)).toEqual(files);

        for (const file of privateFiles) {
            expect(file.version).toBeGreaterThanOrEqual(file.modifiedAt);
            const url = '/audio/songs/' + encodeURIComponent(file.filename);
            const media = await request.get(url, {
                headers: { 'If-Unmodified-Since': new Date(file.modifiedAt * 1000).toUTCString() },
            });
            expect(media.status()).toBe(200);
            expect((await media.body()).length).toBe(file.bytes);
            expect(Date.parse(media.headers()['last-modified'])).toBe(file.modifiedAt * 1000);
            const stale = await request.get(url, {
                headers: { 'If-Unmodified-Since': new Date((file.modifiedAt - 1) * 1000).toUTCString() },
            });
            expect(stale.status()).toBe(412);
        }
    });

    test('fallback ZIP contains only images needed by the selected catalog', async ({ request }) => {
        const check = async query => (await request.get('/admin/check_update.php', { params: query })).json();
        const catalog = async query => (await request.get('/admin/download_data.php', { params: query })).json();
        const download = params => request.get('/admin/download_chord_fallbacks.php', { params });
        const legacy = await request.get('/admin/download_chords.php');
        const fullArchive = await legacy.body();
        expect(fullArchive.includes(Buffer.from('text-only.jpg'))).toBe(true);
        expect(fullArchive.includes(Buffer.from('private.jpg'))).toBe(true);

        for (const user of ['', 'private']) {
            const query = { fallback_chords: '1', user };
            const data = await catalog(query);
            const manifest = data.chord_fallbacks;
            expect(manifest.files).toEqual(user ? ['invalid.jpg', 'private.jpg', 'river.jpg'] : ['invalid.jpg', 'river.jpg']);
            const metadata = await check(query);
            expect(metadata.chord_fallback_revision).toBe(manifest.revision);
            expect(metadata.tab_count).toBe(data.tab_count);

            const response = await download({ revision: manifest.revision, user });
            expect(response.status()).toBe(200);
            expect(response.headers()['content-disposition']).toContain('chord-fallbacks.zip');
            const archive = await response.body();
            expect(archive.subarray(0, 4)).toEqual(Buffer.from([0x50, 0x4b, 0x03, 0x04]));
            expect(archive.includes(Buffer.from('river.jpg'))).toBe(true);
            expect(archive.includes(Buffer.from('invalid.jpg'))).toBe(true);
            expect(archive.includes(Buffer.from('private.jpg'))).toBe(Boolean(user));
            expect(archive.includes(Buffer.from('text-only.jpg'))).toBe(false);

            expect((await download({ revision: 'stale', user })).status()).toBe(409);
        }
        const query = { fallback_chords: '1' };
        const originalRevision = (await catalog(query)).chord_fallbacks.revision;
        const id = 'Y902';
        const song = await request.post('/admin/addsong_external.php', {
            form: { id, title: 'Image only fixture', lyrics: 'A fictional lyric', tabfilename: 'text-only.jpg' },
        });
        expect(song.status()).toBe(201);
        try {
            const updated = (await catalog(query)).chord_fallbacks;
            expect(updated.files).toContain('text-only.jpg');
            expect(updated.revision).not.toBe(originalRevision);
            expect((await download({ revision: originalRevision })).status()).toBe(409);
            const response = await download({ revision: updated.revision });
            expect(response.status()).toBe(200);
            expect((await response.body()).includes(Buffer.from('text-only.jpg'))).toBe(true);
        } finally {
            const deleted = await request.post('/admin/deletesong.php', { form: { id, confirm_delete: 'on' } });
            expect((await deleted.text())).toContain('Song deleted successfully.');
        }

        const legacyAgain = await request.get('/admin/download_chords.php');
        expect(await legacyAgain.body()).toEqual(fullArchive);
    });

    test('adding, editing and deleting a song refreshes the admin listing', async ({ page }) => {
        const id = 'Y900';
        const row = page.locator('#results tr').filter({ has: page.getByRole('link', { name: id, exact: true }) });
        const editor = page.frameLocator('#modal-content iframe');

        await page.goto('/admin/');
        await expect(page.getByRole('link', { name: 'X001', exact: true })).toBeVisible();
        await page.getByRole('button', { name: 'Add new song' }).click();
        await editor.locator('#song-id').fill(id);
        await editor.locator('#song-title').fill('Temporary practice song');
        await editor.locator('#song-lyrics').fill('A fictional lyric');
        await editor.getByRole('button', { name: 'Save', exact: true }).click();

        await expect(editor.locator('#song-title')).toHaveValue('Temporary practice song');
        await expect(row).toContainText('Temporary practice song');
        await editor.locator('#song-title').fill('Updated practice song');
        await editor.getByRole('button', { name: 'Save', exact: true }).click();
        await expect(page.locator('#modal-main')).toBeHidden();
        await expect(row).toContainText('Updated practice song');

        await row.getByAltText('Edit Song').focus();
        await page.keyboard.press('Enter');
        await editor.getByRole('button', { name: 'Delete', exact: true }).click();
        await expect(editor.locator('#confirm-delete-btn')).toBeDisabled();
        await editor.locator('#confirm-delete-checkbox').check();
        await editor.locator('#confirm-delete-btn').click();
        await expect(page.locator('#modal-main')).toBeHidden();
        await expect(row).toHaveCount(0);
    });

    test('the Android upload endpoint accepts local songs and rejects duplicate IDs', async ({ request }) => {
        const endpoint = '/admin/addsong_external.php';
        const id = 'Y901';
        const form = { id, title: 'Uploaded practice song', lyrics: 'First line', lyrics_paged: 'First page' };

        expect((await request.get(endpoint)).status()).toBe(405);
        expect((await request.post(endpoint, { form: { ...form, lyrics: ' ' } })).status()).toBe(400);
        expect((await request.post(endpoint, { form: { ...form, id: '0901' } })).status()).toBe(403);

        const created = await request.post(endpoint, { form });
        expect(created.status()).toBe(201);
        try {
            expect((await request.post(endpoint, { form })).status()).toBe(409);
            const sync = await request.get('/admin/download_data.php');
            expect(sync.status()).toBe(200);
            expect((await sync.json()).songs.find(song => song.id === id))
                .toMatchObject(form);
        } finally {
            const deleted = await request.post('/admin/deletesong.php', {
                form: { id, confirm_delete: 'on' },
            });
            expect((await deleted.text())).toContain('Song deleted successfully.');
        }
    });
});
