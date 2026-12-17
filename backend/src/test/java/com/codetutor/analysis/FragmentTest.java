package com.codetutor.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class FragmentTest {

    private final List<String> lines = IntStream.rangeClosed(1, 100).mapToObj(i -> "line" + i).toList();

    @Test
    void flaggedLinesWithThreeLinesOfContext() {
        assertThat(AnalysisService.fragment(lines, 10, 11, false)).isEqualTo(
                "  line7\n  line8\n  line9\n> line10\n> line11\n  line12\n  line13\n  line14\n");
        assertThat(AnalysisService.fragment(lines, 1, 1, false)).startsWith("> line1\n").endsWith("  line4\n");
    }

    @Test
    void designFindingsGetTheBody() {
        // Reported on the method's first line only; the body follows as context, up to 30 lines in all.
        assertThat(AnalysisService.fragment(lines, 10, 10, true).lines()).hasSize(30)
                .startsWith("  line7", "  line8", "  line9", "> line10", "  line11").last().isEqualTo("  line36");
    }

    @Test
    void longFindingsAreCutAndBadLinesGiveNothing() {
        assertThat(AnalysisService.fragment(lines, 20, 90, false).lines()).hasSize(30).last().isEqualTo("> line46");
        assertThat(AnalysisService.fragment(lines, 101, 101, false)).isNull();
        assertThat(AnalysisService.fragment(List.of(), 1, 1, false)).isNull();
    }
}
