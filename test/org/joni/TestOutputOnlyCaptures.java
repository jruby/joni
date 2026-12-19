package org.joni;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.jcodings.Encoding;
import org.jcodings.specific.ASCIIEncoding;
import org.jcodings.specific.UTF8Encoding;
import org.junit.Test;

public class TestOutputOnlyCaptures {
    @Test
    public void sharedSuffixCanFailBeforeALaterAlternativeMatches() {
        Regex regex = compile("\\A(a[bc]|[ab]c|acx)(z!|y!)\\z", ASCIIEncoding.INSTANCE,
                StandardCharsets.US_ASCII);
        byte[] input = "acxz!".getBytes(StandardCharsets.US_ASCII);
        Matcher matcher = regex.matcher(input);

        assertEquals(5, matcher.match(0, input.length, Option.NONE));
        assertSpans(matcher, 0, 5, 0, 3, 3, 5);
        assertEquals(Matcher.FAILED, matcher.match(1, input.length, Option.NONE));
        assertEquals(0, matcher.search(0, input.length, Option.NONE));
        assertSpans(matcher, 0, 5, 0, 3, 3, 5);

        byte[] miss = "acxq!".getBytes(StandardCharsets.US_ASCII);
        assertEquals(Matcher.FAILED, regex.matcher(miss).match(0, miss.length, Option.NONE));
    }

    @Test
    public void firstSuccessfulAlternativeDeterminesCaptureSpans() {
        byte[] input = "ab".getBytes(StandardCharsets.US_ASCII);
        Matcher firstShort = compile("(a|ab)(b?)", ASCIIEncoding.INSTANCE,
                StandardCharsets.US_ASCII).matcher(input);
        Matcher firstLong = compile("(ab|a)(b?)", ASCIIEncoding.INSTANCE,
                StandardCharsets.US_ASCII).matcher(input);

        assertEquals(2, firstShort.match(0, input.length, Option.NONE));
        assertSpans(firstShort, 0, 2, 0, 1, 1, 2);
        assertEquals(2, firstLong.match(0, input.length, Option.NONE));
        assertSpans(firstLong, 0, 2, 0, 2, 2, 2);
    }

    @Test
    public void nestedCapturesReportSliceRelativeByteOffsetsInBothSearchDirections() {
        Regex regex = compile("((é|éx))(x?)!", UTF8Encoding.INSTANCE, StandardCharsets.UTF_8);
        byte[] input = "__?éx!?é!__".getBytes(StandardCharsets.UTF_8);
        int start = 2;
        int end = input.length - 2;
        Matcher matcher = regex.matcher(input, start, end);

        assertEquals(1, matcher.search(start, end, Option.NONE));
        assertSpans(matcher, 1, 5, 1, 3, 1, 3, 3, 4);

        assertEquals(6, matcher.search(end, start, Option.NONE));
        assertSpans(matcher, 6, 9, 6, 8, 6, 8, 8, 8);

        assertEquals(4, matcher.match(start + 1, end, Option.NONE));
        assertSpans(matcher, 1, 5, 1, 3, 1, 3, 3, 4);
    }

    @Test
    public void memoizedFailurePreservesTheWinningCaptureAndBudgetFallback() {
        assumeFalse(Config.USE_CEC);

        for (Encoding encoding : new Encoding[]{ASCIIEncoding.INSTANCE, UTF8Encoding.INSTANCE}) {
            String word = encoding.isSingleByte() ? "cat" : "été";
            String alternative = encoding.isSingleByte() ? "c[ao]t" : "é[tv]é";
            String term = "(?:" + word + "|" + alternative + ")";
            String prefix = word + word + word + word;
            String pattern = "\\A(" + term + term + term + term + " (?:red|blue)|" + prefix + ")( green)\\z";
            Regex regex = compile(pattern, encoding, StandardCharsets.UTF_8);
            assertTrue(regex.matchCachePlan().isEligible());
            assertTrue(regex.supportsMatchMemoization());

            byte[] input = ("#" + prefix + " green#").getBytes(StandardCharsets.UTF_8);
            int end = input.length - 1;
            int length = end - 1;
            int split = prefix.getBytes(StandardCharsets.UTF_8).length;
            ByteCodeMachine cached = (ByteCodeMachine) regex.matcher(input, 1, end);
            ByteCodeMachine uncached = new ByteCodeMachine(regex, Region.newRegion(3), input, 1, end, 0);
            ByteCodeMachine overBudget = new ByteCodeMachine(regex, Region.newRegion(3), input, 1, end, 1);
            for (ByteCodeMachine matcher : new ByteCodeMachine[]{cached, uncached, overBudget}) {
                assertEquals(length, matcher.match(1, end, Option.NONE));
                assertSpans(matcher, 0, length, 0, split, split, length);
                assertEquals(matcher == cached, matcher.reusedMemoizedFailure());

                input[end - 1] = 'x';
                assertEquals(Matcher.FAILED, matcher.match(1, end, Option.NONE));
                input[end - 1] = 'n';

                assertEquals(0, matcher.search(1, end, Option.NONE));
                assertSpans(matcher, 0, length, 0, split, split, length);
                assertEquals(matcher == cached, matcher.reusedMemoizedFailure());
            }
        }
    }

    @Test
    public void boundedRepeatInsideCaptureBacktracksForRequiredSuffix() {
        // Adapted from the bounded-repeat coverage in CRuby's cache development:
        // https://github.com/ruby/ruby/commit/a1c2c274eebcc2a5275b677ebf94a8dbff380770
        assertMandatorySpans("\\A((?:éx){1,2})(éx)\\z", "éxéx", 0, 6, 0, 3, 3, 6);
        assertMandatorySpans("\\A((?:éx){1,2})(éx)\\z", "éxéxéx", 0, 9, 0, 6, 6, 9);
    }

    @Test
    public void greedyAndLazyBodiesKeepEmptyMandatoryCaptures() {
        // Adapted from CRuby's greedy and non-greedy empty-check specs:
        // https://github.com/ruby/ruby/blob/01790de9e625b48272dc8ba3e9ce94787fb5a519/spec/ruby/language/regexp/empty_checks_spec.rb
        assertMandatorySpans("\\A((?:éx)?)(éx)\\z", "éx", 0, 3, 0, 0, 0, 3);
        assertMandatorySpans("\\A((?:éx)?)(éx)\\z", "éxéx", 0, 6, 0, 3, 3, 6);
        assertMandatorySpans("\\A((?:éx)??)((?:éx)?)\\z", "éx", 0, 3, 0, 0, 0, 3);
    }

    @Test
    public void nullableCaptureLoopsKeepEmptyAndUnsetDistinctWithoutMemoization() {
        // Adapted from CRuby's empty-first alternatives inside greedy and lazy loops:
        // https://github.com/ruby/ruby/blob/01790de9e625b48272dc8ba3e9ce94787fb5a519/spec/ruby/language/regexp/empty_checks_spec.rb
        assertIneligibleSpans("(()|é)*", "éé", 0, 0, 0, 0, 0, 0);
        int unset = Region.REGION_NOTPOS;
        assertIneligibleSpans("(()|é)*?", "éé", 0, 0, unset, unset, unset, unset);
        assertIneligibleSpans("(éx)\\1", "éxéx", 0, 6, 0, 3);

        Regex recursive = new Regex("(?<part>a\\g<part>?x)");
        assertFalse(recursive.matchCachePlan().isEligible());
    }

    private static void assertMandatorySpans(String pattern, String text, int... spans) {
        Regex regex = compile(pattern, UTF8Encoding.INSTANCE, StandardCharsets.UTF_8);
        assertTrue(pattern, regex.matchCachePlan().isEligible());
        assertSpansWithAndWithoutCache(regex, text, spans);
    }

    private static void assertIneligibleSpans(String pattern, String text, int... spans) {
        byte[] source = pattern.getBytes(StandardCharsets.UTF_8);
        Regex regex = new Regex(source, 0, source.length, Option.NONE, UTF8Encoding.INSTANCE);
        assertFalse(pattern, regex.matchCachePlan().isEligible());
        assertSpansWithAndWithoutCache(regex, text, spans);
    }

    private static void assertSpansWithAndWithoutCache(Regex regex, String text, int... spans) {
        byte[] input = text.getBytes(StandardCharsets.UTF_8);
        Matcher cached = regex.matcher(input);
        Matcher uncached = new ByteCodeMachine(regex, Region.newRegion(regex.numberOfCaptures() + 1),
                input, 0, input.length, 0);
        for (Matcher matcher : new Matcher[]{cached, uncached}) {
            assertEquals(spans[1], matcher.match(0, input.length, Option.NONE));
            assertSpans(matcher, spans);
        }
    }

    private static Regex compile(String source, Encoding encoding, Charset charset) {
        byte[] pattern = source.getBytes(charset);
        Regex regex = new Regex(pattern, 0, pattern.length, Option.NONE, encoding);
        assertEquals("stack-backed capture start: " + source, 0, regex.btMemStart);
        assertEquals("stack-backed capture end: " + source, 0, regex.btMemEnd);
        assertEquals("capture history: " + source, 0, regex.captureHistory);
        return regex;
    }

    private static void assertSpans(Matcher matcher, int... spans) {
        Region region = matcher.getRegion();
        assertNotNull(region);
        assertEquals(spans[0], matcher.getBegin());
        assertEquals(spans[1], matcher.getEnd());
        assertEquals(spans.length / 2, region.getNumRegs());
        for (int group = 0; group < region.getNumRegs(); group++) {
            assertEquals("start of group " + group, spans[2 * group], region.getBeg(group));
            assertEquals("end of group " + group, spans[2 * group + 1], region.getEnd(group));
        }
    }
}
