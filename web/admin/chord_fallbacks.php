<?php
require_once __DIR__ . '/../chord_markup.php';

function chordFallbackImages(iterable $songs): array {
    $directory = __DIR__ . '/../img/songs/';
    $images = [];
    foreach ($songs as $song) {
        $name = $song['tabfilename'];
        if ($name === null || !str_ends_with(strtolower($name), '.jpg')
            || basename($name) !== $name || str_contains($name, '\\') || str_contains($name, "\0")
            || isset($images[$name]) || viewableChordMarkup($song['chordmarkup']) !== null
            || !is_file($directory . $name)) {
            continue;
        }
        $digest = hash_file('sha256', $directory . $name);
        if ($digest === false) {
            throw new RuntimeException('Could not read a chord image');
        }
        $images[$name] = $digest;
    }
    ksort($images, SORT_STRING);
    return $images;
}

function chordFallbackRevision(array $images): string {
    $hash = hash_init('sha256');
    foreach ($images as $name => $digest) {
        hash_update($hash, $name . "\0" . $digest . "\0");
    }
    return hash_final($hash);
}

function chordFallbackTabCount(array $songs): int {
    return count(array_filter($songs, static fn($song) => $song['tabfilename'] !== null));
}
