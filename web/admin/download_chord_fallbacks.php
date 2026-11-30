<?php
require_once __DIR__ . '/../db_config.php';
require_once __DIR__ . '/chord_fallbacks.php';

header('Cache-Control: no-store');
$temporary = null;
try {
    $sql = "SELECT tabfilename, chordmarkup FROM songs WHERE tabfilename IS NOT NULL";
    if (trim($_GET['user'] ?? '') !== 'private') {
        $sql .= " AND id NOT LIKE 'X%'";
    }
    $images = chordFallbackImages($conn->query($sql));
    $conn->close();
    if (($_GET['revision'] ?? '') !== chordFallbackRevision($images)) {
        http_response_code(409);
        exit;
    }

    if ($images === []) {
        // ZIP end-of-central-directory record for an archive with zero entries.
        $emptyArchive = "PK\x05\x06" . str_repeat("\0", 18);
        $size = strlen($emptyArchive);
    } else {
        $temporary = tempnam(sys_get_temp_dir(), 'chord-fallbacks-');
        if ($temporary === false) {
            throw new RuntimeException('Could not allocate a temporary chord archive');
        }
        $archive = new PharData($temporary . '.zip', 0, null, Phar::ZIP);
        foreach ($images as $name => $digest) {
            $contents = file_get_contents(__DIR__ . '/../img/songs/' . $name);
            if ($contents === false || hash('sha256', $contents) !== $digest) {
                http_response_code(409);
                return;
            }
            $archive->addFromString($name, $contents);
        }
        $size = filesize($temporary . '.zip');
    }

    header('Content-Type: application/zip');
    header('Content-Disposition: attachment; filename="chord-fallbacks.zip"');
    header('Content-Length: ' . $size);
    if ($images === []) {
        echo $emptyArchive;
    } else {
        readfile($temporary . '.zip');
    }
} catch (Throwable $error) {
    error_log($error->getMessage());
    http_response_code(500);
} finally {
    if ($temporary) {
        if (is_file($temporary . '.zip')) {
            unlink($temporary . '.zip');
        }
        unlink($temporary);
    }
}
