package org.joni;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;

import org.jcodings.specific.UTF8Encoding;
import org.junit.Test;

public class TestMatchMemoizationCapability {
    @Test
    public void compiledProgramDeterminesEligibility() {
        // Adapted from CRuby's test_linear_time_p. Joni requires a cache site.
        // https://github.com/ruby/ruby/blob/bd398a023e74b71e5a443581e0e1b9a8f94c6b38/test/ruby/test_regexp.rb#L3093
        assertSupport("a", Option.NONE, false);
        assertSupport("a", Option.IGNORECASE, false);
        assertSupport("(a)\\1", Option.NONE, false);
        assertSupport("(?=(a))", Option.NONE, false);
        assertSupport("(?!(a))", Option.NONE, false);
        assertSupport("(?:b{0,0}?a){2,3}", Option.NONE, false);
    }

    @Test
    public void compileOptionsCanRemoveOptionalCaptureState() {
        assertSupport("(cat|dog)?", Option.NONE, false);
        assertSupport("(cat|dog)?", Option.DONT_CAPTURE_GROUP, true);
    }

    @Test
    public void ordinaryAlternationKeepsItsMatchSpan() {
        // https://github.com/k-takata/Onigmo/blob/1d7ee878b3e4a9e41bf9825c937ae6cf0a9cd68c/testpy.py#L615-L616
        Regex alternation = assertSupport("ab|bc", Option.NONE, true);
        assertSearch(alternation, "ab", 0, 2);
        assertSearch(alternation, "bc", 0, 2);
    }

    @Test
    public void unsupportedConstructsKeepTheirMatchSemantics() {
        // Adapted from Onigmo's short atomic-alternative and lookbehind cases.
        // https://github.com/k-takata/Onigmo/blob/1d7ee878b3e4a9e41bf9825c937ae6cf0a9cd68c/testpy.py#L642-L643
        // https://github.com/k-takata/Onigmo/blob/1d7ee878b3e4a9e41bf9825c937ae6cf0a9cd68c/testpy.py#L792-L793
        assertNoMatch(assertSupport("(?>a|abd)c", Option.NONE, false), "abdc");
        assertSearch(assertSupport("(?>abd|a)c", Option.NONE, false), "abdc", 0, 4);

        Regex lookbehind = assertSupport("(?<=a)b", Option.NONE, false);
        assertSearch(lookbehind, "ab", 1, 2);
        assertNoMatch(lookbehind, "bb");
    }

    private static Regex assertSupport(String pattern, int options, boolean expected) {
        byte[] source = pattern.getBytes(StandardCharsets.UTF_8);
        Regex regex = new Regex(source, 0, source.length, options, UTF8Encoding.INSTANCE);
        MatchCachePlan plan = regex.matchCachePlan();
        assertEquals(pattern, expected, regex.supportsMatchMemoization());
        assertEquals(pattern, plan.isEligible() && plan.siteCount() > 0, regex.supportsMatchMemoization());
        return regex;
    }

    private static void assertSearch(Regex regex, String input, int begin, int end) {
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        Matcher matcher = regex.matcher(bytes);
        assertEquals(begin, matcher.search(0, bytes.length, Option.NONE));
        assertEquals(begin, matcher.getBegin());
        assertEquals(end, matcher.getEnd());
    }

    private static void assertNoMatch(Regex regex, String input) {
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        assertEquals(Matcher.FAILED, regex.matcher(bytes).search(0, bytes.length, Option.NONE));
    }
}
