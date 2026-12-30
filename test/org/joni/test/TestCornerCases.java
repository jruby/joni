/*
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to
 * use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies
 * of the Software, and to permit persons to whom the Software is furnished to do
 * so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.joni.test;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.jcodings.Encoding;
import org.jcodings.specific.ASCIIEncoding;
import org.jcodings.specific.UTF8Encoding;
import org.joni.Config;
import org.joni.Matcher;
import org.joni.Option;
import org.joni.Regex;
import org.joni.Region;
import org.joni.Syntax;

public class TestCornerCases extends Test {
    @Override
    public int option() {
        return Option.DEFAULT;
    }
    @Override
    public Encoding encoding() {
        return ASCIIEncoding.INSTANCE;
    }
    @Override
    public String testEncoding() {
        return "cp1250";
    }
    @Override
    public Syntax syntax() {
        return Syntax.TEST;
    }

    @Override
    public void test() throws Exception {
        byte[] reg = "l.".getBytes();
        byte[] str = "hello,lo".getBytes();

        Regex p = new Regex(reg,0,reg.length,Option.DEFAULT,ASCIIEncoding.INSTANCE,Syntax.DEFAULT);
        int result = p.matcher(str, 0, str.length).search(3, 0, Option.NONE);
        if(result != 3) {
            Config.log.println("FAIL: /l./ 'hello,lo' - with reverse, 3,0");
            nfail++;
        }
    }

    @org.junit.Test(timeout = 30000)
    public void testNestedRepeatExpansionOverflow() {
        byte[] input = "xxxxxxxxxx".getBytes(StandardCharsets.US_ASCII);
        for (String source : new String[]{"(?:.{90000,}){90000}", "(?:.{46341,}){46341}",
                                          "(?:.{90000,}){90000,}", "(?:.{46341,}){46341,}"}) {
            byte[] pattern = source.getBytes(StandardCharsets.US_ASCII);
            Regex regex = new Regex(pattern, 0, pattern.length, Option.DEFAULT, ASCIIEncoding.INSTANCE, Syntax.DEFAULT);
            assertEquals(source, Matcher.FAILED, regex.matcher(input).search(0, input.length, Option.NONE));
        }
    }

    @org.junit.Test
    public void absentWithEmptyMatchingTargetMatchesAtTheEndOfTheString() {
        for (Encoding enc : new Encoding[]{ASCIIEncoding.INSTANCE, UTF8Encoding.INSTANCE}) {
            assertAbsent(enc, "(?~)", "", 0, 0);
            assertAbsent(enc, "(?~)", "a", 1, 1);
            assertAbsent(enc, "(?~)", "abc", 3, 3);
            assertAbsent(enc, "(?~a*)", "", 0, 0);
            assertAbsent(enc, "(?~a*)", "xyz", 3, 3);
            assertAbsent(enc, "(?~a*)", "abc", 0, 0);
            assertAbsent(enc, "(?~\\A)", "abc", 1, 3);
            assertAbsent(enc, "b(?~a*)", "ab", 1, 2);
            // a target that cannot match empty keeps its result
            assertAbsent(enc, "(?~abc)", "abc", 0, 2);
            assertAbsent(enc, "(?~b)", "abc", 0, 1);
            assertAbsent(enc, "(?~abc)", "axc", 0, 3);
        }
        assertAbsent(UTF8Encoding.INSTANCE, "(?~)", "\u00e9", 2, 2);
        assertAbsent(UTF8Encoding.INSTANCE, "(?~\\A)", "\u00e9\u00e9", 2, 4);
    }

    // Runs the search with the subject placed at offset zero and again at an offset
    // inside a larger array, because a match must not depend on where it sits.
    private static void assertAbsent(Encoding enc, String pattern, String text, int begin, int end) {
        byte[] source = pattern.getBytes(StandardCharsets.UTF_8);
        byte[] subject = text.getBytes(StandardCharsets.UTF_8);
        Regex regex = new Regex(source, 0, source.length, Option.NONE, enc, Syntax.RUBY);
        for (int offset : new int[]{0, 3}) {
            byte[] bytes = new byte[subject.length + offset * 2];
            Arrays.fill(bytes, (byte)'#');
            System.arraycopy(subject, 0, bytes, offset, subject.length);
            String message = pattern + " =~ " + text + " at " + offset + " (" + enc + ")";
            Matcher matcher = regex.matcher(bytes, offset, offset + subject.length);
            assertEquals(message, begin, matcher.search(offset, offset + subject.length, Option.NONE));
            Region region = matcher.getEagerRegion();
            assertEquals(message, begin, region.getBeg(0));
            assertEquals(message, end, region.getEnd(0));
        }
    }

}
