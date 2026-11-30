<?php
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

try {
    require_once __DIR__ . '/../db_config.php';
    if ($conn->connect_error) {
        throw new RuntimeException('Database unavailable');
    }

    $audioDirectory = realpath(__DIR__ . '/../audio/songs');
    if ($audioDirectory === false || !is_dir($audioDirectory) || !is_readable($audioDirectory)) {
        throw new RuntimeException('Audio directory unavailable');
    }

    // Use the same catalog scope as download_data.php.
    $private = ($_GET['user'] ?? null) === 'private';
    $result = $conn->query(
        "SELECT mp3filename, mp3filename2 FROM songs" . ($private ? "" : " WHERE id NOT LIKE 'X%'")
    );
    if ($result === false) {
        throw new RuntimeException('Audio catalog unavailable');
    }

    $files = [];
    $seen = [];
    while ($song = $result->fetch_assoc()) {
        foreach ([$song['mp3filename'], $song['mp3filename2']] as $filename) {
            if ($filename === null || isset($seen[$filename]) ||
                !preg_match('/\.mp3$/iD', $filename) || basename($filename) !== $filename ||
                strpos($filename, '\\') !== false || strpos($filename, "\0") !== false) {
                continue;
            }
            $seen[$filename] = true;

            $path = realpath($audioDirectory . DIRECTORY_SEPARATOR . $filename);
            if ($path === false || dirname($path) !== $audioDirectory || !is_file($path) || !is_readable($path)) {
                continue;
            }

            $stat = stat($path);
            if ($stat === false || $stat['size'] <= 0) {
                continue;
            }

            $files[] = [
                'filename' => $filename,
                'bytes' => $stat['size'],
                'modifiedAt' => $stat['mtime'],
                // ctime also detects a replacement that preserves the source file's mtime.
                'version' => max($stat['mtime'], $stat['ctime']),
            ];
        }
    }

    usort($files, static function ($left, $right) {
        return strcmp($left['filename'], $right['filename']);
    });
    $json = json_encode(['files' => $files]);
    if ($json === false) {
        throw new RuntimeException('Could not encode the audio catalog');
    }
    echo $json;
} catch (Throwable $error) {
    error_log('Audio manifest: ' . $error->getMessage());
    http_response_code(503);
    echo '{"error":"Audio catalog unavailable"}';
}
