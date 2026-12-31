package org.joni.test;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;

import org.jcodings.Encoding;
import org.jcodings.specific.UTF8Encoding;
import org.joni.Matcher;
import org.joni.Option;
import org.joni.Regex;
import org.joni.Syntax;

public class TestCaseInsensitive extends Test {

    @Override
    public int option() {
        return Option.IGNORECASE;
    }
    @Override
    public Encoding encoding() {
        return UTF8Encoding.INSTANCE;
    }
    @Override
    public String testEncoding() {
        return "utf-8";
    }
    @Override
    public Syntax syntax() {
        return Syntax.TEST;
    }

    @Override
    public void test() throws Exception {
        xx("^\\d\\d\\d-".getBytes(), new byte[]{-30, -126, -84, 48, 45}, 0, 0, 0, true);
        x2s("ab", "\uD835\uDC4D ab", 5, 7);

        // KELVIN SIGN folds to one byte, LATIN SMALL LIGATURE FF to two, so the
        // string can run out before the folded literal does
        ns("ki", "\u212A");
        ns("kis", "\u212Ai");
        x2s("k", "\u212A", 0, 3);
        x2s("abck", "abc\u212A", 0, 6);
        ns("aaaaaaaaaaaaaaaaaaaaaaaf", "aaaaaaaaaaaaaaaaaaaaaaa\uFB00");
        // 26 folded bytes, so the literal is cut to OPT_EXACT_MAXLEN inside the ligature
        x2s("aaaaaaaaaaaaaaaaaaaaaaaffz", "aaaaaaaaaaaaaaaaaaaaaaa\uFB00z", 0, 27);
        // the same on the backreference path
        ns("(kkk)\\1", "kkk\u212A\u212A");
        x2s("(kk)\\1", "kk\u212A\u212A", 0, 8);
    }

    @org.junit.Test
    public void testCaseFoldBackrefStopsAtTheEndOfTheRange() {
        byte[] str = "kk\u212A\u212Aother".getBytes(StandardCharsets.UTF_8);
        byte[] pattern = "(kk)\\1".getBytes(StandardCharsets.UTF_8);
        Regex regex = new Regex(pattern, 0, pattern.length, Option.IGNORECASE, UTF8Encoding.INSTANCE);

        // only the first KELVIN SIGN is in range, the second one starts at 5
        assertEquals(Matcher.FAILED, regex.matcher(str, 0, 5).match(0, 5, Option.DEFAULT));
        assertEquals(Matcher.FAILED, regex.matcher(str, 0, 5).search(0, 5, Option.DEFAULT));
        assertEquals(8, regex.matcher(str, 0, 8).match(0, 8, Option.DEFAULT));
    }
}
