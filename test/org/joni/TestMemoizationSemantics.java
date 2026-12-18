package org.joni;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;

import org.jcodings.Encoding;
import org.jcodings.specific.ASCIIEncoding;
import org.jcodings.specific.UTF8Encoding;
import org.junit.Test;

public class TestMemoizationSemantics {
    private static Matcher matcher(String pattern, Encoding encoding, byte[] input, int start, int end) {
        byte[] source = pattern.getBytes(StandardCharsets.UTF_8);
        Regex regex = new Regex(source, 0, source.length, Option.NONE, encoding);
        return regex.matcher(input, start, end);
    }

    private static Matcher[] matchers(String pattern, Encoding encoding, byte[] input) {
        int end = input.length - 1;
        return new Matcher[]{
                matcher(pattern, encoding, input, 1, end),
                matcher("(" + pattern + ")", encoding, input, 1, end)
        };
    }

    private static void assertSpan(Matcher matcher, int begin, int end) {
        assertEquals(begin, matcher.getBegin());
        assertEquals(end, matcher.getEnd());
        assertEquals(begin, matcher.getEagerRegion().getBeg(0));
        assertEquals(end, matcher.getEagerRegion().getEnd(0));
    }

    @Test
    public void firstAlternativeAndSearchDirectionDetermineTheSpan() {
        byte[] input = "#redwood red#".getBytes(StandardCharsets.US_ASCII);
        for (Matcher matcher : matchers("(?:red|redwood)", ASCIIEncoding.INSTANCE, input)) {
            assertEquals(3, matcher.match(1, 12, Option.NONE));
            assertSpan(matcher, 0, 3);
            assertEquals(0, matcher.search(1, 12, Option.NONE));
            assertSpan(matcher, 0, 3);
            assertEquals(8, matcher.search(12, 1, Option.NONE));
            assertSpan(matcher, 8, 11);
        }
    }

    @Test
    public void greedyAndLazyMatchesPreserveMultibyteOffsets() {
        byte[] input = "#éé thé#".getBytes(StandardCharsets.UTF_8);
        int end = input.length - 1;
        for (Matcher matcher : matchers("(?:é)+", UTF8Encoding.INSTANCE, input)) {
            assertEquals(4, matcher.match(1, end, Option.NONE));
            assertSpan(matcher, 0, 4);
            assertEquals(7, matcher.search(end, 1, Option.NONE));
            assertSpan(matcher, 7, 9);
        }
        for (Matcher matcher : matchers("(?:é)+?", UTF8Encoding.INSTANCE, input)) {
            assertEquals(2, matcher.match(1, end, Option.NONE));
            assertSpan(matcher, 0, 2);
            assertEquals(2, matcher.search(3, end, Option.NONE));
            assertSpan(matcher, 2, 4);
        }
    }

    @Test
    public void laterOperationsCanMatchAfterAFailureOnTheSameMatcher() {
        byte[] input = "#cut#".getBytes(StandardCharsets.US_ASCII);
        for (Matcher matcher : matchers("(?:cat|cot)", ASCIIEncoding.INSTANCE, input)) {
            input[2] = 'u';
            assertEquals(Matcher.FAILED, matcher.match(1, 4, Option.NONE));
            assertEquals(Matcher.FAILED, matcher.search(1, 4, Option.NONE));
            input[2] = 'a';
            assertEquals(3, matcher.match(1, 4, Option.NONE));
            assertSpan(matcher, 0, 3);
            input[2] = 'o';
            assertEquals(0, matcher.search(4, 1, Option.NONE));
            assertSpan(matcher, 0, 3);
        }
    }
}
