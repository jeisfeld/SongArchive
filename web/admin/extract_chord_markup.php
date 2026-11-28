<?php
header('Content-Type: application/json; charset=UTF-8');
header('Cache-Control: no-store');

function extractionError(int $status, string $message, array $diagnostics = []): void {
	http_response_code($status);
	echo json_encode(
		['error' => $message, 'diagnostics' => $diagnostics],
		JSON_INVALID_UTF8_SUBSTITUTE | JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES
	);
	exit;
}

if (empty($_SERVER['REMOTE_USER'])) {
	extractionError(403, 'Admin authentication is required.');
}
if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
	header('Allow: POST');
	extractionError(405, 'Use POST to extract a chord sheet.');
}

$id = $_POST['id'] ?? null;
if (!is_string($id) || !preg_match('/\A[XY0-9][0-9]{3}[a-z]?\z/iD', $id)) {
	extractionError(400, 'This song ID is outside the Word importer’s supported format.');
}
$id = strtoupper(substr($id, 0, 1)) . strtolower(substr($id, 1));

function extractionAttempt(callable $operation, array &$warnings) {
	set_error_handler(static function ($severity, $message) use (&$warnings) {
		$warnings[] = $message;
		return true;
	}, E_WARNING);
	try {
		return $operation();
	} finally {
		restore_error_handler();
	}
}

function checkExtractionFile(string $path, array &$diagnostics): void {
	$warnings = [];
	if (!extractionAttempt(static fn() => is_file($path), $warnings)) {
		$diagnostics[] = 'PHP could not find or access this file: ' . $path;
	} elseif (!extractionAttempt(static fn() => is_readable($path), $warnings)) {
		$diagnostics[] = 'The PHP web server cannot read this file: ' . $path;
	}
	array_push($diagnostics, ...$warnings);
}

$document = dirname(__DIR__) . '/Chants.docx';
$diagnostics = [];
checkExtractionFile($document, $diagnostics);
if ($diagnostics) {
	extractionError(404, 'Place a readable Chants.docx in the website root.', $diagnostics);
}

$importDirectory = __DIR__ . '/chord-import';
$importer = $importDirectory . '/import_chants.py';
foreach (['proc_open', 'proc_close', 'tmpfile'] as $function) {
	if (!function_exists($function)) {
		$diagnostics[] = 'PHP function ' . $function . ' is disabled or unavailable for web requests.';
	}
}
checkExtractionFile($importer, $diagnostics);
if ($diagnostics) {
	extractionError(503, 'The Word importer cannot run with the current PHP setup.', $diagnostics);
}

$stderr = extractionAttempt(static fn() => tmpfile(), $diagnostics);
if ($stderr === false) {
	extractionError(503, 'PHP could not open a temporary file for Python’s error output.', $diagnostics);
}

$process = extractionAttempt(static function () use ($importer, $document, $id, $stderr, &$pipes) {
	return proc_open(
		['python3', $importer, $document, '--exact-id', '--song', $id],
		[0 => ['file', '/dev/null', 'r'], 1 => ['pipe', 'w'], 2 => $stderr],
		$pipes
	);
}, $diagnostics);
if (!is_resource($process)) {
	fclose($stderr);
	$diagnostics[] = 'PHP worker PATH: ' . (getenv('PATH') ?: '(unset)');
	extractionError(503, 'PHP could not start the Python process.', $diagnostics);
}
$output = stream_get_contents($pipes[1]);
fclose($pipes[1]);
$status = proc_close($process);
// Keep the end of stderr, where the importer reports its failure after any Word warnings.
$stderrSize = fstat($stderr)['size'];
fseek($stderr, max(0, $stderrSize - 4096));
$details = trim((string) stream_get_contents($stderr));
fclose($stderr);

$diagnostics[] = 'Python exit status: ' . $status;
if ($details !== '') {
	$diagnostics[] = $details;
}

if ($status === 3) {
	extractionError(404, 'No chord sheet for ' . $id . ' was found in Chants.docx.', $diagnostics);
}
if ($status !== 0) {
	error_log('Word chord extraction failed: ' . implode("\n", $diagnostics));
	if ($status === 127) {
		$diagnostics[] = 'PHP worker PATH: ' . (getenv('PATH') ?: '(unset)');
		extractionError(503, 'PHP could not run python3.', $diagnostics);
	}
	extractionError(422, 'The Python importer could not extract the chord markup.', $diagnostics);
}

require_once __DIR__ . '/../chord_markup.php';
$sheets = $output === false ? null : json_decode($output);
$jsonError = $output === false ? 'PHP could not read the importer’s standard output.' : json_last_error_msg();
$sheet = $sheets->{$id} ?? null;
if (!validChordSheet($sheet)) {
	$diagnostics[] = 'Importer JSON: ' . ($jsonError === 'No error' ? 'No valid sheet for ' . $id : $jsonError);
	extractionError(422, 'The Word importer did not return a valid chord sheet.', $diagnostics);
}
echo json_encode(['sheet' => $sheet], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
