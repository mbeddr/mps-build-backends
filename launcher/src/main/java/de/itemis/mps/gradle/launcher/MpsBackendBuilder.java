package de.itemis.mps.gradle.launcher;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.JavaExec;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.jvm.toolchain.JvmVendorSpec;
import org.gradle.jvm.toolchain.internal.DefaultJvmVendorSpec;
import org.gradle.jvm.toolchain.internal.SpecificInstallationToolchainSpec;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.process.JavaExecSpec;
import org.gradle.process.JavaForkOptions;

import javax.annotation.Nonnull;
import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public class MpsBackendBuilder {
    private final PropertyFactory propertyFactory;
    private final JavaToolchainService javaToolchainService;
    private final ProjectLayout layout;

    private final DirectoryProperty mpsHome;
    private final Property<String> mpsVersion;
    private final Property<JvmVendorSpec> jvmVendorSpec;
    private final Property<JavaLauncher> javaLauncher;

    private File temporaryDirectory;
    private boolean ideaDirectoriesCleanup = true;

    @Inject
    public MpsBackendBuilder(JavaToolchainService javaToolchainService, ProjectLayout layout, ProviderFactory providers, ObjectFactory objects, PropertyFactory propertyFactory) {
        this.propertyFactory = propertyFactory;
        this.javaToolchainService = javaToolchainService;
        this.layout = layout;

        mpsHome = objects.directoryProperty();
        mpsVersion = objects.property(String.class).convention(MpsVersionDetection.fromMpsHome(layout, providers, mpsHome.getAsFile()));
        jvmVendorSpec = objects.property(JvmVendorSpec.class).convention(DefaultJvmVendorSpec.any());
        Provider<JavaLauncher> javaLauncherConvention = javaToolchainService.launcherFor(spec -> {
            spec.getVendor().set(jvmVendorSpec);
            spec.getLanguageVersion().set(
                    mpsVersion.map(v -> {
                            final int version;
                            if (v.compareTo("2026") >= 0) {
                                // 2026.1 and above run on Java 25
                                version = 25;
                            } else
                            if (v.compareTo("2025") >= 0) {
                                // 2025.1 and above run on Java 21
                                version = 21;
                            } else if (v.compareTo("2022") >= 0) {
                                // 2022.1 and above run on Java 17
                                version = 17;
                            } else {
                                // Previous versions used Java 11
                                version = 11;
                            }
                            return JavaLanguageVersion.of(version);
                    }));
        });
        javaLauncher = objects.property(JavaLauncher.class).convention(javaLauncherConvention);
    }

    public MpsBackendBuilder withMpsHome(File mpsHome) {
        this.mpsHome.set(mpsHome);
        return this;
    }

    public MpsBackendBuilder withMpsHome(Provider<File> mpsHome) {
        this.mpsHome.set(layout.dir(mpsHome));
        return this;
    }

    public MpsBackendBuilder withMpsHomeDirectory(Provider<Directory> mpsHome) {
        this.mpsHome.set(mpsHome);
        return this;
    }

    public MpsBackendBuilder withMpsVersion(String mpsVersion) {
        this.mpsVersion.set(mpsVersion);
        return this;
    }

    public MpsBackendBuilder withMpsVersion(Provider<String> mpsVersion) {
        this.mpsVersion.set(mpsVersion);
        return this;
    }

    public MpsBackendBuilder withJetBrainsJvm() {
        return withJvmVendorSpec(JvmVendorSpec.matching("JetBrains"));
    }

    public MpsBackendBuilder withJvmVendorSpec(JvmVendorSpec jvmVendorSpec) {
        this.jvmVendorSpec.set(jvmVendorSpec);
        return this;
    }

    public MpsBackendBuilder withJavaExecutable(Provider<String> javaExecutable) {
        this.javaLauncher.set(javaExecutable
                .map(path -> SpecificInstallationToolchainSpec.fromJavaExecutable(propertyFactory, path))
                .flatMap(javaToolchainService::launcherFor));
        return this;
    }

    public MpsBackendBuilder withJavaLauncher(Provider<JavaLauncher> javaLauncher) {
        this.javaLauncher.set(javaLauncher);
        return this;
    }

    public MpsBackendBuilder withJavaLauncher(JavaLauncher javaLauncher) {
        this.javaLauncher.set(javaLauncher);
        return this;
    }

    public void configure(JavaExecSpec javaExec) {
        configure((JavaForkOptions) javaExec);
    }

    public void configure(JavaForkOptions options) {
        configureJavaExecutableOrLauncher(options);
        configureCommonProperties(options);
        configureVersionSpecificProperties(options);
        configureOpens(options);
        configureWorkspace(options);
    }

    private static class LazyToString {
        private final Provider<String> provider;

        public LazyToString(Provider<String> provider) {
            this.provider = provider;
        }

        @Override
        public String toString() {
            return provider.get();
        }
    }

    private void configureJavaExecutableOrLauncher(JavaForkOptions options) {
        if (options instanceof JavaExec) {
            ((JavaExec) options).getJavaLauncher().set(javaLauncher);
        } else {
            options.setExecutable(new LazyToString(javaLauncher.map(l -> l.getExecutablePath().toString())));
        }
    }

    private void configureCommonProperties(JavaForkOptions options) {
        options.systemProperty("idea.max.intellisense.filesize", "100000");
        // Avoid late writes to IntelliJ's closed asynchronous log queue during shutdown.
        options.systemProperty("intellij.platform.log.sync", "true");
    }

    private void configureVersionSpecificProperties(JavaForkOptions options) {
        // Gradle needs this to be an inner class rather than a lambda so that it can be properly cached.
        //noinspection Convert2Lambda
        options.getJvmArgumentProviders().add(new CommandLineArgumentProvider() {
            @Override
            public Iterable<String> asArguments() {
                ArrayList<String> result = new ArrayList<>();
                final String mpsVersionValue = mpsVersion.get();

                if (mpsVersionValue.compareTo("2025.2") >= 0) {
                    result.add("-Didea.platform.prefix=MPS");
                }
                if (mpsVersionValue.compareTo("2023.2") >= 0) {
                    // Use the system class loader that the MPS start scripts use. With the JDK's default class
                    // loader, the platform cannot create class loaders for core content modules whose classes are on
                    // the application class path, and such modules do not see the plugins they depend on.
                    result.add("-Djava.system.class.loader=com.intellij.util.lang.PathClassLoader");
                }
                if (mpsVersionValue.compareTo("2023.3") >= 0) {
                    result.add("-Dintellij.platform.load.app.info.from.resources=true");
                }
                if (mpsVersionValue.compareTo("2022.3") >= 0) {
                    Directory jnaLibBaseDir = mpsHome.get().dir("lib/jna");
                    Directory jnaLibPlatformSpecificDir = jnaLibBaseDir.dir(System.getProperty("os.arch"));
                    // use base JNA library directory only if it exists, but there is no platform-specific subdirectory
                    // (-> platform-specific MPS distribution with copied JNA library, otherwise it's a generic MPS distribution with platform-specific directories)
                    Directory jnaLibPath = (jnaLibBaseDir.getAsFile().exists() && !jnaLibPlatformSpecificDir.getAsFile().exists()) ? jnaLibBaseDir : jnaLibPlatformSpecificDir;
                    result.add("-Djna.boot.library.path=" + jnaLibPath.getAsFile());
                }
                if (mpsVersionValue.compareTo("2026.1") >= 0) {
                    // MPS 2026.1 runs on Java 25, which warns on the console when JNA loads native libraries and when
                    // Netty uses sun.misc.Unsafe memory access.
                    result.add("--enable-native-access=ALL-UNNAMED");
                    result.add("--sun-misc-unsafe-memory-access=allow");
                }

                return result;
            }
        });
    }

    private static void configureOpens(JavaForkOptions options) {
        final String[] modules = new String[]{
                "java.base/java.io",
                "java.base/java.lang",
                "java.base/java.lang.reflect",
                "java.base/java.net",
                "java.base/java.nio",
                "java.base/java.nio.charset",
                "java.base/java.text",
                "java.base/java.time",
                "java.base/java.util",
                "java.base/java.util.concurrent",
                "java.base/java.util.concurrent.atomic",
                "java.base/jdk.internal.ref",
                "java.base/jdk.internal.vm",
                "java.base/sun.nio.ch",
                "java.base/sun.nio.fs",
                "java.base/sun.security.ssl",
                "java.base/sun.security.util",
                "java.desktop/java.awt",
                "java.desktop/java.awt.dnd.peer",
                "java.desktop/java.awt.event",
                "java.desktop/java.awt.image",
                "java.desktop/java.awt.peer",
                "java.desktop/javax.swing",
                "java.desktop/javax.swing.plaf.basic",
                "java.desktop/javax.swing.text.html",
                "java.desktop/sun.awt.datatransfer",
                "java.desktop/sun.awt.image",
                "java.desktop/sun.awt",
                "java.desktop/sun.font",
                "java.desktop/sun.java2d",
                "java.desktop/sun.swing",
                "jdk.attach/sun.tools.attach",
                "jdk.compiler/com.sun.tools.javac.api",
                "jdk.internal.jvmstat/sun.jvmstat.monitor",
                "jdk.jdi/com.sun.tools.jdi",
                "java.desktop/sun.lwawt",
                "java.desktop/sun.lwawt.macosx",
                "java.desktop/com.apple.laf",
                "java.desktop/com.apple.eawt",
                "java.desktop/com.apple.eawt.event",
                "java.management/sun.management"
        };

        for (String module : modules) {
            options.jvmArgs("--add-opens=" + module + "=ALL-UNNAMED");
        }
    }

    private void configureWorkspace(JavaForkOptions options) {
        File tmpDir = getTemporaryDirectory(options);
        File configDir = new File(tmpDir, "config");
        File systemDir = new File(tmpDir, "system");

        // Start each run with empty IntelliJ config and system directories. Otherwise MPS reuses the VFS and caches
        // of the previous run, which may not match the files on disk if they changed in between.
        if (ideaDirectoriesCleanup) {
            DeleteDirectories deleteDirectories = new DeleteDirectories(configDir, systemDir);
            if (options instanceof Task) {
                ((Task) options).doFirst(deleteDirectories);
            } else {
                // Options that are not a task, such as the spec of project.javaexec, are usually configured right
                // before the process starts.
                deleteDirectories.run();
            }
        }

        // MPS versions up to and including 2021.x create logs under their working directory so set it to a temporary
        // directory to avoid polluting the checkout directory or MPS home.
        options.setWorkingDir(tmpDir);

        // Gradle needs this to be an inner class rather than a lambda so that it can be properly cached.
        //noinspection Convert2Lambda
        options.getJvmArgumentProviders().add(new CommandLineArgumentProvider() {
            @Override
            public Iterable<String> asArguments() {
                // Add system properties from a CommandLineArgumentProvider to avoid breaking cacheability.
                // See https://docs.gradle.org/current/userguide/caching_java_projects.html#dealing_with_file_paths
                return List.of(
                        "-Didea.config.path=" + configDir,
                        "-Didea.system.path=" + systemDir
                );
            }
        });
    }

    // A named class rather than a lambda because a lambda task action makes the task non-cacheable.
    private static class DeleteDirectories implements Action<Task> {
        // An array rather than List.of() because the configuration cache of Gradle 8.13 fails to restore a List.of()
        // field.
        private final File[] directories;

        DeleteDirectories(File... directories) {
            this.directories = directories;
        }

        @Override
        public void execute(@Nonnull Task task) {
            run();
        }

        void run() {
            for (File directory : directories) {
                deleteRecursively(directory.toPath());
            }
        }

        private static void deleteRecursively(Path directory) {
            if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            try (Stream<Path> paths = Files.walk(directory)) {
                // Delete children before their parents.
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
                    Files.delete(path);
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Could not delete " + directory, e);
            }
        }
    }

    @Nonnull
    private File getTemporaryDirectory(JavaForkOptions options) {
        if (temporaryDirectory != null) {
            // Explicitly set directory overrides heuristics
            return temporaryDirectory;
        }

        if (options instanceof Task) {
            return ((Task) options).getTemporaryDir();
        }

        throw new IllegalStateException("Temporary directory for MPS should be specified");
    }

    public MpsBackendBuilder withTemporaryDirectory(File temporaryDirectory) {
        this.temporaryDirectory = temporaryDirectory;
        return this;
    }

    /**
     * Sets whether the IntelliJ config and system directories in the temporary directory are deleted before MPS
     * starts. Enabled by default.
     */
    public MpsBackendBuilder withIdeaDirectoriesCleanup(boolean enabled) {
        this.ideaDirectoriesCleanup = enabled;
        return this;
    }
}
