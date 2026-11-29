package com.cstc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Loads every class shipped in this jar during mod construction.
 *
 * <p>NeoForge 21.1's SecureJarHandler resolves mod classes lazily: a class is
 * only read from the jar the first time gameplay code touches it. On newer JVMs
 * (observed with Java 22 / 24 / 26) that lazy resolution can fail with
 * {@code ClassNotFoundException} even though the class file is present, which
 * crashes the server on whichever code path happened to run first.
 *
 * <p>Loading everything here - while the module layer is still fresh, in the
 * startup thread - moves those resolutions into a window where the loader is
 * known to work. Classes that cannot be loaded in the current distribution
 * (client-only classes on a dedicated server) are skipped silently.
 */
public final class ClassPreloader {

    private ClassPreloader() {
    }

    public static void preload() {
        ClassLoader loader = ClassPreloader.class.getClassLoader();
        List<String> names = collectClassNames();
        int loaded = 0;
        int skipped = 0;
        for (String name : names) {
            try {
                // initialize=false: define/link the class without running its static
                // initialisers, so preloading cannot change registration order.
                Class.forName(name, false, loader);
                loaded++;
            } catch (Throwable ignored) {
                skipped++;
            }
        }
        CSTCMod.LOGGER.info("[CTCS] Preloaded {} mod classes ({} skipped)", loaded, skipped);
    }

    private static List<String> collectClassNames() {
        List<String> names = new ArrayList<>();
        try {
            CodeSource source = ClassPreloader.class.getProtectionDomain().getCodeSource();
            if (source == null)
                return names;
            Path location = Paths.get(source.getLocation().toURI());
            if (Files.isDirectory(location)) {
                // Development runs: classes live in build/classes/java/main.
                Path root = location.resolve("com/cstc");
                if (!Files.isDirectory(root))
                    return names;
                try (Stream<Path> walk = Files.walk(root)) {
                    walk.filter(path -> path.toString().endsWith(".class"))
                            .map(path -> location.relativize(path).toString()
                                    .replace('\\', '/')
                                    .replace('/', '.')
                                    .replaceAll("\\.class$", ""))
                            .forEach(names::add);
                }
            } else {
                try (JarFile jar = new JarFile(location.toFile())) {
                    Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String entry = entries.nextElement().getName();
                        if (entry.startsWith("com/cstc/") && entry.endsWith(".class"))
                            names.add(entry.substring(0, entry.length() - 6).replace('/', '.'));
                    }
                }
            }
        } catch (Throwable t) {
            CSTCMod.LOGGER.warn("[CTCS] Class preload scan failed", t);
        }
        return names;
    }
}
