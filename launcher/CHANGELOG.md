# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and this project adheres
to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## Unreleased

### Added

- `MpsBackendBuilder.withIdeaDirectoriesCleanup(boolean)` to keep the IntelliJ config and system directories between
  runs.

### Changed

- Raise the Java compilation toolchain and bytecode target from 11 to 17. The launcher requires Java 17 or newer
  in the JVM running Gradle.

### Fixed

- Delete the IntelliJ config and system directories in the temporary directory before MPS starts. Before, each run
  reused the VFS and caches of the previous run, and MPS could see an old state of files that changed on disk in
  between (for example, after `git checkout`).
- Pass `--enable-native-access=ALL-UNNAMED` and `--sun-misc-unsafe-memory-access=allow` to the JVM for MPS 2026.1
  and newer. This removes the JVM's console warnings about restricted native access and `sun.misc.Unsafe` memory
  access.
- Pass `-Djava.system.class.loader=com.intellij.util.lang.PathClassLoader` to the JVM for MPS 2023.2 and newer, as
  the MPS start scripts do. With the JDK's default system class loader, the IntelliJ Platform cannot create own class
  loaders for core content modules whose classes are on the application class path, so these modules do not see the
  plugins they depend on. MPS 2026.1 and newer have such modules.

## 2.9.2

### Fixed

- Configure IntelliJ Platform logging to run synchronously, avoiding writes to its asynchronous log queue during
  shutdown after the queue has closed.

## 2.9.1

### Fixed

- Pass `idea.config.path` and `idea.system.path` system properties to MPS through a `CommandLineArgumentProvider` to
  stop them from affecting Gradle build cache keys.

## 2.9.0

### Added

- Specify JDK 25 for MPS 2026.1 and above.

## 2.8.1

### Fixed

- `jna.boot.library.path` is now configured using appropriate path either for generic or platform-specific distribution

## 2.8.0

### Added

- `--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED` is now passed to the JVM to support MPS 2025.3 prerelease.

## 2.7.0

### Changed

- The project is now built using Java 11, up from Java 8.

## 2.6.2

### Fixed

- MPS 2025.1 vs 2025.2 detection logic should now work properly.

## 2.6.1

### Fixed

- Property `idea.max.intellisense.filesize` will be initialized to its default value in MPS, `100000` (meaning 100 MB).
  This property controls the maximum size for files to be indexed by the IDEA indexing mechanism. If the property is
  unset, results returned by concept instance or usage search (`FindUsagesManager`) may be inconsistent between MPS and
  the backends because nodes from large files will be missing. 

## 2.6.0

### Added

- Support for MPS 2025.1 and 2025.2 (not yet released).
- `java.management/sun.management` is opened to unnamed module (needed for MPS 2024.3 and above).

## 2.5.2

### Fixed

- Add back `#configure(JavaExecSpec)` to restore binary compatibility with 2.4.x.

## 2.5.1

### Fixed

- Temporary directory of any `Task` passed to `configure` will be used, not just if the task is a `JavaExec`. 

## 2.5.0

### Changed

- `MpsBackendBuilder#configure` now accepts the more general interface `JavaForkOptions` instead of `JavaExecSpec`. It
  now can be used to configure the Gradle `Test` task, for example.

## 2.4.2

### Fixed

- Reverted to the previous behavior (as in 2.4.0) because the original behavior makes more sense and is relied upon in
  existing code. Documented the existing behavior and added tests for it.

## 2.4.1

### Fixed

- The launcher configured by `MpsBackendBuilder` will no longer override the launcher that was configured explicitly on
  a `JavaExec` task.

## 2.4.0

### Added

- `MpsBackendBuilder#withJavaLauncher` methods to specify the Java executable via a `JavaLauncher` object (or a provider
  thereof).

## 2.3.0

### Added

- Support for MPS 2023.3 (specifying `-Dintellij.platform.load.app.info.from.resources=true` JVM argument).

## 2.2.0

### Added

- `MpsBackendBuilder#withJavaExecutable(Provider<String>)` method to use a specific Java executable.

## 2.1.0

### Added

- Made `MpsVersionDetection` class public because it may be needed to specify the convention for MPS version in
  downstream plugins.

### Fixed

- Removed premature checks for `mpsHome` and `mpsVersion` being present.

## 2.0.0

### Changed

- The API is reworked to the Builder pattern to make the configuration more flexible. By default, the requested JVM
  toolchain no longer has to be the JetBrains one, JetBrains as a vendor has to be requested explicitly.

## 1.0.0

- Initial release.
