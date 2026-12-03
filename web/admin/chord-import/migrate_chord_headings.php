<?php
$cli = PHP_SAPI === 'cli';
if ($cli) {
    $apply = $argc === 2 && $argv[1] === '--apply';
    if ($argc !== 1 && !$apply) {
        fwrite(STDERR, "Usage: php migrate_chord_headings.php [--apply]\n");
        exit(2);
    }
} else {
    header('Cache-Control: no-store');
    header('Content-Type: text/html; charset=UTF-8');
    header('X-Frame-Options: DENY');
    if (empty($_SERVER['REMOTE_USER'])) {
        http_response_code(403);
        exit('Admin authentication is required.');
    }
    $method = $_SERVER['REQUEST_METHOD'];
    if (!in_array($method, ['GET', 'POST'], true)) {
        header('Allow: GET, POST');
        http_response_code(405);
        exit;
    }
    session_name('chord_heading_migration');
    if (!session_start([
        'use_strict_mode' => 1,
        'cookie_httponly' => true,
        'cookie_samesite' => 'Strict',
        'cookie_secure' => !empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off',
    ])) {
        http_response_code(500);
        exit('Could not start the migration session.');
    }
    $apply = $method === 'POST';
    $token = $_SESSION['migration_token'] ??= bin2hex(random_bytes(32));
    if ($apply) {
        $submittedToken = $_POST['migration_token'] ?? null;
        if (!is_string($submittedToken) || !hash_equals($token, $submittedToken)) {
            http_response_code(403);
            exit('Open the migration page again to review and apply the changes.');
        }
        unset($_SESSION['migration_token']);
    }
    session_write_close();
}

require_once __DIR__ . '/../../chord_markup.php';
mysqli_report(MYSQLI_REPORT_ERROR | MYSQLI_REPORT_STRICT);

$changedIds = [];
$invalidIds = [];
try {
    require_once __DIR__ . '/../../db_config.php';
    mysqli_report(MYSQLI_REPORT_ERROR | MYSQLI_REPORT_STRICT);
    if ($conn->connect_error) {
        throw new RuntimeException($conn->connect_error);
    }
    if ($apply) {
        $conn->begin_transaction();
    }

    $rows = $conn->query(
        'SELECT id, chordmarkup FROM songs WHERE chordmarkup IS NOT NULL ORDER BY id' . ($apply ? ' FOR UPDATE' : '')
    );
    $update = $apply ? $conn->prepare('UPDATE songs SET chordmarkup = ? WHERE id = ?') : null;
    while ($row = $rows->fetch_assoc()) {
        $sheet = json_decode($row['chordmarkup']);
        if (!validChordSheet($sheet)) {
            if (is_object($sheet) && property_exists($sheet, 'headingRuns')) {
                $invalidIds[] = $row['id'];
            }
            continue;
        }
        $compact = compactChordHeading($sheet);
        if ($compact === $sheet) {
            continue;
        }
        if ($update !== null) {
            $markup = json_encode($compact, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_THROW_ON_ERROR);
            $update->bind_param('ss', $markup, $row['id']);
            $update->execute();
        }
        $changedIds[] = $row['id'];
    }
    if ($apply) {
        $conn->commit();
    }
} catch (Throwable $error) {
    if ($apply && isset($conn) && !$conn->connect_error) {
        $conn->rollback();
    }
    if ($cli) {
        fwrite(STDERR, $error->getMessage() . "\n");
        exit(1);
    }
    error_log($error->getMessage());
    http_response_code(500);
    exit('The migration failed. See the PHP error log for details.');
}

$summary = sprintf('%d chord headings %s.', count($changedIds), $apply ? 'migrated' : 'would be migrated');
if ($cli) {
    foreach ($invalidIds as $id) {
        fwrite(STDERR, "Skipped invalid chord sheet: $id\n");
    }
    if (!$apply && $changedIds) {
        echo implode("\n", $changedIds) . "\n";
    }
    echo $summary . "\n";
    exit;
}
?>
<!doctype html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Migrate chord headings</title>
</head>
<body>
    <h1>Migrate chord headings</h1>
    <p><?= htmlspecialchars($summary) ?></p>
    <?php if ($changedIds): ?>
        <p>Song IDs: <?= htmlspecialchars(implode(', ', $changedIds)) ?></p>
    <?php endif; ?>
    <?php if ($invalidIds): ?>
        <p>Invalid sheets skipped: <?= htmlspecialchars(implode(', ', $invalidIds)) ?></p>
    <?php endif; ?>
    <?php if (!$apply && $changedIds): ?>
        <p>Back up the database before applying the migration.</p>
        <form method="post">
            <input type="hidden" name="migration_token" value="<?= htmlspecialchars($token) ?>">
            <button type="submit">Apply migration</button>
        </form>
    <?php elseif ($apply): ?>
        <p><a href="migrate_chord_headings.php">Run a new dry run</a></p>
    <?php endif; ?>
</body>
</html>
