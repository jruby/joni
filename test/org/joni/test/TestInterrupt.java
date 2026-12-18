/*
 * The MIT License
 *
 * Copyright 2013 enebo.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.joni.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

import org.jcodings.specific.ASCIIEncoding;
import org.joni.Matcher;
import org.joni.Option;
import org.joni.Regex;
import org.junit.Test;

public class TestInterrupt {
    private static final byte[] INPUT =
            String.join("", Collections.nCopies(1024, "item ")).getBytes(StandardCharsets.US_ASCII);

    private static Matcher matcher() {
        byte[] source = "(?:item )+".getBytes(StandardCharsets.US_ASCII);
        return new Regex(source, 0, source.length, Option.NONE, ASCIIEncoding.INSTANCE).matcher(INPUT);
    }

    @Test
    public void interruptibleSearchChecksThreadInterruption() throws InterruptedException {
        Matcher matcher = matcher();
        Thread.currentThread().interrupt();
        try {
            matcher.searchInterruptible(0, INPUT.length, Option.NONE);
            fail("expected interruption");
        } catch (InterruptedException expected) {
            assertFalse(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, matcher.searchInterruptible(0, INPUT.length, Option.NONE));
        assertEquals(INPUT.length, matcher.getEnd());
    }

    @Test
    public void searchReturnsInterruptedForAnExplicitMatcherInterrupt() {
        Matcher matcher = matcher();
        matcher.interrupt();
        assertEquals(Matcher.INTERRUPTED, matcher.search(0, INPUT.length, Option.NONE));
    }
}
