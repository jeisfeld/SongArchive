function decodeFavoriteList(token) {
	if (token.length > 32000 || !/^[A-Za-z0-9_-]+$/.test(token)) return null;
	let payload;
	try {
		const bytes = Uint8Array.from(atob(token.replace(/-/g, '+').replace(/_/g, '/')), char => char.charCodeAt(0));
		payload = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
	} catch {
		return null;
	}
	if (payload?.v !== 1 || typeof payload.name !== 'string' || !payload.name.trim() ||
		typeof payload.ordered !== 'boolean' || !Array.isArray(payload.entries)) return null;

	const ids = new Set();
	const entries = [];
	for (const row of payload.entries) {
		if (!Array.isArray(row) || row.length < 1 || row.length > 4) return null;
		const [id, customTitle, transposition, capo] = row;
		if (typeof id !== 'string' || !/^(?:[X0-9][0-9]{3}[A-Za-z]?|Y[0-9]{3,})$/.test(id) || ids.has(id) ||
			(customTitle != null && typeof customTitle !== 'string') ||
			(transposition != null && (!Number.isInteger(transposition) || transposition < -5 || transposition > 6)) ||
			(capo != null && (!Number.isInteger(capo) || capo < 0 || capo > 20))) return null;
		ids.add(id);
		entries.push({ id, customTitle, transposition: transposition ?? 0, capo: capo ?? null });
	}
	return { name: payload.name, entries };
}
