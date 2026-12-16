package com.codetutor.analysis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Which files CodeTutor reads (data minimisation, proposal 5.7) and how lines of code are counted. */
public final class SourceFiles {

    private SourceFiles() {
    }

    /**
     * True for .java/.ts/.tsx/.js/.jsx files and Angular component templates (.component.html) outside
     * node_modules, except generated .d.ts and .min.js files.
     */
    public static boolean isSupported(String path) {
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (p.startsWith("node_modules/") || p.contains("/node_modules/")) return false;
        if (p.endsWith(".d.ts") || p.endsWith(".min.js")) return false;
        return p.endsWith(".java") || isScript(p) || p.endsWith(".component.html");
    }

    /** True for TypeScript/JavaScript files, which ESLint analyses. */
    public static boolean isScript(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.endsWith(".ts") || p.endsWith(".tsx") || p.endsWith(".js") || p.endsWith(".jsx");
    }

    /** The supported files under dir, as relative paths using '/'. */
    public static List<String> list(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile)
                    .map(f -> dir.relativize(f).toString().replace('\\', '/'))
                    .filter(SourceFiles::isSupported)
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Non-blank lines in all supported files under dir: the LOC of the scoring formula. */
    public static int countLinesOfCode(Path dir) {
        return list(dir).stream().mapToInt(f -> nonBlankLines(dir.resolve(f))).sum();
    }

    private static int nonBlankLines(Path file) {
        try (Stream<String> lines = Files.lines(file)) {
            return (int) lines.filter(l -> !l.isBlank()).count();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Deletes a directory tree; used to remove every temporary file after an analysis (proposal 6.4). */
    public static void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
