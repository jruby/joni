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
package org.joni;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.nio.charset.StandardCharsets;

import org.jcodings.specific.UTF8Encoding;
import org.joni.constants.internal.OPCode;
import org.junit.Test;

public class TestMatchCachePlan {
    @Test
    public void acceptsCompilerBranchesWithoutChangingMatches() {
        assertMatch("a*ab", "aaab", 4);
        assertMatch("[ac]*ab", "acab", 4);
        assertMatch("a*?b", "aaab", 4);
        assertMatch("(?:ab|cd)", "cd", 2);
        assertMatch("\\A(?:ab|cd)\\z", "ab", 2);
        assertMatch("(?:ab){1,2}", "abab", 4);
    }

    @Test
    public void decodesFixedAndVariableLiterals() {
        assertMatch("(?:abcdef|gh)", "abcdef", 6);
        assertMatch("(?:é|ab)", "é", 2);
        assertMatch("(?:éééé|ab)", "éééé", 8);
        assertMatch("(?:漢字|ab)", "漢字", 6);
        assertMatch("(?:🌱🌿|ab)", "🌱🌿", 8);

        MatchCachePlan literal = compile("abc").matchCachePlan();
        assertTrue(literal.isEligible());
        assertEquals(0, literal.siteCount());
        assertEquals(-1, literal.siteIdAt(0));
    }

    @Test
    public void assignsDenseIdsToPushInstructionsOnly() {
        MatchCachePlan plan = program(
                OPCode.PUSH_IF_PEEK_NEXT, 1, 'x', OPCode.ANYCHAR,
                OPCode.PUSH_OR_JUMP_EXACT1, 1, 'y', OPCode.ANYCHAR,
                OPCode.PUSH, 2, OPCode.JUMP, 0, OPCode.END, OPCode.FINISH).matchCachePlan();
        assertTrue(plan.isEligible());
        assertEquals(3, plan.siteCount());
        assertEquals(0, plan.siteIdAt(0));
        assertEquals(1, plan.siteIdAt(4));
        assertEquals(2, plan.siteIdAt(8));
        assertEquals(-1, plan.siteIdAt(1));
        assertEquals(-1, plan.siteIdAt(10));
        assertEquals(-1, plan.siteIdAt(12));
    }

    @Test
    public void rejectsCyclesWithoutBothAConsumingInstructionAndACacheSite() {
        MatchCachePlan zeroWidth = program(OPCode.PUSH, 2, OPCode.JUMP, -4,
                OPCode.END, OPCode.FINISH).matchCachePlan();
        assertEquals(MatchCachePlan.Status.UNSAFE_CYCLE, zeroWidth.status);

        MatchCachePlan withoutSite = program(OPCode.PUSH, 4, OPCode.EXACT1, 'a',
                OPCode.JUMP, -4, OPCode.END, OPCode.FINISH).matchCachePlan();
        assertEquals(MatchCachePlan.Status.UNSAFE_CYCLE, withoutSite.status);

        MatchCachePlan consuming = program(OPCode.PUSH, 4, OPCode.EXACT1, 'a',
                OPCode.JUMP, -6, OPCode.END, OPCode.FINISH).matchCachePlan();
        assertTrue(consuming.isEligible());
    }

    @Test
    public void acceptsMandatoryDirectCaptures() {
        MatchCachePlan literal = compile("(ab)").matchCachePlan();
        assertTrue(literal.isEligible());
        assertEquals(0, literal.siteCount());
        assertMatch("((?:ab|cd))", "cd", 2);
    }

    @Test
    public void rejectsBranchesThatBypassOrReenterCaptureBoundaries() {
        Regex bypass = program(OPCode.PUSH, 2, OPCode.MEMORY_START, 1,
                OPCode.MEMORY_END, 1, OPCode.END, OPCode.FINISH);
        bypass.numMem = 1;
        assertEquals(MatchCachePlan.Status.CAPTURE_STATE, bypass.matchCachePlan().status);
        assertEquals(0, bypass.matchCachePlan().rejectedPc);

        Regex reenter = program(OPCode.MEMORY_START, 1, OPCode.PUSH, 6,
                OPCode.EXACT1, 'a', OPCode.MEMORY_END, 1, OPCode.JUMP, -10,
                OPCode.END, OPCode.FINISH);
        reenter.numMem = 1;
        assertEquals(MatchCachePlan.Status.CAPTURE_STATE, reenter.matchCachePlan().status);
        assertEquals(2, reenter.matchCachePlan().rejectedPc);

        Regex loop = program(OPCode.MEMORY_START, 1, OPCode.PUSH, 4,
                OPCode.EXACT1, 'a', OPCode.JUMP, -8, OPCode.MEMORY_END, 1,
                OPCode.END, OPCode.FINISH);
        loop.numMem = 1;
        assertEquals(MatchCachePlan.Status.CAPTURE_STATE, loop.matchCachePlan().status);
        assertEquals(6, loop.matchCachePlan().rejectedPc);
    }

    @Test
    public void rejectsMalformedCapturePairs() {
        Regex duplicate = program(OPCode.MEMORY_START, 1, OPCode.MEMORY_START, 1,
                OPCode.MEMORY_END, 1, OPCode.END, OPCode.FINISH);
        duplicate.numMem = 1;
        assertEquals(MatchCachePlan.Status.CAPTURE_STATE, duplicate.matchCachePlan().status);

        Regex backwards = program(OPCode.MEMORY_END, 1, OPCode.MEMORY_START, 1,
                OPCode.END, OPCode.FINISH);
        backwards.numMem = 1;
        assertEquals(MatchCachePlan.Status.CAPTURE_STATE, backwards.matchCachePlan().status);

        Regex invalidGroup = program(OPCode.MEMORY_START, 2, OPCode.MEMORY_END, 2,
                OPCode.END, OPCode.FINISH);
        invalidGroup.numMem = 1;
        assertEquals(MatchCachePlan.Status.INVALID_BYTECODE, invalidGroup.matchCachePlan().status);
    }

    @Test
    public void rejectsUnsupportedCompilerOutput() {
        assertUnsupported("(ab)\\1");
        assertUnsupported("(?<part>ab)\\g<part>");
        assertUnsupported("(?=ab)ab");
        assertUnsupported("(?<=a)b");
        assertUnsupported("(?>ab|cd)");
        assertUnsupported("a*b"); // The compiler inserts an atomic section.
        assertUnsupported("(?~ab)");
        assertUnsupported("(?:a?b?)*");
        assertUnsupported("(?:a{2,100}){2,100}");
        assertUnsupported("a{2,1000}");
        assertUnsupported(".*z");
        assertUnsupported("\\bword");
        assertUnsupported("a\\Kb");
        assertUnsupported("(?i:ab)");
    }

    @Test
    public void rejectsCaptureMetadataWithoutCaptureInstructions() {
        Regex regex = program(OPCode.END, OPCode.FINISH);
        regex.numMem = 1;
        MatchCachePlan plan = regex.matchCachePlan();
        assertEquals(MatchCachePlan.Status.CAPTURE_STATE, plan.status);
        assertEquals(0, plan.siteCount());
    }

    @Test
    public void rejectsNonAllowlistedOpcodesEvenInUnreachableCode() {
        for (int opcode : new int[] {
                OPCode.BACKREF1, OPCode.CALL, OPCode.REPEAT_INC,
                OPCode.STATE_CHECK, OPCode.SET_OPTION, OPCode.POP, Integer.MAX_VALUE
        }) {
            MatchCachePlan plan = program(OPCode.JUMP, 1, opcode, OPCode.END, OPCode.FINISH).matchCachePlan();
            assertEquals(MatchCachePlan.Status.UNSUPPORTED_OPCODE, plan.status);
            assertEquals(2, plan.rejectedPc);
            assertEquals(opcode, plan.rejectedOpcode);
            assertEquals(0, plan.siteCount());
        }
    }

    @Test
    public void rejectsInvalidBranchesWithoutReturningPartialPlans() {
        assertInvalid(0, OPCode.PUSH, 1, OPCode.EXACT1, 'a', OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.JUMP, -3, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.JUMP, Integer.MAX_VALUE, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.PUSH, 1, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.PUSH_IF_PEEK_NEXT, -1, 'a', OPCode.END, OPCode.FINISH);
        assertInvalid(2, OPCode.PUSH, 4, OPCode.JUMP, 1, OPCode.EXACT1, 'a', OPCode.END, OPCode.FINISH);
    }

    @Test
    public void rejectsTruncatedInstructionsAndInvalidTerminators() {
        assertInvalid(0, OPCode.PUSH, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.EXACT3, 'a', OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.EXACTN, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.EXACTMBN, 4, Integer.MAX_VALUE, 0, 0, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.CCLASS, 0, OPCode.END, OPCode.FINISH);
        assertInvalid(0, OPCode.END, OPCode.END, OPCode.FINISH);
        assertInvalid(1, OPCode.END, OPCode.EXACT1);

        Regex regex = program(OPCode.END, OPCode.FINISH);
        regex.codeLength++;
        assertEquals(MatchCachePlan.Status.INVALID_BYTECODE, regex.matchCachePlan().status);
    }

    @Test
    public void validatesTemplateIndexAndSlice() {
        assumeTrue(Config.USE_STRING_TEMPLATES);

        Regex wrongIndex = compile("abcdef");
        wrongIndex.code[2] = wrongIndex.templateNum;
        assertEquals(MatchCachePlan.Status.INVALID_BYTECODE, wrongIndex.matchCachePlan().status);

        Regex wrongSlice = compile("abcdef");
        wrongSlice.code[3] = Integer.MAX_VALUE;
        assertEquals(MatchCachePlan.Status.INVALID_BYTECODE, wrongSlice.matchCachePlan().status);
    }

    private static void assertMatch(String pattern, String input, int length) {
        Regex regex = compile(pattern);
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        assertEquals(pattern, length, regex.matcher(bytes).match(0, bytes.length, Option.NONE));

        MatchCachePlan plan = regex.matchCachePlan();
        assertTrue(pattern + " at bytecode pc " + plan.rejectedPc + ", opcode " + plan.rejectedOpcode,
                plan.isEligible());
        assertTrue(pattern, plan.siteCount() > 0);
        assertSame(plan, regex.matchCachePlan());
        Matcher matcher = regex.matcher(bytes);
        assertEquals(pattern, 0, matcher.search(0, bytes.length, Option.NONE));
        assertEquals(pattern, length, matcher.getEnd());
    }

    private static void assertUnsupported(String pattern) {
        MatchCachePlan plan = compile(pattern).matchCachePlan();
        assertEquals(pattern, MatchCachePlan.Status.UNSUPPORTED_OPCODE, plan.status);
        assertTrue(pattern, plan.rejectedPc >= 0);
        assertFalse(pattern, plan.isEligible());
        assertEquals(pattern, 0, plan.siteCount());
    }

    private static void assertInvalid(int pc, int... code) {
        MatchCachePlan plan = program(code).matchCachePlan();
        assertEquals(MatchCachePlan.Status.INVALID_BYTECODE, plan.status);
        assertEquals(pc, plan.rejectedPc);
        assertEquals(0, plan.siteCount());
    }

    // Hand-built programs exercise decoder diagnostics without invoking the VM.
    private static Regex program(int... code) {
        Regex regex = compile("");
        regex.code = code;
        regex.codeLength = code.length;
        return regex;
    }

    private static Regex compile(String pattern) {
        byte[] bytes = pattern.getBytes(StandardCharsets.UTF_8);
        return new Regex(bytes, 0, bytes.length, Option.NONE, UTF8Encoding.INSTANCE);
    }
}
