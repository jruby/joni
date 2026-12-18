package org.joni;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

import org.jcodings.specific.UTF8Encoding;
import org.junit.Test;

public class TestMatchMemoization {
    @Test
    public void boundedRepeatBacktracksToAFullMatch() {
        // CRuby's original cache tests exercised repeated terms and a required suffix.
        // https://github.com/ruby/ruby/commit/ed6242662009828fe0cfb6e5ff43464255798343
        Regex regex = compile("\\A(?:éx){1,2}éx\\z");
        assertTrue(regex.matchCachePlan().isEligible());
        assertTrue(regex.matchCachePlan().siteCount() > 0);
        assertMatch(regex, "éxéx", 0, 6);
        assertMatch(regex, "éxéxéx", 0, 9);
        String extraTerm = "éxéxéxéx";
        int end = extraTerm.getBytes(StandardCharsets.UTF_8).length + 1;
        for (Matcher matcher : matchers(regex, extraTerm)) {
            assertEquals(Matcher.FAILED, matcher.match(1, end, Option.NONE));
        }
    }

    @Test
    public void greedyAndLazyOptionalCapturesDistinguishEmptyFromUnset() {
        // Adapted from the greedy and lazy cases in Ruby's empty-check specs.
        // https://github.com/ruby/spec/blob/3267023951a99dc9b79febab10e1ae04c18d5190/language/regexp/empty_checks_spec.rb
        assertMatch(compile("\\A(é*)?\\z"), "", 0, 0, 0, 0);
        assertMatch(compile("\\A(é*)??\\z"), "", 0, 0, Region.REGION_NOTPOS, Region.REGION_NOTPOS);
    }

    @Test
    public void failedAlternativeLeavesItsCaptureUnset() {
        assertMatch(compile("\\A(?:(é) bleu|(é) vert)\\z"), "é vert",
                0, 7, Region.REGION_NOTPOS, Region.REGION_NOTPOS, 0, 2);
    }

    @Test
    public void positiveLookaheadKeepsItsChosenCapture() {
        // Adapted from the positive-lookahead case in CRuby's backtracking cache changes.
        // https://github.com/ruby/ruby/commit/57e4c380626d7e48a3563938f52fae25be842466
        assertMatch(compile("\\A(?=(é|été))(été)\\z"), "été", 0, 5, 0, 2, 0, 5);
    }

    private static Regex compile(String pattern) {
        byte[] source = pattern.getBytes(StandardCharsets.UTF_8);
        return new Regex(source, 0, source.length, Option.NONE, UTF8Encoding.INSTANCE);
    }

    private static Matcher[] matchers(Regex regex, String text) {
        byte[] input = ("#" + text + "#").getBytes(StandardCharsets.UTF_8);
        int end = input.length - 1;
        int captures = regex.numberOfCaptures();
        Region region = captures == 0 ? null : Region.newRegion(captures + 1);
        return new Matcher[]{
                regex.matcher(input, 1, end),
                new ByteCodeMachine(regex, region, input, 1, end, 0)
        };
    }

    private static void assertMatch(Regex regex, String text, int... offsets) {
        int length = text.getBytes(StandardCharsets.UTF_8).length;
        for (Matcher matcher : matchers(regex, text)) {
            assertEquals(text, length, matcher.match(1, length + 1, Option.NONE));
            Region region = matcher.getEagerRegion();
            assertEquals(text, offsets.length / 2, region.getNumRegs());
            for (int group = 0; group < region.getNumRegs(); group++) {
                assertEquals("begin of group " + group, offsets[group * 2], region.getBeg(group));
                assertEquals("end of group " + group, offsets[group * 2 + 1], region.getEnd(group));
            }
        }
    }
}
