# PyDa verification

## Version 0.3.0

The offline Gradle release build and Android 15 x86-64 emulator instrumentation completed successfully (11 tests). The signed release APK installed over the existing instrumented app and cold-launched successfully. Android build tools verified APK alignment, the PyDa label, version code 3, ARM64 and x86-64 libraries, and the same SHA-256 signing certificate as the published 0.2.0 APK.

The local and deployed landing pages were exercised in Chromium at 360 × 800, 768 × 1024 and 1440 × 960. Checks covered navigation, overflow, all release links, the three application screenshots, scroll-triggered reveals and reduced-motion preferences. Anonymous downloads of the published APK, source archive and checksum file matched the local artifacts byte for byte by SHA-256. The latest-release URL resolved to v0.3.0 and v0.2.0 remained available.

## Version 0.2.0

The Android 15 emulator installed 0.2.0 over the existing application. The instrumented suite completed successfully. Its new UI workflow saved a file revision, ran a discovered unit test, selected a single test to rerun, started a Python HTTP server, loaded the served heading in the native app's localhost WebView and opened the GitHub sign-in screen. The new host tests checked failure source lines, individual test selection, launch arguments, custom environment variables, working directories, composite foreign-key JOINs, and clone/push/pull with a disposable Git transport. Live private-repository access and device-code authentication need a user's GitHub grant. The Android 11 and alternate-runtime checks below were performed for the preceding 0.1.0 release.

## Foundation checks

The Android debug build targets API 35 and includes ARM64 and x86-64 native binaries. Device execution was verified on x86-64 emulators. Physical ARM hardware and production release signing require separate validation.

| Check | Observed result |
| --- | --- |
| Android 15 phone, networking disabled | Bundled CPython execution, simultaneous sessions, stop, interactive stdin, SQLite, formatter, native editor, Git, Markdown, project wheel installation, cloud profile encryption and invalid connection handling passed. |
| Additional interpreters | Android 15 and Android 11 installed and verified the catalog archives for Python 3.11, 3.12 and 3.13. Each selected interpreter reported the expected patch release, read input and executed a SQLite query. |
| Editor to database UI | On Android 15 and Android 11 the test opened a Python file, pressed Run, navigated to the database made by the script, browsed the saved record and inspected its schema. |
| Compact layout | The editor-to-database workflow also passed on a 320 dp wide Android 15 phone configuration. |
| Online installation | The Android 15 emulator downloaded and verified Python 3.13 via Maven Central and installed colorama 0.4.6 from PyPI. |
| Host tooling | Eight Python tests cover script execution, independent stop, debugger interaction, package installation and removal, SQLite operations, SQL/CSV round trips, folding, navigation and LSP framing. Gradle unit tests cover project files and indentation settings. |
| Cloud services | Client key validation, local encryption and failure paths were exercised. Live Firebase and Supabase authentication, reads and writes require user-owned projects and were not exercised. |

The network test is gated by the instrumentation argument `network=true`. Local suites run separately. For reproducible alternate-runtime testing, supply the archives named and hashed in `app/src/main/assets/runtimes.json` with `-PruntimeTestArchives=PATH`. The test archives are excluded from the application APK.
