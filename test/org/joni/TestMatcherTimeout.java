package org.joni;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import org.jcodings.Encoding;
import org.jcodings.specific.ASCIIEncoding;
import org.jcodings.specific.UTF8Encoding;
import org.joni.exception.TimeoutException;
import org.junit.Test;

public class TestMatcherTimeout {
    private static final String INPUT = String.join("", Collections.nCopies(4096, "ab"));

    private static Matcher matcher(Encoding encoding, long timeout) {
        byte[] pattern = "(?:ab)+".getBytes(StandardCharsets.US_ASCII);
        byte[] input = INPUT.getBytes(StandardCharsets.US_ASCII);
        return new Regex(pattern, 0, pattern.length, Option.NONE, encoding)
                .matcher(input, 0, input.length, timeout);
    }

    @Test
    public void eachOperationStartsWithAFreshBudget() throws InterruptedException {
        for (Encoding encoding : new Encoding[]{ASCIIEncoding.INSTANCE, UTF8Encoding.INSTANCE}) {
            Matcher matcher = matcher(encoding, TimeUnit.SECONDS.toNanos(30));
            matcher.startTime = System.nanoTime() - TimeUnit.MINUTES.toNanos(1);
            long beforeMatch = System.nanoTime();
            assertEquals(INPUT.length(), matcher.matchInterruptible(0, INPUT.length(), Option.NONE));
            assertTrue(matcher.startTime - beforeMatch >= 0);

            matcher.startTime = System.nanoTime() - TimeUnit.MINUTES.toNanos(1);
            long beforeSearch = System.nanoTime();
            assertEquals(0, matcher.searchInterruptible(0, INPUT.length(), Option.NONE));
            assertTrue(matcher.startTime - beforeSearch >= 0);
        }
    }

    @Test
    public void bothInterpreterPathsReportTimeoutAndCanBeReused() throws InterruptedException {
        for (Encoding encoding : new Encoding[]{ASCIIEncoding.INSTANCE, UTF8Encoding.INSTANCE}) {
            Matcher matcher = matcher(encoding, 0);
            try {
                matcher.matchInterruptible(0, INPUT.length(), Option.NONE);
                fail("expected a match timeout");
            } catch (TimeoutException expected) {
                assertFalse(Thread.currentThread().isInterrupted());
            }
            try {
                matcher.searchInterruptible(0, INPUT.length(), Option.NONE);
                fail("expected a search timeout");
            } catch (TimeoutException expected) {
                assertFalse(Thread.currentThread().isInterrupted());
            }
            assertEquals(Matcher.INTERRUPTED, matcher.match(0, INPUT.length(), Option.NONE));
            assertEquals(Matcher.INTERRUPTED, matcher.search(0, INPUT.length(), Option.NONE));
            matcher.setTimeout(-1);
            assertEquals(INPUT.length(), matcher.match(0, INPUT.length(), Option.NONE));
            assertEquals(0, matcher.search(0, INPUT.length(), Option.NONE));
        }
    }

    @Test
    public void explicitInterruptionKeepsItsExceptionType() {
        Matcher matcher = matcher(ASCIIEncoding.INSTANCE, TimeUnit.SECONDS.toNanos(30));
        matcher.interrupt();
        try {
            matcher.matchInterruptible(0, INPUT.length(), Option.NONE);
            fail("expected interruption");
        } catch (InterruptedException expected) {
            assertFalse(expected instanceof TimeoutException);
        }
    }
}
