package org.joni;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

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
