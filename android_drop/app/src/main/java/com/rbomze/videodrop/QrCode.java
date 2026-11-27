package com.rbomze.videodrop;

import java.nio.charset.StandardCharsets;

/**
 * A small QR code encoder: byte mode, error correction level M, versions 1 to 10 (up to 213 bytes).
 * Plain Java (no Android classes), so it can be tested on a PC.
 *
 * Usage: boolean[][] m = QrCode.encode("text"); m[row][column] is true for a dark module.
 *
 * The structure follows Project Nayuki's QR Code generator library (MIT licence,
 * https://www.nayuki.io/page/qr-code-generator-library); this is a separate, much smaller implementation.
 */
public final class QrCode {
    private QrCode() {}

    // Level M: data codewords per block {group 1 blocks, group 1 data, group 2 blocks, group 2 data}, and EC codewords per block.
    private static final int[][] BLOCKS = {
        null,
        {1, 16, 0, 0}, {1, 28, 0, 0}, {1, 44, 0, 0}, {2, 32, 0, 0}, {2, 43, 0, 0},
        {4, 27, 0, 0}, {4, 31, 0, 0}, {2, 38, 2, 39}, {3, 36, 2, 37}, {4, 43, 1, 44},
    };
    private static final int[] EC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[][] ALIGN = {
        null, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}, {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50},
    };
    public static final int MAX_VERSION = 10;

    /** How many bytes of text fit. */
    public static int capacity() { return dataCodewords(MAX_VERSION) - 3; }

    private static int dataCodewords(int v) {
        int[] b = BLOCKS[v];
        return b[0] * b[1] + b[2] * b[3];
    }

    /** The QR code for the text (UTF-8), as dark/light modules: result[row][column]. */
    public static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int version = 0;
        for (int v = 1; v <= MAX_VERSION; v++) {
            int countBits = v < 10 ? 8 : 16;
            if (4 + countBits + data.length * 8 <= dataCodewords(v) * 8) { version = v; break; }
        }
        if (version == 0) throw new IllegalArgumentException("text too long for a QR code: " + data.length + " bytes");

        // 1. the bit stream: mode (byte), length, data, terminator, padding
        BitBuffer bb = new BitBuffer();
        bb.append(0x4, 4);
        bb.append(data.length, version < 10 ? 8 : 16);
        for (byte b : data) bb.append(b & 0xFF, 8);
        int capacityBits = dataCodewords(version) * 8;
        bb.append(0, Math.min(4, capacityBits - bb.length()));
        bb.append(0, (8 - bb.length() % 8) % 8);
        for (int pad = 0xEC; bb.length() < capacityBits; pad ^= 0xEC ^ 0x11) bb.append(pad, 8);
        byte[] codewords = bb.toBytes();

        // 2. error correction and interleaving
        byte[] all = addEccAndInterleave(codewords, version);

        // 3. draw
        int size = version * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];
        drawFunctionPatterns(modules, isFunction, version, size);
        drawCodewords(modules, isFunction, all, size);

        // 4. the mask with the lowest penalty
        int bestMask = 0, bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            applyMask(modules, isFunction, mask, size);
            drawFormatBits(modules, isFunction, mask, size);
            int p = penalty(modules, size);
            if (p < bestPenalty) { bestPenalty = p; bestMask = mask; }
            applyMask(modules, isFunction, mask, size); // undo (XOR)
        }
        applyMask(modules, isFunction, bestMask, size);
        drawFormatBits(modules, isFunction, bestMask, size);
        return modules;
    }

    // ---- bits ----

    private static final class BitBuffer {
        private final java.util.ArrayList<Boolean> bits = new java.util.ArrayList<>();
        void append(int value, int count) { for (int i = count - 1; i >= 0; i--) bits.add(((value >>> i) & 1) != 0); }
        int length() { return bits.size(); }
        byte[] toBytes() {
            byte[] out = new byte[bits.size() / 8];
            for (int i = 0; i < bits.size(); i++) if (bits.get(i)) out[i >>> 3] |= 1 << (7 - (i & 7));
            return out;
        }
    }

    // ---- Reed-Solomon over GF(256), polynomial 0x11D ----

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xFF;
    }

    private static byte[] divisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                result[j] = (byte) mul(result[j] & 0xFF, root);
                if (j + 1 < degree) result[j] ^= result[j + 1];
            }
            root = mul(root, 0x02);
        }
        return result;
    }

    private static byte[] remainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) result[i] ^= mul(divisor[i] & 0xFF, factor);
        }
        return result;
    }

    private static byte[] addEccAndInterleave(byte[] data, int version) {
        int[] b = BLOCKS[version];
        int numBlocks = b[0] + b[2], ecLen = EC_PER_BLOCK[version];
        byte[] div = divisor(ecLen);
        byte[][] dataBlocks = new byte[numBlocks][], eccBlocks = new byte[numBlocks][];
        int k = 0;
        for (int i = 0; i < numBlocks; i++) {
            int len = i < b[0] ? b[1] : b[3];
            dataBlocks[i] = java.util.Arrays.copyOfRange(data, k, k + len);
            k += len;
            eccBlocks[i] = remainder(dataBlocks[i], div);
        }
        byte[] out = new byte[dataCodewords(version) + numBlocks * ecLen];
        int o = 0, maxData = Math.max(b[1], b[3]);
        for (int col = 0; col < maxData; col++)
            for (int i = 0; i < numBlocks; i++) if (col < dataBlocks[i].length) out[o++] = dataBlocks[i][col];
        for (int col = 0; col < ecLen; col++)
            for (int i = 0; i < numBlocks; i++) out[o++] = eccBlocks[i][col];
        return out;
    }

    // ---- drawing ----

    private static void set(boolean[][] m, boolean[][] f, int x, int y, boolean dark) { // x = column, y = row
        m[y][x] = dark;
        f[y][x] = true;
    }

    private static void drawFunctionPatterns(boolean[][] m, boolean[][] f, int version, int size) {
        for (int i = 0; i < size; i++) { set(m, f, 6, i, i % 2 == 0); set(m, f, i, 6, i % 2 == 0); } // timing
        drawFinder(m, f, 3, 3, size);
        drawFinder(m, f, size - 4, 3, size);
        drawFinder(m, f, 3, size - 4, size);
        int[] pos = ALIGN[version];
        for (int i = 0; i < pos.length; i++)
            for (int j = 0; j < pos.length; j++) {
                boolean corner = (i == 0 && j == 0) || (i == 0 && j == pos.length - 1) || (i == pos.length - 1 && j == 0);
                if (corner) continue;
                for (int dy = -2; dy <= 2; dy++)
                    for (int dx = -2; dx <= 2; dx++) set(m, f, pos[i] + dx, pos[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        drawFormatBits(m, f, 0, size); // reserve the area; the real bits follow after masking
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean bit = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, bb = i / 3;
                set(m, f, a, bb, bit);
                set(m, f, bb, a, bit);
            }
        }
    }

    private static void drawFinder(boolean[][] m, boolean[][] f, int cx, int cy, int size) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                int x = cx + dx, y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) set(m, f, x, y, dist != 2 && dist != 4);
            }
    }

    private static void drawFormatBits(boolean[][] m, boolean[][] f, int mask, int size) {
        int data = 0 << 3 | mask; // error correction level M has the indicator bits 00
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(m, f, 8, i, bit(bits, i));
        set(m, f, 8, 7, bit(bits, 6));
        set(m, f, 8, 8, bit(bits, 7));
        set(m, f, 7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(m, f, 14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(m, f, size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(m, f, 8, size - 15 + i, bit(bits, i));
        set(m, f, 8, size - 8, true); // the always-dark module
    }

    private static boolean bit(int x, int i) { return ((x >>> i) & 1) != 0; }

    private static void drawCodewords(boolean[][] m, boolean[][] f, byte[] data, int size) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++)
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!f[y][x] && i < data.length * 8) {
                        m[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
        }
    }

    private static void applyMask(boolean[][] m, boolean[][] f, int mask, int size) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                boolean invert;
                switch (mask) {
                    case 0: invert = (x + y) % 2 == 0; break;
                    case 1: invert = y % 2 == 0; break;
                    case 2: invert = x % 3 == 0; break;
                    case 3: invert = (x + y) % 3 == 0; break;
                    case 4: invert = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: invert = x * y % 2 + x * y % 3 == 0; break;
                    case 6: invert = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: invert = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (!f[y][x] && invert) m[y][x] = !m[y][x];
            }
    }

    // ---- choosing the mask: the standard four penalty rules ----

    private static int penalty(boolean[][] m, int size) {
        int result = 0, dark = 0;
        for (int y = 0; y < size; y++) {            // rows: runs of 5+ and finder-like patterns
            int run = 1;
            for (int x = 0; x < size; x++) {
                if (m[y][x]) dark++;
                if (x > 0 && m[y][x] == m[y][x - 1]) { run++; if (run == 5) result += 3; else if (run > 5) result++; } else run = 1;
                if (x + 6 < size && finderLike(m, x, y, true)) result += 40;
            }
        }
        for (int x = 0; x < size; x++) {            // columns
            int run = 1;
            for (int y = 0; y < size; y++) {
                if (y > 0 && m[y][x] == m[y - 1][x]) { run++; if (run == 5) result += 3; else if (run > 5) result++; } else run = 1;
                if (y + 6 < size && finderLike(m, x, y, false)) result += 40;
            }
        }
        for (int y = 0; y < size - 1; y++)           // 2x2 blocks of one colour
            for (int x = 0; x < size - 1; x++)
                if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1]) result += 3;
        int total = size * size;                     // balance of dark and light
        int k = (Math.abs(dark * 20 - total * 10) + total - 1) / total - 1;
        return result + k * 10;
    }

    /** dark-light-dark-dark-dark-light-dark, with four light modules on either side (where inside the code). */
    private static boolean finderLike(boolean[][] m, int x, int y, boolean horizontal) {
        boolean[] core = {true, false, true, true, true, false, true};
        for (int i = 0; i < 7; i++) if ((horizontal ? m[y][x + i] : m[y + i][x]) != core[i]) return false;
        int size = m.length;
        boolean before = true, after = true;
        for (int i = 1; i <= 4; i++) {
            int bx = horizontal ? x - i : x, by = horizontal ? y : y - i;
            int ax = horizontal ? x + 6 + i : x, ay = horizontal ? y : y + 6 + i;
            if (bx >= 0 && by >= 0 && m[by][bx]) before = false;
            if (ax < size && ay < size && m[ay][ax]) after = false;
        }
        return before || after;
    }
}
