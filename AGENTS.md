# Working on Circle Song Archive

## Git workflow

- Before starting a new task, switch to `master` and pull the latest changes from `origin`.
- Do all work on a feature branch. Use simple branch names without nested prefixes.
- Continue work on the existing feature branch unless the maintainer explicitly asks you to switch.
- Commit and push the feature branch whenever you complete a piece of work.
- Unless the maintainer specifies another base, create new branches from `master` after pulling the latest changes from `origin`.
- Never update `master`, locally or remotely, except by pulling.

## Repository guidance

- Start with [README.md](README.md) and [docs/behavior.md](docs/behavior.md). The project contains an Android app, an optional companion APK, and a PHP website. Changes to song IDs, fields, or sync responses can affect both the website and installed Android clients.
- Follow [docs/testing.md](docs/testing.md). For Android changes run the Gradle JVM suite and build the affected APKs. For web changes run Playwright against the disposable fixture stack. For search, database, and favorites changes on Android, also run the Room tests when a device or emulator is available.
- Add or extend a regression test for user-visible behavior you change. Use synthetic fixtures and local test credentials. Keep production song data, account credentials, and service keys out of tests and commits.
- Preserve existing song IDs and persisted data formats. Review Room migrations and Android/web compatibility when changing persisted fields or response formats. Update the behavior documentation when the user-facing workflow or data contract changes.
- Report which checks ran and which require a device, a configured service, or a manual check.
