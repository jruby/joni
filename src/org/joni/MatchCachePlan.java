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

import java.util.Arrays;

import org.joni.constants.internal.OPCode;
import org.joni.constants.internal.OPSize;

/**
 * Static cache eligibility for one finalized program. Site IDs identify the
 * entry PCs of instructions that can push an alternative, in bytecode order.
 * The interpreter decides when it can reuse a failure from a site.
 */
final class MatchCachePlan {
    enum Status {
        ELIGIBLE,
        UNSUPPORTED_OPCODE,
        CAPTURE_STATE,
        INVALID_BYTECODE,
        UNSAFE_CYCLE
    }

    private static final int[] NO_SITES = new int[0];

    final Status status;
    // Diagnostics use -1 when there is no associated instruction.
    final int rejectedPc;
    final int rejectedOpcode;
    private final int[] branchPcs;

    private MatchCachePlan(Status status, int rejectedPc, int rejectedOpcode, int[] branchPcs) {
        this.status = status;
        this.rejectedPc = rejectedPc;
        this.rejectedOpcode = rejectedOpcode;
        this.branchPcs = branchPcs;
    }

    boolean isEligible() {
        return status == Status.ELIGIBLE;
    }

    boolean supportsMemoization() {
        return isEligible() && siteCount() > 0;
    }

    int siteCount() {
        return branchPcs.length;
    }

    // Returns -1 when this instruction does not have a cache site.
    int siteIdAt(int branchPc) {
        int index = Arrays.binarySearch(branchPcs, branchPc);
        return index >= 0 ? index : -1;
    }

    static MatchCachePlan analyze(Regex regex) {
        int[] code = regex.code;
        int length = regex.codeLength;
        if (code == null || length < 2 || length > code.length) {
            return rejected(Status.INVALID_BYTECODE, -1, -1);
        }

        // FINISH is reserved for the stack bottom. Branches may target END.
        int end = length - 2;
        if (code[end] != OPCode.END) return rejected(Status.INVALID_BYTECODE, end, code[end]);
        if (code[end + 1] != OPCode.FINISH) {
            return rejected(Status.INVALID_BYTECODE, end + 1, code[end + 1]);
        }

        java.util.BitSet boundaries = new java.util.BitSet();
        java.util.BitSet captureBoundaries = new java.util.BitSet();
        java.util.BitSet captureStarts = new java.util.BitSet();
        java.util.BitSet captureEnds = new java.util.BitSet();
        int siteCount = 0;
        for (int pc = 0; pc < end;) {
            int opcode = code[pc];
            int size = instructionSize(regex, pc, end);
            if (size < 0) return rejected(Status.UNSUPPORTED_OPCODE, pc, opcode);
            if (size == 0 || size > end - pc) return rejected(Status.INVALID_BYTECODE, pc, opcode);
            boundaries.set(pc);
            if (opcode == OPCode.MEMORY_START || opcode == OPCode.MEMORY_END) {
                int group = code[pc + 1];
                // Subexpression calls use group zero for the whole-match frame.
                if (group == 0) return rejected(Status.UNSUPPORTED_OPCODE, pc, opcode);
                if (group < 0 || group > regex.numMem ||
                        group > end / (OPSize.MEMORY_START + OPSize.MEMORY_END)) {
                    return rejected(Status.INVALID_BYTECODE, pc, opcode);
                }
                if (opcode == OPCode.MEMORY_START) {
                    if (captureStarts.get(group)) return rejected(Status.CAPTURE_STATE, pc, opcode);
                    captureStarts.set(group);
                } else {
                    if (!captureStarts.get(group) || captureEnds.get(group)) {
                        return rejected(Status.CAPTURE_STATE, pc, opcode);
                    }
                    captureEnds.set(group);
                }
                captureBoundaries.set(pc);
            }
            if (branchSize(opcode) != 0 && opcode != OPCode.JUMP) siteCount++;
            pc += size;
        }
        boundaries.set(end);

        int[] branchPcs = siteCount == 0 ? NO_SITES : new int[siteCount];
        int site = 0;
        int previousCapture = -1;
        int nextCapture = captureBoundaries.nextSetBit(0);
        for (int pc = boundaries.nextSetBit(0); pc < end; pc = boundaries.nextSetBit(pc + 1)) {
            if (pc == nextCapture) {
                previousCapture = pc;
                nextCapture = captureBoundaries.nextSetBit(pc + 1);
            }
            int opcode = code[pc];
            int size = branchSize(opcode);
            if (size == 0) continue;

            // The peek instructions include a byte operand after the relative address.
            long target = (long) pc + size + code[pc + 1];
            if (target < 0 || target > end || !boundaries.get((int) target)) {
                return rejected(Status.INVALID_BYTECODE, pc, opcode);
            }
            // Every successful path must execute each capture boundary in order.
            // A forward edge may land on a boundary. A backward edge may only
            // stay strictly past the previous boundary, so no cycle can revisit it.
            if (target <= previousCapture || (nextCapture >= 0 && target > nextCapture)) {
                return rejected(Status.CAPTURE_STATE, pc, opcode);
            }
            if (opcode != OPCode.JUMP) branchPcs[site++] = pc;
        }

        // Only raw capture writes are allowed. Writes on pruned failed paths
        // cannot affect END: each slot is written on the winning path, and no
        // failed descendant can reach a boundary already in its shared prefix.
        if (captureEnds.cardinality() != regex.numMem || regex.captureHistory != 0 ||
                (regex.numMem > 0 && (regex.btMemStart != 0 || regex.btMemEnd != 0))) {
            return rejected(Status.CAPTURE_STATE, -1, -1);
        }
        if (siteCount != 0 && (!acyclicAfterCutting(code, boundaries, true) ||
                               !acyclicAfterCutting(code, boundaries, false))) {
            return rejected(Status.UNSAFE_CYCLE, -1, -1);
        }
        return new MatchCachePlan(Status.ELIGIBLE, -1, -1, branchPcs);
    }

    // Both graphs must be acyclic: one with outgoing edges from cache sites
    // removed and one with outgoing edges from consuming instructions removed.
    // The VM disables caching if a reported character length violates progress.
    private static boolean acyclicAfterCutting(int[] code, java.util.BitSet boundaries, boolean cutSites) {
        int[] incoming = new int[boundaries.length()];
        int[] ready = new int[boundaries.cardinality()];
        for (int pc = boundaries.nextSetBit(0); pc >= 0; pc = boundaries.nextSetBit(pc + 1)) {
            int opcode = code[pc];
            if (cutOutgoingEdges(opcode, cutSites)) continue;
            int size = branchSize(opcode);
            if (size != 0) incoming[pc + size + code[pc + 1]]++;
            if (opcode != OPCode.JUMP) incoming[boundaries.nextSetBit(pc + 1)]++;
        }

        int count = 0;
        for (int pc = boundaries.nextSetBit(0); pc >= 0; pc = boundaries.nextSetBit(pc + 1)) {
            if (incoming[pc] == 0) ready[count++] = pc;
        }
        for (int i = 0; i < count; i++) {
            int pc = ready[i];
            int opcode = code[pc];
            if (cutOutgoingEdges(opcode, cutSites)) continue;
            int size = branchSize(opcode);
            if (size != 0) {
                int target = pc + size + code[pc + 1];
                if (--incoming[target] == 0) ready[count++] = target;
            }
            if (opcode != OPCode.JUMP) {
                int next = boundaries.nextSetBit(pc + 1);
                if (--incoming[next] == 0) ready[count++] = next;
            }
        }
        return count == ready.length;
    }

    private static boolean cutOutgoingEdges(int opcode, boolean cutSites) {
        switch (opcode) {
        case OPCode.END:
        case OPCode.FAIL:
            return true;
        case OPCode.BEGIN_BUF:
        case OPCode.END_BUF:
        case OPCode.MEMORY_START:
        case OPCode.MEMORY_END:
        case OPCode.JUMP:
            return false;
        case OPCode.PUSH:
        case OPCode.PUSH_OR_JUMP_EXACT1:
        case OPCode.PUSH_IF_PEEK_NEXT:
            return cutSites;
        case OPCode.EXACT1:
        case OPCode.EXACT2:
        case OPCode.EXACT3:
        case OPCode.EXACT4:
        case OPCode.EXACT5:
        case OPCode.EXACTN:
        case OPCode.EXACTMB2N1:
        case OPCode.EXACTMB2N2:
        case OPCode.EXACTMB2N3:
        case OPCode.EXACTMB2N:
        case OPCode.EXACTMB3N:
        case OPCode.EXACTMBN:
        case OPCode.CCLASS:
        case OPCode.CCLASS_NOT:
        case OPCode.ANYCHAR:
        case OPCode.ANYCHAR_ML:
        case OPCode.WORD:
        case OPCode.NOT_WORD:
        case OPCode.ASCII_WORD:
        case OPCode.ASCII_NOT_WORD:
            return !cutSites;
        default:
            return false;
        }
    }

    private static MatchCachePlan rejected(Status status, int pc, int opcode) {
        return new MatchCachePlan(status, pc, opcode, NO_SITES);
    }

    private static int branchSize(int opcode) {
        switch (opcode) {
        case OPCode.JUMP: return OPSize.JUMP;
        case OPCode.PUSH: return OPSize.PUSH;
        case OPCode.PUSH_OR_JUMP_EXACT1: return OPSize.PUSH_OR_JUMP_EXACT1;
        case OPCode.PUSH_IF_PEEK_NEXT: return OPSize.PUSH_IF_PEEK_NEXT;
        default: return 0;
        }
    }

    // Positive sizes are in int slots. Zero means malformed, and -1 means unsupported.
    private static int instructionSize(Regex regex, int pc, int end) {
        int opcode = regex.code[pc];
        switch (opcode) {
        case OPCode.MEMORY_START: return OPSize.MEMORY_START;
        case OPCode.MEMORY_END: return OPSize.MEMORY_END;
        case OPCode.EXACT1: return 2;
        case OPCode.EXACT2: return 3;
        case OPCode.EXACT3: return 4;
        case OPCode.EXACT4: return 5;
        case OPCode.EXACT5: return 6;
        case OPCode.EXACTMB2N1: return 3;
        case OPCode.EXACTMB2N2: return 5;
        case OPCode.EXACTMB2N3: return 7;
        case OPCode.EXACTN: return literalSize(regex, pc, end, 1, 2);
        case OPCode.EXACTMB2N: return literalSize(regex, pc, end, 2, 2);
        case OPCode.EXACTMB3N: return literalSize(regex, pc, end, 3, 2);
        case OPCode.EXACTMBN:
            if (end - pc < 3) return 0;
            return literalSize(regex, pc, end, regex.code[pc + 1], 3);
        case OPCode.CCLASS:
        case OPCode.CCLASS_NOT:
            return 1 + BitSet.BITSET_SIZE;
        case OPCode.ANYCHAR:
        case OPCode.ANYCHAR_ML:
        case OPCode.WORD:
        case OPCode.NOT_WORD:
        case OPCode.ASCII_WORD:
        case OPCode.ASCII_NOT_WORD:
        case OPCode.BEGIN_BUF:
        case OPCode.END_BUF:
        case OPCode.FAIL:
            return 1;
        case OPCode.JUMP:
        case OPCode.PUSH:
        case OPCode.PUSH_OR_JUMP_EXACT1:
        case OPCode.PUSH_IF_PEEK_NEXT:
            return branchSize(opcode);
        case OPCode.END:
        case OPCode.FINISH:
            return 0;
        default:
            return -1;
        }
    }

    private static int literalSize(Regex regex, int pc, int end, int charWidth, int headerSize) {
        int remaining = end - pc;
        if (remaining < headerSize || charWidth <= 0) return 0;

        int chars = regex.code[pc + headerSize - 1];
        long byteCount = (long) chars * charWidth;
        if (chars <= 0) return 0;
        if (!Config.USE_STRING_TEMPLATES) {
            return byteCount <= remaining - headerSize ? headerSize + (int) byteCount : 0;
        }

        int size = headerSize + 2;
        if (size > remaining || regex.templates == null) return 0;
        int index = regex.code[pc + headerSize];
        int offset = regex.code[pc + headerSize + 1];
        if (index < 0 || index >= regex.templateNum || index >= regex.templates.length || offset < 0) {
            return 0;
        }
        byte[] template = regex.templates[index];
        return template != null && offset + byteCount <= template.length ? size : 0;
    }
}
