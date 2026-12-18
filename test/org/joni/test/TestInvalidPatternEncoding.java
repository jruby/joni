/*
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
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
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;

import org.jcodings.Encoding;
import org.jcodings.specific.SJISEncoding;
import org.jcodings.specific.UTF16BEEncoding;
import org.jcodings.specific.UTF8Encoding;
import org.joni.Option;
import org.joni.Regex;
import org.joni.Syntax;
import org.joni.exception.JOniException;
import org.junit.Test;

public class TestInvalidPatternEncoding {

    @Test(timeout = 10000)
    public void invalidPatternBytesAreRejected() {
        /* truncated multibyte head at the end of the pattern */
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.RUBY, 0xE9);
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.RUBY, 'a', 0xC3);
        assertInvalidPattern(UTF16BEEncoding.INSTANCE, Syntax.RUBY, 0x00, 'a', 0x00);
        /* head followed by a byte that is not a continuation */
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.RUBY, 0xE9, '$');
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.RUBY, 0x80, 'x');
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.RUBY, '[', 0xE9, ']');
        /* reached through the [:...:] look-ahead rather than the token cursor */
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.RUBY, '[', '[', ':', 0x80, ':', ']', ']');
        /* reached through the \Q...\E look-ahead */
        assertInvalidPattern(UTF8Encoding.INSTANCE, Syntax.Java, '\\', 'Q', 0xE9, '$', '\\', 'E');
        /* a single byte char followed by an invalid one, which used to scan backwards forever */
        assertInvalidPattern(SJISEncoding.INSTANCE, Syntax.RUBY, 0xC0, 0x80);
    }

    @Test(timeout = 10000)
    public void validMultibytePatternsStillCompile() {
        byte[] pattern = {(byte)0xE3, (byte)0x81, (byte)0x82, '+'};
        byte[] subject = {'x', (byte)0xE3, (byte)0x81, (byte)0x82};
        Regex regex = new Regex(pattern, 0, pattern.length, Option.DEFAULT, UTF8Encoding.INSTANCE, Syntax.RUBY);
        assertEquals(1, regex.matcher(subject).search(0, subject.length, Option.DEFAULT));
    }

    private static void assertInvalidPattern(Encoding encoding, Syntax syntax, int... pattern) {
        byte[] bytes = new byte[pattern.length];
        for (int i = 0; i < pattern.length; i++) {
            bytes[i] = (byte)pattern[i];
        }
        try {
            new Regex(bytes, 0, bytes.length, Option.DEFAULT, encoding, syntax);
            fail("Expected an invalid byte sequence to be rejected: " + Arrays.toString(pattern));
        } catch (JOniException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().startsWith("invalid wide-char value"));
        }
    }
}
