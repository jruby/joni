package org.joni;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

import org.jcodings.Encoding;
import org.jcodings.specific.ASCIIEncoding;
import org.jcodings.specific.UTF8Encoding;
import org.joni.exception.TimeoutException;
import org.junit.Test;

public class TestMemoizationSemantics {
    private static Matcher matcher(String pattern, Encoding encoding, byte[] input, int start, int end) {
        return compile(pattern, encoding).matcher(input, start, end);
    }

    private static Regex compile(String pattern, Encoding encoding) {
        byte[] source = pattern.getBytes(StandardCharsets.UTF_8);
        return new Regex(source, 0, source.length, Option.NONE, encoding);
    }

    private static Matcher[] matchers(String pattern, Encoding encoding, byte[] input) {
        int end = input.length - 1;
        Regex withCapture = compile("(" + pattern + ")", encoding);
        return new Matcher[]{
                matcher(pattern, encoding, input, 1, end),
                new ByteCodeMachine(withCapture, Region.newRegion(2), input, 1, end, 0)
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

    @Test
    public void reusesOnlyFailedBranchesAndKeepsTheFirstSuccessfulSpan() {
        assumeFalse(Config.USE_CEC);
        for (Encoding encoding : new Encoding[]{ASCIIEncoding.INSTANCE, UTF8Encoding.INSTANCE}) {
            String word = encoding.isSingleByte() ? "cat" : "été";
            String alternative = encoding.isSingleByte() ? "c[ao]t" : "é[tv]é";
            String prefix = four(word);
            String text = prefix + " green";
            Regex regex = compile("(?:" + four("(?:" + word + "|" + alternative + ")") +
                    " (?:red|blue)|" + text + ")", encoding);
            assertTrue(regex.matchCachePlan().isEligible());

            byte[] input = bytes("#" + text + " " + text + "#");
            int end = input.length - 1;
            int length = bytes(text).length;
            ByteCodeMachine cached = (ByteCodeMachine) regex.matcher(input, 1, end);
            ByteCodeMachine uncached = new ByteCodeMachine(regex, null, input, 1, end, 0);
            ByteCodeMachine overBudget = new ByteCodeMachine(regex, null, input, 1, end, 1);

            assertEquals(length, uncached.match(1, end, Option.NONE));
            assertEquals(length, cached.match(1, end, Option.NONE));
            assertEquals(length, overBudget.match(1, end, Option.NONE));
            assertSpan(cached, 0, length);
            assertSpan(overBudget, 0, length);
            assertTrue(cached.reusedMemoizedFailure());
            assertFalse(uncached.reusedMemoizedFailure());
            assertFalse(overBudget.reusedMemoizedFailure());
            assertTrue(regex.supportsMatchMemoization());

            assertEquals(length, cached.match(1, end, Option.FIND_LONGEST));
            assertSpan(cached, 0, length);
            assertFalse(cached.reusedMemoizedFailure());
            assertTrue(regex.supportsMatchMemoization());

            assertEquals(uncached.match(1, length, Option.NONE), cached.match(1, length, Option.NONE));
            assertEquals(uncached.search(2, end, Option.NONE), cached.search(2, end, Option.NONE));
            assertSpan(cached, length + 1, 2 * length + 1);
            assertEquals(uncached.search(end, 1, Option.NONE), cached.search(end, 1, Option.NONE));
            assertSpan(cached, length + 1, 2 * length + 1);

            input[end - 1] = 'x';
            assertEquals(uncached.search(end, 1, Option.NONE), cached.search(end, 1, Option.NONE));
            assertSpan(cached, 0, length);
        }
    }

    @Test
    public void cachePreservesTimeoutAndInterruptionChecks() throws InterruptedException {
        assumeFalse(Config.USE_CEC);
        Regex regex = compile("(?:" + four("(?:cat|c[ao]t)") +
                " (?:red|blue)|catcatcatcat [xy]*?!)", ASCIIEncoding.INSTANCE);
        byte[] input = bytes("catcatcatcat " + String.join("", Collections.nCopies(512, "xy")) + "!");
        ByteCodeMachine timed = (ByteCodeMachine) regex.matcher(input, 0, input.length, 0);
        try {
            timed.matchInterruptible(0, input.length, Option.NONE);
            fail("expected timeout");
        } catch (TimeoutException expected) {
            assertTrue(timed.reusedMemoizedFailure());
        }
        timed.setTimeout(-1);
        assertEquals(input.length, timed.match(0, input.length, Option.NONE));
        assertSpan(timed, 0, input.length);

        ByteCodeMachine interrupted = (ByteCodeMachine) regex.matcher(input);
        Thread.currentThread().interrupt();
        try {
            interrupted.matchInterruptible(0, input.length, Option.NONE);
            fail("expected interruption");
        } catch (InterruptedException expected) {
            assertFalse(expected instanceof TimeoutException);
            assertTrue(interrupted.reusedMemoizedFailure());
        } finally {
            Thread.interrupted();
        }
        assertEquals(input.length, interrupted.match(0, input.length, Option.NONE));
    }

    private static String four(String part) {
        return part + part + part + part;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
