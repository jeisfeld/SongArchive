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

$diagnostics[] = 'Song ID: ' . $id;
$diagnostics[] = 'Word source: ' . $document;
$diagnostics[] = 'Python importer: ' . $importer;

$stdout = extractionAttempt(static fn() => tmpfile(), $diagnostics);
$stderr = extractionAttempt(static fn() => tmpfile(), $diagnostics);
if ($stdout === false || $stderr === false) {
	$diagnostics[] = 'PHP temporary directory: ' . sys_get_temp_dir();
	extractionError(503, 'PHP could not open temporary files for Python’s output.', $diagnostics);
}

$process = extractionAttempt(static function () use ($importer, $document, $id, $stdout, $stderr) {
	// Use independent files for both streams so Python never waits for PHP to drain a pipe.
	return proc_open(
		['python3', '-u', '-X', 'utf8', $importer, $document, '--exact-id', '--song', $id],
		[
			0 => ['file', '/dev/null', 'r'],
			1 => ['file', stream_get_meta_data($stdout)['uri'], 'wb'],
			2 => ['file', stream_get_meta_data($stderr)['uri'], 'wb'],
		],
		$pipes
	);
}, $diagnostics);
if (!is_resource($process)) {
	$diagnostics[] = 'PHP worker PATH: ' . (getenv('PATH') ?: '(unset)');
	extractionError(503, 'PHP could not start the Python process.', $diagnostics);
}
$status = extractionAttempt(static fn() => proc_close($process), $diagnostics);
$stdoutSize = extractionAttempt(static fn() => fstat($stdout), $diagnostics)['size'] ?? null;
$stderrSize = extractionAttempt(static fn() => fstat($stderr), $diagnostics)['size'] ?? null;
// Keep the end of stderr, where the importer reports its failure after any Word warnings.
$details = extractionAttempt(
	static fn() => stream_get_contents($stderr, 4096, max(0, ($stderrSize ?? 0) - 4096)),
	$diagnostics
);
fclose($stderr);

$diagnostics[] = 'Python exit status: ' . $status;
$diagnostics[] = sprintf('Python output: stdout %s bytes, stderr %s bytes.', $stdoutSize ?? 'unknown', $stderrSize ?? 'unknown');
if ($details === false) {
	$diagnostics[] = 'PHP could not read Python’s error output.';
} elseif (trim($details) !== '') {
	$diagnostics[] = 'Python stderr' . ($stderrSize > 4096 ? ' (last 4096 bytes)' : '') . ":\n" . trim($details);
} else {
	$diagnostics[] = 'Python produced no error text.';
}

if ($status === 3) {
	extractionError(404, 'No chord sheet for ' . $id . ' was found in Chants.docx.', $diagnostics);
}
if ($status !== 0) {
	if ($status === 120) {
		$diagnostics[] = 'Exit status 120 can mean Python failed while flushing its output. Check free space and write access in the PHP temporary directory: ' . sys_get_temp_dir();
		$diagnostics[] = 'PHP worker PATH: ' . (getenv('PATH') ?: '(unset)');
	}
	error_log('Word chord extraction failed: ' . implode("\n", $diagnostics));
	if ($status === 127) {
		$diagnostics[] = 'PHP worker PATH: ' . (getenv('PATH') ?: '(unset)');
		extractionError(503, 'PHP could not run python3.', $diagnostics);
	}
	extractionError(422, 'The Python importer could not extract the chord markup.', $diagnostics);
}

require_once __DIR__ . '/../chord_markup.php';
$output = extractionAttempt(static fn() => stream_get_contents($stdout, -1, 0), $diagnostics);
fclose($stdout);
$sheets = $output === false ? null : json_decode($output);
$jsonError = $output === false ? 'PHP could not read the importer’s standard output.' : json_last_error_msg();
$sheet = $sheets->{$id} ?? null;
if (!validChordSheet($sheet)) {
	$diagnostics[] = 'Importer JSON: ' . ($jsonError === 'No error' ? 'No valid sheet for ' . $id : $jsonError);
	extractionError(422, 'The Word importer did not return a valid chord sheet.', $diagnostics);
}
echo json_encode(['sheet' => $sheet], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
