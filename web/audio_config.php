<?php
function validAudioConfig($config): bool {
    if (!is_object($config)) {
        return false;
    }
    foreach (['repeat', 'repeat2'] as $key) {
        if (property_exists($config, $key) && !validAudioRepeat($config->$key)) {
            return false;
        }
    }
    return true;
}

function validAudioRepeat($repeat): bool {
    if (!is_object($repeat)) {
        return false;
    }
    foreach (['parts2', 'parts'] as $key) {
        if (!property_exists($repeat, $key)) {
            continue;
        }
        $parts = $repeat->$key;
        if (!is_array($parts) || $parts === []) {
            return false;
        }
        $previousEnd = null;
        foreach ($parts as $part) {
            if (!validAudioRepeatPart($part)) {
                return false;
            }
            if ($key === 'parts2') {
                $end = round($part->end * 1000);
                if ($previousEnd !== null && $end <= $previousEnd) {
                    return false;
                }
                $previousEnd = $end;
            }
        }
    }
    return property_exists($repeat, 'parts2') || property_exists($repeat, 'parts') || validAudioRepeatPart($repeat);
}

function validAudioRepeatPart($part): bool {
    if (!is_object($part)) {
        return false;
    }
    $start = $part->start ?? null;
    $end = $part->end ?? null;
    $crossfade = property_exists($part, 'crossfade') ? $part->crossfade : 0;
    foreach ([$start, $end, $crossfade] as $seconds) {
        if ((!is_int($seconds) && !is_float($seconds)) || !is_finite($seconds) ||
                $seconds < 0 || $seconds >= 9e12) {
            return false;
        }
    }
    return round($end * 1000) > round($start * 1000);
}

// Queries supply songs in ID order.
function audioConfigRevision(iterable $songs): string {
    $hash = hash_init('sha256');
    foreach ($songs as $song) {
        if (!empty($song['audio_config'])) {
            hash_update($hash, $song['id'] . "\0" . $song['audio_config'] . "\0");
        }
    }
    return hash_final($hash);
}
