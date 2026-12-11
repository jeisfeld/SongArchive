<?php
function validAudioConfig($config): bool {
    if (!is_object($config)) {
        return false;
    }
    if (!property_exists($config, 'repeat')) {
        return true;
    }
    $repeat = $config->repeat;
    if (!is_object($repeat)) {
        return false;
    }
    $start = $repeat->start ?? null;
    $end = $repeat->end ?? null;
    $crossfade = property_exists($repeat, 'crossfade') ? $repeat->crossfade : 0;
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
