<?php
header("Content-Type: application/json");
header("Access-Control-Allow-Origin: *"); 

// Include database config
require_once __DIR__ . "/../db_config.php";
require_once __DIR__ . "/../chord_markup.php";
require_once __DIR__ . "/../audio_config.php";

if ($conn->connect_error) {
    die(json_encode(["error" => "Database connection failed"]));
}

$response = [
		'tab_count' => null,
		'chords_zip_size' => null,
];

$sql = "SELECT COUNT(*) as count FROM songs WHERE tabfilename IS NOT NULL";
$result = $conn->query($sql);
if ($result) {
	$row = $result->fetch_assoc();
	$response['tab_count'] = (int) $row['count'];
}
$includeFallbacks = ($_GET['fallback_chords'] ?? '') === '1';
$markupSql = $includeFallbacks
    ? "SELECT id, chordmarkup, tabfilename, audio_config FROM songs WHERE 1=1"
    : "SELECT id, chordmarkup FROM songs WHERE chordmarkup IS NOT NULL";
if (trim($_GET['user'] ?? '') !== 'private') {
	$markupSql .= " AND id NOT LIKE 'X%'";
}
$markupResult = $conn->query($markupSql . " ORDER BY id");
if ($markupResult) {
	$rows = $markupResult->fetch_all(MYSQLI_ASSOC);
	$response['chord_markup_revision'] = chordMarkupRevision($rows);
    if ($includeFallbacks) {
        require_once __DIR__ . '/chord_fallbacks.php';
        $response['audio_config_revision'] = audioConfigRevision($rows);
        $response['tab_count'] = chordFallbackTabCount($rows);
        $response['chord_fallback_revision'] = chordFallbackRevision(chordFallbackImages($rows));
        header('Cache-Control: no-store');
    }
}
$conn->close();

$zipPath = __DIR__ . '/../chords.zip';
if (file_exists($zipPath)) {
	$response['chords_zip_size'] = filesize($zipPath);
}

// Send JSON response
echo json_encode($response);
?>
