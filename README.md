# PyDa — Python Development Anywhere

[PyDa website](https://arjunren.github.io/PyDa/) · [Download the Android APK](https://github.com/Arjunren/PyDa/releases/latest) · [Arjunrenvon on GitHub](https://github.com/Arjunren) · [MIT license](LICENSE)

PyDa is a native mobile Python IDE. The editor, terminals, packages that have already been installed, Git history and SQLite manager work offline. The Android application includes CPython 3.14, autopep8 and SQLite in the APK.

## First run

1. Open the latest release, expand **Assets**, and install the PyDa APK on a 64-bit ARM or x86-64 device running Android 8.0 or newer. Existing 0.2.0 users can install it as an update.
2. On a fresh install of 0.4.0, choose a theme, editor font size and indentation in **Welcome to PyDa**, or tap **Skip setup** to use the defaults. Settings lets you change these later. On the dashboard, select **Open workspace** or use **New project** to choose a template.
3. Open a Python file and press the green **Run** button. Output appears below the editor. Drag the separator to resize the terminal.
4. Open **Data** and select a project database to browse its first table. Use the table selector to switch tables, tap a column heading to sort, or use the pencil to edit a row. **Create database** starts an empty file. **Open database** imports a copy from your device. The SQL tab executes one statement at a time. Transfer handles SQL files, CSV and backup copies.
5. Use **Projects** to import a folder through Android's system picker. Imports create private working copies. Export a ZIP to take your work off the device. Source ZIP exports omit installed dependencies, interpreter caches and Git metadata. A SQLite backup captures a consistent snapshot of an active database.

From 0.4.0, opening PyDa online checks GitHub for a stable release at most once per day. **View release** opens the official download page. **Remind me later** snoozes that version for 24 hours. Local editing and execution work offline.

## Project tools

### Workspace tools in 0.5.0

Open the command palette from the toolbar or press **Ctrl+Shift+P** to find files, projects, screens, tests, and saved run configurations. **Problems** checks project Python files and includes failures from the last test run. Tap a location to open it or **Explain** to ask the local assistant.

**Project snapshots** save project files and SQLite backups outside the working tree. Select a snapshot to see changed paths, then restore a file or the listed changes. Restoring creates a recovery snapshot first. **Rename symbol** uses the Python editor cursor and shows Rope's cross-file diff before applying it.

In a debug session, enter `break 12 if total > 5`, `watch total`, or `unwatch total`. In the database SQL tab, **Query plan** shows SQLite's access plan and time for up to 100 preview rows. **Preview migration** shows the schema changes for one table or index statement. Confirming the migration creates a backup alongside the project database.

In a terminal, run `git help` to list the supported commands. Use `git add FILE` and `git commit -m "message"` to commit locally. For GitHub operations, sign in with your token in the GitHub panel, then use `git clone owner/repository`, `git pull`, or `git push`. Clone creates a sibling project. Remotes use the current branch and token from the active PyDa session.

**Local AI** downloads an optional model directly from its publisher and verifies its SHA-256 hash. Choose Qwen3 1.7B, Qwen2.5-Coder 1.5B, 3B, or 7B. The 3B download displays its Qwen Research license. After download, prompts and generation stay on the device. Select code and use the editor's AI action, or enter a traceback in the assistant. Review a proposed file change before applying it. The APK includes the llama.cpp b6500 engine for ARM64 and x86-64. Generation speed and usable context depend on device memory and processor.

Open the navigation drawer to access the following screens.

| Screen | Workflow |
| --- | --- |
| Test runner | Run discovered unittest cases in the selected project's Python environment. Rerun a case or jump to the project line of a failure. |
| File history | Open a text file, then view its previous saved versions beside the current text. Restoring a version checkpoints the current file. Up to 30 revisions per file path are retained privately on the device. |
| Relationships | Select a SQLite database in Data, then open Relationships. Follow the lines between tables and tap a foreign key to preview its JOIN. Composite keys are supported. |
| Run configurations | Save a script or module, arguments, project-relative working directory and string-valued environment variables. Configurations are stored locally per project. |
| Localhost preview | Start a Python HTTP server or run your own server from a terminal. Open its localhost URL. Switch to logs on phones or see the terminal alongside the page on tablets. |
| GitHub | Authenticate, browse available repositories, clone a private repository, pull fast-forward changes, or push the current branch. Commit changes first using Developer tools. |

GitHub sign-in accepts a fine-grained token limited to your chosen repositories, or a registered GitHub App client ID with device flow enabled. For a GitHub App, install it on the intended repositories first. Read access to repository contents allows clone and pull. Write access is needed for push and branch protection still applies. The app keeps the access token in memory until sign-out or process exit. Pull requires a clean working tree. A divergent branch requires reconciliation before pull or push.

Terminal suggestions appear immediately above the command input. Tap a suggestion to fill the input, then tap Send to run it.

## Editor and processes

Use the toolbar to format, search, replace, undo, redo, set breakpoints or open the foldable source view. Folding and same-file navigation use an embedded Python language server. Built-in signatures and suggestions update as you type. Formatting, diagnostics and language tools use the bundled Python grammar. Press F5 to run and Ctrl+S to save with a hardware keyboard.

Each of the five terminal slots has a separate execution process and output buffer. Run a script, start a Python REPL, serve a project over loopback, or invoke pip. Interactive input goes to the running command. Switching tabs preserves output. Stopping a process ends its interpreter. Android may reclaim processes when the app is backgrounded. Scripts and extensions run with the app's permissions.

```text
python main.py
python
python --version
python -m http.server 8000 --bind 127.0.0.1
pip install requests
pip install --no-index --find-links . package_name
pip list
pip uninstall requests
debug main.py 12
```

The debugger accepts `next`, `step`, `out`, `continue`, `locals` and `stack`. The terminal supports the Python, pip and debug entry points. Shell pipelines and desktop command-line tools require a different environment.

## Python environments

Settings lists the bundled interpreter and runtime distributions matching the device ABI and minimum API. Select an installed version per project. Subsequent terminal commands use that interpreter. Each project has separate package storage for each interpreter version. The package manager supports wheels compatible with that Python and Android ABI. Desktop Linux wheels and source builds require a different toolchain. Availability of packages with native dependencies varies by version.

Additional interpreters are downloaded from Maven Central and checked against the SHA-256 digests shipped in the APK. Installation uses a staging directory. For offline installation, import both catalog ZIPs for the desired version (the ABI ZIP and the stdlib-pyc ZIP) into one project folder, then select **Install offline**. Settings offers verification and removal. The catalog is in `app/src/main/assets/runtimes.json`.

## Cloud connections

Use Cloud connections from the drawer or the Data screen. Supabase supports hosted HTTPS project URLs, publishable or legacy anon keys, email/password sign-in, PostgREST reads and record inserts. Set filters using PostgREST query parameters. Firestore uses collection paths and typed REST document fields. Realtime Database supports named paths and checks the ETag before replacing data. Reads and writes use the current user's permissions. Configure Firebase rules or Supabase row-level security in the backend.

Profiles are saved only on request and encrypted with Android Keystore. Passwords and authentication tokens stay in memory. A request to write remote data requires confirmation. A snapshot download creates a new project file. There is no scheduled two-way synchronization. Live credentialed operations require the user's own cloud project.

## Build

Open this directory as a Gradle project in Android Studio, or use the wrapper from the repository root. The build uses Java 17, Gradle 8.11.1, Android SDK 35, Kotlin, Compose and Chaquopy 17. Install Python 3.14 on the build machine for the default configuration. Set `ANDROID_HOME` or `sdk.dir` for the Android SDK. The first build downloads Gradle, Maven and Python dependencies.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
python -m unittest discover tests
.\gradlew.bat connectedDebugAndroidTest
```

The generated debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Instrumentation tests use an emulator or connected device. To run the alternate runtime tests entirely offline, pass `-PruntimeTestArchives=PATH` pointing to a directory containing the exact ZIPs listed in the runtime catalog. These fixtures go in the test APK only. The two small runtime launcher binaries are included in the source distribution. Rebuild them with `native/build-launcher.ps1 -Ndk PATH` using Android NDK r27c on Windows.

See [architecture notes](ARCHITECTURE.md) for the process and storage design. Android embedding constraints are documented in the [CPython Android guide](https://docs.python.org/3/using/android.html) and [Chaquopy compatibility matrix](https://chaquo.com/chaquopy/doc/current/versions.html).
