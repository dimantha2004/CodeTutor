package com.codetutor.explain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strips identities from code before it is stored for, or sent to, the LLM (proposal 5.4, 5.7): email addresses,
 * author and copyright lines, the student's name and GitHub login, and the repository's name.
 * ponytail: only names CodeTutor knows are masked; a classmate's name typed into a comment survives. Add a
 * name-detection step if the pilot shows that happening.
 */
public final class Anonymiser {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern AUTHOR_LINE = Pattern.compile(
            "(?im)^(\\s*(?://+|/?\\*+|<!--)\\s*)(@author|copyright|\\(c\\)|©).*$"); // comments only: (c) => ... is code

    /** Comments (also a block comment's middle lines, as a fragment can start inside one) and string literals. */
    private static final Pattern COMMENT_OR_STRING = Pattern.compile(
            "//[^\\n]*|/\\*[\\s\\S]*?(\\*/|$)|<!--[\\s\\S]*?(-->|$)|(?m:^[> ]*\\*[^\\n]*)"
                    + "|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|`(?:\\\\.|[^`\\\\])*`");

    private final List<Pattern> everywhere = new ArrayList<>();
    private final List<String> everywhereReplacements = new ArrayList<>();
    private final List<Pattern> inText = new ArrayList<>();

    /** displayName is the student's name; repoFullName is owner/name on GitHub (owner = the GitHub login). */
    public Anonymiser(String displayName, String repoFullName) {
        String owner = repoFullName.contains("/") ? repoFullName.substring(0, repoFullName.indexOf('/')) : repoFullName;
        String repo = repoFullName.substring(repoFullName.indexOf('/') + 1);

        add(Set.of(repoFullName), "student/project");
        add(new LinkedHashSet<>(List.of(owner, displayName, displayName.replaceAll("\\s+", ""))), "student");
        add(Set.of(repo), "project");
        // A single first or last name is often an ordinary word in code too (Mark, Grace, Will): masked only in
        // comments and strings, so a class like MarkService reaches the LLM unchanged.
        terms(List.of(displayName.split("[\\s._-]+"))).forEach(t -> inText.add(identity(t)));
    }

    private void add(Set<String> terms, String replacement) {
        terms(terms).forEach(t -> {
            everywhere.add(identity(t));
            everywhereReplacements.add(replacement);
        });
    }

    /** Longest first, so "John Smith" is replaced before "John". Terms under 3 characters are too common to mask. */
    private static List<String> terms(java.util.Collection<String> terms) {
        return terms.stream().map(String::strip).filter(t -> t.length() >= 3).distinct()
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
    }

    /** Not inside a longer lowercase word: "ali" must not hit "validate", but "dimanthaUtils" is hit. */
    private static Pattern identity(String term) {
        return Pattern.compile("(?<![A-Za-z])(?i:" + Pattern.quote(term) + ")(?![a-z])");
    }

    public String clean(String text) {
        if (text == null) return null;
        String out = EMAIL.matcher(text).replaceAll("[email]");
        out = AUTHOR_LINE.matcher(out).replaceAll("$1$2 [removed]");
        for (int i = 0; i < everywhere.size(); i++) {
            out = everywhere.get(i).matcher(out).replaceAll(Matcher.quoteReplacement(everywhereReplacements.get(i)));
        }
        return COMMENT_OR_STRING.matcher(out).replaceAll(m -> {
            String part = m.group();
            for (Pattern name : inText) part = name.matcher(part).replaceAll("student");
            return Matcher.quoteReplacement(part);
        });
    }
}
