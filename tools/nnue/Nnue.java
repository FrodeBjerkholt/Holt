/*
* This file is part of Holt, an UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt &lt;frode.bjerkholt@gmail.com&gt;.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see &lt;https://www.gnu.org/licenses/&gt;.
*/
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Reads the nets embedded in a Stockfish 17.1 exe and evaluates positions with the big one, exactly as Stockfish does.
 *
 * The file format and the arithmetic are Stockfish's, from its src/nnue, copyright the Stockfish developers and
 * licensed under the GPL version 3 as Holt is. See README.md beside this file for what it is used for.
 */
public class Nnue {
    static final int VERSION = 0x7AF32F20;
    static final int INPUTS = 22528, BUCKETS = 8, STACKS = 8;
    static final byte[] LEB_MAGIC = "COMPRESSED_LEB128".getBytes();
    static final int PS_KING = 640, PS_NB = 704;

    int L1;
    short[] ftBias, ftW;   // ftW[input * L1 + i]
    int[] psqtW;           // psqtW[input * 8 + bucket]
    int[][] fc0B = new int[STACKS][], fc1B = new int[STACKS][];
    int[] fc2B = new int[STACKS];
    byte[][] fc0W = new byte[STACKS][], fc1W = new byte[STACKS][], fc2W = new byte[STACKS][];
    String description;
    int hash, endOffset;

    static final class Reader {
        final byte[] b; int pos;
        Reader(byte[] b, int pos) { this.b = b; this.pos = pos; }
        int u32() { int v = (b[pos] & 0xff) | (b[pos + 1] & 0xff) << 8 | (b[pos + 2] & 0xff) << 16 | (b[pos + 3] & 0xff) << 24; pos += 4; return v; }
        byte i8() { return b[pos++]; }
        void magic() { for (int i = 0; i < LEB_MAGIC.length; i++) if (b[pos + i] != LEB_MAGIC[i]) throw new RuntimeException("no LEB128 magic at " + pos); pos += LEB_MAGIC.length; }
        /** Decodes one LEB128 block of 16-bit values until the block is exhausted, returning how many there were. */
        long[] lebAll16() {
            magic();
            int bytesLeft = u32(), end = pos + bytesLeft, n = 0;
            long[] out = new long[bytesLeft];
            while (pos < end) out[n++] = decode(16);
            pos = end;
            return Arrays.copyOf(out, n);
        }
        long decode(int bits) {
            long result = 0; int shift = 0;
            while (true) {
                int byt = b[pos++] & 0xff;
                result |= (long) (byt & 0x7f) << shift;
                shift += 7;
                if ((byt & 0x80) == 0) { if (!(bits <= shift || (byt & 0x40) == 0)) result |= ~((1L << shift) - 1); break; }
                if (shift >= bits) break;
            }
            return result;
        }
        void lebShorts(short[] dst) {
            magic();
            int bytesLeft = u32(), end = pos + bytesLeft;
            for (int n = 0; n < dst.length; n++) dst[n] = (short) decode(16);
            if (pos != end) throw new RuntimeException("short block mismatch " + pos + " vs " + end);
        }
        void lebInts(int[] dst) {
            magic();
            int bytesLeft = u32(), end = pos + bytesLeft;
            for (int n = 0; n < dst.length; n++) dst[n] = (int) decode(32);
            if (pos != end) throw new RuntimeException("int block mismatch " + pos + " vs " + end);
        }
    }

    static List<Integer> findNets(byte[] exe) {
        List<Integer> r = new ArrayList<>();
        for (int i = 0; i + 16 <= exe.length; i++)
            if (exe[i] == 0x20 && exe[i + 1] == 0x2F && (exe[i + 2] & 0xff) == 0xF3 && exe[i + 3] == 0x7A) {
                int size = (exe[i + 8] & 0xff) | (exe[i + 9] & 0xff) << 8 | (exe[i + 10] & 0xff) << 16 | (exe[i + 11] & 0xff) << 24;
                if (size > 0 && size < 1024 && i + 12 + size < exe.length && exe[i + 12] >= 32 && exe[i + 12] < 127) r.add(i);
            }
        return r;
    }

    Nnue(byte[] data, int offset) {
        Reader r = new Reader(data, offset);
        if (r.u32() != VERSION) throw new RuntimeException("bad version");
        hash = r.u32();
        int size = r.u32();
        description = new String(data, r.pos, size); r.pos += size;
        int ftHash = r.u32();
        long[] biases = r.lebAll16();
        L1 = biases.length;
        if ((ftHash ^ (L1 * 2)) != 0x7f234cb8) throw new RuntimeException("unexpected FT hash for L1=" + L1);
        ftBias = new short[L1];
        for (int i = 0; i < L1; i++) ftBias[i] = (short) biases[i];
        ftW = new short[INPUTS * L1]; r.lebShorts(ftW);
        psqtW = new int[INPUTS * BUCKETS]; r.lebInts(psqtW);
        for (int s = 0; s < STACKS; s++) {
            r.u32();
            fc0B[s] = new int[16]; for (int i = 0; i < 16; i++) fc0B[s][i] = r.u32();
            fc0W[s] = new byte[16 * L1]; for (int i = 0; i < 16 * L1; i++) fc0W[s][i] = r.i8();
            fc1B[s] = new int[32]; for (int i = 0; i < 32; i++) fc1B[s][i] = r.u32();
            fc1W[s] = new byte[32 * 32]; for (int i = 0; i < 32 * 32; i++) fc1W[s][i] = r.i8();
            fc2B[s] = r.u32();
            fc2W[s] = new byte[32]; for (int i = 0; i < 32; i++) fc2W[s][i] = r.i8();
        }
        endOffset = r.pos;
    }

    // ---------------------------------------------------------------- position
    static final class Pos {
        int[] sq = new int[64]; boolean wtm = true;
        static Pos fen(String fen) {
            Pos p = new Pos(); String[] t = fen.trim().split("\\s+");
            int rank = 7, file = 0;
            for (char c : t[0].toCharArray()) {
                if (c == '/') { rank--; file = 0; }
                else if (Character.isDigit(c)) file += c - '0';
                else { p.sq[rank * 8 + file] = piece(c); file++; }
            }
            p.wtm = t.length < 2 || t[1].equals("w");
            return p;
        }
        static int piece(char c) { int t = "PNBRQK".indexOf(Character.toUpperCase(c)) + 1; return Character.isUpperCase(c) ? t : t + 8; }
        static char chr(int pc) { return " PNBRQK  pnbrqk".charAt(pc); }
        String fen() {
            StringBuilder sb = new StringBuilder();
            for (int r = 7; r >= 0; r--) { int e = 0; for (int f = 0; f < 8; f++) { int pc = sq[r * 8 + f]; if (pc == 0) e++; else { if (e > 0) sb.append(e); e = 0; sb.append(chr(pc)); } } if (e > 0) sb.append(e); if (r > 0) sb.append('/'); }
            return sb + (wtm ? " w" : " b") + " - - 0 1";
        }
        Pos copy() { Pos p = new Pos(); p.sq = sq.clone(); p.wtm = wtm; return p; }
        int count() { int n = 0; for (int v : sq) if (v != 0) n++; return n; }
        int king(int c) { for (int s = 0; s < 64; s++) if (sq[s] == (c == 0 ? 6 : 14)) return s; throw new RuntimeException("no king " + fen()); }
        int material() { int m = 0; int[] w = {0, 1, 3, 3, 5, 9, 0}; for (int v : sq) if (v != 0) m += w[v & 7]; return m; }
        static int square(String s) { return (s.charAt(1) - '1') * 8 + (s.charAt(0) - 'a'); }
        /** Edits: Xe4 remove; Ne4 put white knight; ne4 put black knight; e2-e4 move; stm:b / stm:w; flip. */
        Pos edit(String edits) {
            Pos p = copy();
            for (String e : edits.trim().split("\\s+")) {
                if (e.isEmpty()) continue;
                if (e.equals("flip")) p.wtm = !p.wtm;
                else if (e.startsWith("stm:")) p.wtm = e.charAt(4) == 'w';
                else if (e.length() == 5 && e.charAt(2) == '-') { int a = square(e.substring(0, 2)), b = square(e.substring(3)); if (p.sq[a] == 0 || p.sq[b] != 0) throw new RuntimeException("bad move " + e + " in " + p.fen()); p.sq[b] = p.sq[a]; p.sq[a] = 0; }
                else if (e.charAt(0) == 'X') { if (p.sq[square(e.substring(1))] == 0) throw new RuntimeException("nothing to remove " + e); p.sq[square(e.substring(1))] = 0; }
                else { if (p.sq[square(e.substring(1))] != 0) throw new RuntimeException("occupied " + e + " in " + p.fen()); p.sq[square(e.substring(1))] = piece(e.charAt(0)); }
            }
            return p;
        }
    }

    // ---------------------------------------------------------------- evaluation
    static int fileClass(int f) { return Math.min(f, 7 - f); }
    static int clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }

    static int feature(int persp, int ksq, int sq, int pc) {
        int kf = ksq & 7, kr = ksq >> 3;
        int orient = persp == 0 ? (kf <= 3 ? 7 : 0) : (kf <= 3 ? 63 : 56);
        int bucket = persp == 0 ? (7 - kr) * 4 + fileClass(kf) : kr * 4 + fileClass(kf);
        int type = pc & 7, color = pc >> 3;
        int pidx = type == 6 ? PS_KING : ((type - 1) * 2 + (color == persp ? 0 : 1)) * 64;
        return (sq ^ orient) + pidx + bucket * PS_NB;
    }

    static final class Out { int bucket, psqt, positional; int[] psqtAll = new int[8], posAll = new int[8]; int stm() { return psqt + positional; } }

    Out evaluate(Pos p, boolean allBuckets) {
        int[][] acc = new int[2][L1]; long[][] pacc = new long[2][8];
        for (int c = 0; c < 2; c++) {
            for (int i = 0; i < L1; i++) acc[c][i] = ftBias[i];
            int ksq = p.king(c);
            for (int s = 0; s < 64; s++) if (p.sq[s] != 0) {
                int f = feature(c, ksq, s, p.sq[s]);
                int base = f * L1; int[] a = acc[c]; short[] w = ftW;
                for (int i = 0; i < L1; i++) a[i] += w[base + i];
                int pb = f * 8; for (int b = 0; b < 8; b++) pacc[c][b] += psqtW[pb + b];
            }
        }
        int stm = p.wtm ? 0 : 1, nstm = 1 - stm, half = L1 / 2;
        int[] in = new int[L1];
        for (int pp = 0; pp < 2; pp++) {
            int persp = pp == 0 ? stm : nstm, off = pp * half;
            for (int j = 0; j < half; j++) { int a = clamp(acc[persp][j], 0, 127), b = clamp(acc[persp][j + half], 0, 127); in[off + j] = (a * b) >> 7; }
        }
        Out o = new Out(); o.bucket = (p.count() - 1) / 4;
        for (int b = 0; b < 8; b++) if (allBuckets || b == o.bucket) {
            o.psqtAll[b] = ((int) (pacc[stm][b] - pacc[nstm][b]) / 2) / 16;
            o.posAll[b] = propagate(b, in) / 16;
        }
        o.psqt = o.psqtAll[o.bucket]; o.positional = o.posAll[o.bucket];
        return o;
    }

    int propagate(int s, int[] in) {
        int[] o0 = new int[16];
        for (int i = 0; i < 16; i++) { long sum = fc0B[s][i]; int base = i * L1; byte[] w = fc0W[s]; for (int j = 0; j < L1; j++) sum += w[base + j] * in[j]; o0[i] = (int) sum; }
        int[] in1 = new int[32];
        for (int i = 0; i < 15; i++) { in1[i] = (int) Math.min(127L, ((long) o0[i] * o0[i]) >> 19); in1[15 + i] = clamp(o0[i] >> 6, 0, 127); }
        int[] a1 = new int[32];
        for (int i = 0; i < 32; i++) { int sum = fc1B[s][i]; for (int j = 0; j < 32; j++) sum += fc1W[s][i * 32 + j] * in1[j]; a1[i] = clamp(sum >> 6, 0, 127); }
        long o2 = fc2B[s]; for (int j = 0; j < 32; j++) o2 += fc2W[s][j] * a1[j];
        long fwd = ((long) o0[15] * (600 * 16)) / (127 * 64);
        return (int) (o2 + fwd);
    }

    /** Stockfish's internal-units-to-centipawns conversion (uci.cpp win_rate_params). */
    static double aParam(int material) {
        double m = clamp(material, 17, 78) / 58.0;
        return ((-13.50030198 * m + 40.92780883) * m - 36.82753545) * m + 386.83004070;
    }
    static int cp(int v, Pos p) { return (int) Math.round(100.0 * v / aParam(p.material())); }

    /** Stockfish's expected score for white, from the win rate model in its uci.cpp: the wins and half the draws. */
    static double expected(int v, Pos p) {
        double m = clamp(p.material(), 17, 78) / 58.0;
        double a = aParam(p.material());
        double b = ((96.53354896 * m - 165.79058388) * m + 90.89679019) * m + 49.29561889;
        double win = 1 / (1 + Math.exp((a - v) / b)), loss = 1 / (1 + Math.exp((a + v) / b));
        return 0.5 + (win - loss) / 2;
    }

    /** White-relative internal value. */
    int white(Pos p) { Out o = evaluate(p, false); return p.wtm ? o.stm() : -o.stm(); }
    int whiteCp(Pos p) { return cp(white(p), p); }

    // ---------------------------------------------------------------- commands
    public static void main(String[] args) throws Exception {
        byte[] exe = Files.readAllBytes(Paths.get(args[0]));
        List<Integer> nets = findNets(exe);
        Nnue big = null;
        for (int off : nets) {
            try {
                Nnue n = new Nnue(exe, off);
                System.err.printf("net at %d: L1=%d hash=%08x desc=%s bytes=%d%n", off, n.L1, n.hash, n.description, n.endOffset - off);
                if (n.L1 == 3072) big = n;
            } catch (RuntimeException e) { System.err.println("candidate at " + off + " rejected: " + e.getMessage()); }
        }
        if (big == null) throw new RuntimeException("big net not found");
        String cmd = args[1];
        switch (cmd) {
            case "verify" -> { for (int i = 2; i < args.length; i++) big.verify(args[i]); }
            case "psqt" -> big.psqt();
            case "epd" -> big.epd(Arrays.copyOfRange(args, 2, args.length));
            case "probe" -> new Probes(big).run();
            case "features" -> new Features(big).run(Arrays.copyOfRange(args, 2, args.length));
            case "label" -> { for (String line : Files.readAllLines(Paths.get(args[2]))) { String t = line.trim(); String[] f = t.split("\s+"); if (f.length < 4 || !f[0].contains("/")) continue; Pos p = Pos.fen(f[0] + " " + f[1]); int v = big.white(p); System.out.println(t + " ce " + cp(v, p) + "; c8 \"" + String.format(Locale.ROOT, "%.4f", expected(v, p)) + "\";"); } }
            case "evals" -> { for (int i = 2; i < args.length; i++) for (String line : Files.readAllLines(Paths.get(args[i]))) { String[] t = line.trim().split("\\s+"); if (t.length < 4 || !t[0].contains("/")) continue; Pos p = Pos.fen(t[0] + " " + t[1]); Out o = big.evaluate(p, false); int v = p.wtm ? o.stm() : -o.stm(); System.out.println(t[0] + " " + t[1] + " " + t[2] + " " + t[3] + "\t" + v + "\t" + cp(v, p) + "\t" + o.bucket + "\t" + (Features.quiet(p) ? 1 : 0)); } }
            default -> throw new RuntimeException("unknown command " + cmd);
        }
    }

    void verify(String fen) {
        Pos p = Pos.fen(fen); Out o = evaluate(p, true);
        int v = p.wtm ? o.stm() : -o.stm();
        System.out.printf("%s%n  bucket %d  psqt %d  positional %d  value(stm) %d  white cp %+d  (a=%.2f)%n", fen, o.bucket, o.psqt, o.positional, o.stm(), cp(v, p), aParam(p.material()));
        for (int b = 0; b < 8; b++) System.out.printf("  bucket %d: psqt %+7.2f positional %+7.2f total %+7.2f%n", b, cp(o.psqtAll[b], p) / 100.0, cp(o.posAll[b], p) / 100.0, cp(o.psqtAll[b] + o.posAll[b], p) / 100.0);
        removalBoard(p);
    }

    void removalBoard(Pos p) {
        int base = whiteCp(p);
        for (int r = 7; r >= 0; r--) {
            StringBuilder sb = new StringBuilder("   ");
            for (int f = 0; f < 8; f++) {
                int s = r * 8 + f; int pc = p.sq[s];
                if (pc == 0 || (pc & 7) == 6) sb.append(String.format(" %c      ", pc == 0 ? '.' : Pos.chr(pc)));
                else { Pos q = p.copy(); q.sq[s] = 0; sb.append(String.format(" %c%+6.2f", Pos.chr(pc), (base - whiteCp(q)) / 100.0)); }
            }
            System.out.println(sb);
        }
    }

    // ------------------------------------------------ PSQT read straight off the weights
    /** PSQT weight difference (own-perspective minus enemy-perspective) for white piece `type` on `sq`; divide by 32 for internal units. */
    int psqtValue(int type, int sq, int kOwn, int kEnemy, int b) {
        int fOwn = feature(0, kOwn, sq, type), fEnemy = feature(1, kEnemy, sq, type);
        return psqtW[fOwn * 8 + b] - psqtW[fEnemy * 8 + b];
    }

    static void grid(double[] t, double mean) {
        for (int r = 7; r >= 0; r--) { StringBuilder sb = new StringBuilder("   "); for (int f = 0; f < 8; f++) sb.append(String.format("%7.1f", t[r * 8 + f] - mean)); System.out.println(sb); }
    }

    void psqt() {
        String[] names = {"", "PAWN", "KNIGHT", "BISHOP", "ROOK", "QUEEN"};
        for (int type = 1; type <= 5; type++) {
            for (int b = 0; b < 8; b++) {
                double[] avg = new double[64], g1g8 = new double[64];
                for (int sq = 0; sq < 64; sq++) {
                    double sum = 0; int n = 0;
                    for (int ko = 0; ko < 64; ko++) for (int ke = 0; ke < 64; ke++) { if (ko == sq || ke == sq || ko == ke) continue; sum += psqtValue(type, sq, ko, ke, b) / 32.0; n++; }
                    avg[sq] = sum / n;
                    g1g8[sq] = psqtValue(type, sq, Pos.square("g1"), Pos.square("g8"), b) / 32.0;
                }
                double[] sym = new double[64]; for (int sq = 0; sq < 64; sq++) sym[sq] = (avg[sq] + avg[sq ^ 7]) / 2;
                double mean = 0; int n = 0; for (int sq = 0; sq < 64; sq++) { if (type == 1 && (sq < 8 || sq >= 56)) continue; mean += sym[sq]; n++; } mean /= n;
                double meanG = 0; n = 0; for (int sq = 0; sq < 64; sq++) { if (type == 1 && (sq < 8 || sq >= 56)) continue; meanG += g1g8[sq]; n++; } meanG /= n;
                System.out.printf("PSQT %s bucket %d (pieces %d-%d): mean over squares %.1f internal (king-averaged), %.1f (Kg1 vs Kg8)%n", names[type], b, b * 4 + 1, b * 4 + 4, mean, meanG);
                System.out.println("  king-averaged, symmetrised, mean removed (internal units, white's view, rank 8 first):");
                grid(sym, mean);
                System.out.println("  own king g1, enemy king g8, mean removed:");
                grid(g1g8, meanG);
            }
        }
        System.out.println("KING PSQT (internal units, white's view). White king on each square with the black king on g8; and black king on each square with the white king on g1.");
        for (int b : new int[]{7, 5, 3, 1}) {
            double[] wk = new double[64], bk = new double[64];
            for (int sq = 0; sq < 64; sq++) {
                int g8 = Pos.square("g8"), g1 = Pos.square("g1");
                wk[sq] = sq == g8 ? 0 : (psqtW[feature(0, sq, sq, 6) * 8 + b] - psqtW[feature(1, g8, sq, 6) * 8 + b]) / 32.0;
                bk[sq] = sq == g1 ? 0 : (psqtW[feature(0, g1, sq, 14) * 8 + b] - psqtW[feature(1, sq, sq, 14) * 8 + b]) / 32.0;
            }
            System.out.println(" bucket " + b + " white king (mean removed):"); double m = 0; for (double v : wk) m += v; grid(wk, m / 64);
            System.out.println(" bucket " + b + " black king (mean removed):"); m = 0; for (double v : bk) m += v; grid(bk, m / 64);
        }
    }

    // ------------------------------------------------ EPD: removal deltas over real positions
    void epd(String[] files) throws IOException {
        String[] names = {"", "P", "N", "B", "R", "Q", "K"};
        double[][] sum = new double[7][8]; int[][] cnt = new int[7][8];
        double[][][] sqSum = new double[3][7][64]; int[][][] sqCnt = new int[3][7][64];
        double[] matSum = new double[8]; int[] posCnt = new int[8];
        double[] psqtAbs = new double[8], posAbs = new double[8];
        int positions = 0;
        for (String file : files) for (String line : Files.readAllLines(Paths.get(file))) {
            String[] t = line.trim().split("\\s+"); if (t.length < 2 || !t[0].contains("/")) continue;
            Pos p = Pos.fen(t[0] + " " + t[1]);
            Out o = evaluate(p, false); int base = p.wtm ? o.stm() : -o.stm();
            int b = o.bucket; positions++; posCnt[b]++; matSum[b] += p.material();
            psqtAbs[b] += Math.abs(o.psqt); posAbs[b] += Math.abs(o.positional);
            for (int s = 0; s < 64; s++) { int pc = p.sq[s]; if (pc == 0 || (pc & 7) == 6) continue;
                Pos q = p.copy(); q.sq[s] = 0; int delta = base - white(q); if (pc > 8) delta = -delta;
                int type = pc & 7; int own = pc > 8 ? s ^ 56 : s;
                sum[type][b] += delta; cnt[type][b]++;
                sqSum[0][type][own] += delta; sqCnt[0][type][own]++;
                if (b >= 6) { sqSum[1][type][own] += delta; sqCnt[1][type][own]++; } else if (b <= 3) { sqSum[2][type][own] += delta; sqCnt[2][type][own]++; }
            }
        }
        System.out.println("positions: " + positions);
        System.out.println("Mean removal value per piece type and bucket (internal units; cp in brackets using the bucket's mean material):");
        System.out.printf("%-8s", "bucket"); for (int b = 0; b < 8; b++) System.out.printf("%16s", b + " (n=" + posCnt[b] + ")"); System.out.println();
        for (int type = 1; type <= 5; type++) { System.out.printf("%-8s", names[type]); for (int b = 0; b < 8; b++) { if (cnt[type][b] == 0) { System.out.printf("%16s", "-"); continue; } double v = sum[type][b] / cnt[type][b]; double a = aParam((int) Math.round(matSum[b] / posCnt[b])); System.out.printf("%9.0f (%4.0f)", v, 100 * v / a); } System.out.println(); }
        System.out.print("pawn=100:"); for (int b = 0; b < 8; b++) { if (cnt[1][b] == 0) continue; double pv = sum[1][b] / cnt[1][b]; System.out.printf("  b%d N %.0f B %.0f R %.0f Q %.0f", b, 100 * sum[2][b] / cnt[2][b] / pv, 100 * sum[3][b] / cnt[3][b] / pv, 100 * sum[4][b] / cnt[4][b] / pv, 100 * sum[5][b] / cnt[5][b] / pv); } System.out.println();
        System.out.print("mean |psqt| vs |positional| per bucket (internal):"); for (int b = 0; b < 8; b++) if (posCnt[b] > 0) System.out.printf("  b%d %.0f/%.0f", b, psqtAbs[b] / posCnt[b], posAbs[b] / posCnt[b]); System.out.println();
        String[] sets = {"all buckets", "buckets 6-7 (middlegame)", "buckets 0-3 (endgame)"};
        for (int k = 0; k < 3; k++) for (int type = 1; type <= 5; type++) {
            System.out.println("Removal value by square, " + names[type] + ", " + sets[k] + " (internal units, owner's view, rank 8 first; count in brackets):");
            for (int r = 7; r >= 0; r--) { StringBuilder sb = new StringBuilder("   "); for (int f = 0; f < 8; f++) { int s = r * 8 + f; sb.append(sqCnt[k][type][s] == 0 ? String.format("%12s", "-") : String.format("%7.0f(%3d)", sqSum[k][type][s] / sqCnt[k][type][s], sqCnt[k][type][s])); } System.out.println(sb); }
        }
    }

    // ------------------------------------------------ conditional removal values by classical feature, over real positions
    static final class Features {
        final Nnue n; final TreeMap<String, double[]> st = new TreeMap<>();
        Features(Nnue n) { this.n = n; }
        static long bit(int s) { return 1L << s; }
        static boolean on(int f, int r) { return f >= 0 && f < 8 && r >= 0 && r < 8; }
        static final int[][] KN = {{1, 2}, {2, 1}, {-1, 2}, {-2, 1}, {1, -2}, {2, -1}, {-1, -2}, {-2, -1}};
        static final int[][] KG = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        static final int[][] BD = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}}, RD = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        static final int[] VAL = {0, 1, 3, 3, 5, 9, 50};
        static long attacks(int[] sq, int s, int pc) {
            int type = pc & 7, color = pc >> 3, f = s & 7, r = s >> 3; long a = 0;
            if (type == 1) { int rr = r + (color == 0 ? 1 : -1); if (rr >= 0 && rr < 8) { if (f > 0) a |= bit(rr * 8 + f - 1); if (f < 7) a |= bit(rr * 8 + f + 1); } }
            else if (type == 2 || type == 6) { for (int[] d : type == 2 ? KN : KG) if (on(f + d[0], r + d[1])) a |= bit((r + d[1]) * 8 + f + d[0]); }
            else { if (type != 4) for (int[] d : BD) a |= ray(sq, f, r, d); if (type != 3) for (int[] d : RD) a |= ray(sq, f, r, d); }
            return a;
        }
        static long ray(int[] sq, int f, int r, int[] d) { long a = 0; int ff = f + d[0], rr = r + d[1]; while (on(ff, rr)) { a |= bit(rr * 8 + ff); if (sq[rr * 8 + ff] != 0) break; ff += d[0]; rr += d[1]; } return a; }
        void add(String key, double delta) { double[] s = st.computeIfAbsent(key, k -> new double[2]); s[0]++; s[1] += delta; }
        void mob(String key, int m, double delta) { double[] s = st.computeIfAbsent("~mobility " + key, k -> new double[5]); s[0]++; s[1] += m; s[2] += delta; s[3] += (double) m * m; s[4] += (double) m * delta; }
        static int dist(int a, int b) { return Math.max(Math.abs((a & 7) - (b & 7)), Math.abs((a >> 3) - (b >> 3))); }
        /** No king in check, no piece attacked by a lesser piece or a pawn, nothing attacked and undefended. */
        static boolean quiet(Pos p) {
            int[] sq = p.sq; long[] attBy = new long[2]; int[][] minAtt = new int[2][64];
            for (int c = 0; c < 2; c++) Arrays.fill(minAtt[c], 99);
            for (int s = 0; s < 64; s++) if (sq[s] != 0) { int c = sq[s] >> 3, ty = sq[s] & 7; long a = attacks(sq, s, sq[s]); attBy[c] |= a; for (int x = 0; x < 64; x++) if ((a & bit(x)) != 0) minAtt[c][x] = Math.min(minAtt[c][x], VAL[ty]); }
            for (int s = 0; s < 64; s++) { int pc = sq[s]; if (pc == 0) continue; int c = pc >> 3, e = 1 - c, ty = pc & 7;
                if ((attBy[e] & bit(s)) == 0) continue;
                if (ty == 6 || minAtt[e][s] < VAL[ty] || (attBy[c] & bit(s)) == 0) return false; }
            return true;
        }
        static String near(int d) { return d <= 2 ? "near(<=2)" : d <= 4 ? "mid(3-4)" : "far(>=5)"; }

        void run(String[] files) throws IOException {
            int positions = 0;
            for (String file : files) for (String line : Files.readAllLines(Paths.get(file))) {
                String[] t = line.trim().split("\\s+"); if (t.length < 2 || !t[0].contains("/")) continue;
                Pos p = Pos.fen(t[0] + " " + t[1]); positions++;
                int base = n.white(p); int b = (p.count() - 1) / 4; String G = b >= 6 ? "mg(b6-7)" : b >= 4 ? "mid(b4-5)" : "eg(b0-3)";
                int[] sq = p.sq;
                long[] att = new long[64], attBy = new long[2], pawnAtt = new long[2], pawns = new long[2], occ = new long[2];
                int[][] minAtt = new int[2][64]; int[] bishops = new int[2], kings = new int[2];
                for (int c = 0; c < 2; c++) Arrays.fill(minAtt[c], 99);
                for (int s = 0; s < 64; s++) if (sq[s] != 0) {
                    int c = sq[s] >> 3, ty = sq[s] & 7; att[s] = attacks(sq, s, sq[s]); attBy[c] |= att[s]; occ[c] |= bit(s);
                    if (ty == 1) { pawns[c] |= bit(s); pawnAtt[c] |= att[s]; } if (ty == 3) bishops[c]++; if (ty == 6) kings[c] = s;
                    for (int x = 0; x < 64; x++) if ((att[s] & bit(x)) != 0) minAtt[c][x] = Math.min(minAtt[c][x], VAL[ty]);
                }
                for (int s = 0; s < 64; s++) { int pc = sq[s]; if (pc == 0 || (pc & 7) == 6) continue;
                    int c = pc >> 3, e = 1 - c, ty = pc & 7, f = s & 7, r = s >> 3, dir = c == 0 ? 1 : -1, rr = c == 0 ? r : 7 - r;
                    Pos q = p.copy(); q.sq[s] = 0; int delta = base - n.white(q); if (c == 1) delta = -delta;
                    String T = "PNBRQ".substring(ty - 1, ty);
                    boolean ownToMove = p.wtm == (c == 0);
                    for (String g : new String[]{G, "all"}) {
                        add(T + " all/" + g, delta);
                        if (ty == 1) {
                            boolean passed = true, isolated = true, doubled = false, connected = false, support = false;
                            for (int df = -1; df <= 1; df++) { int ff = f + df; if (ff < 0 || ff > 7) continue; for (int x = r + dir; x >= 0 && x < 8; x += dir) if ((pawns[e] & bit(x * 8 + ff)) != 0) passed = false; }
                            for (int df = -1; df <= 1; df += 2) { int ff = f + df; if (ff < 0 || ff > 7) continue;
                                for (int x = 0; x < 8; x++) if ((pawns[c] & bit(x * 8 + ff)) != 0) isolated = false;
                                if ((pawns[c] & bit(r * 8 + ff)) != 0) connected = true;
                                int xb = r - dir; if (xb >= 0 && xb < 8 && (pawns[c] & bit(xb * 8 + ff)) != 0) connected = true;
                                for (int x = r; x >= 0 && x < 8; x -= dir) if ((pawns[c] & bit(x * 8 + ff)) != 0) support = true; }
                            for (int x = 0; x < 8; x++) if (x != r && (pawns[c] & bit(x * 8 + f)) != 0) doubled = true;
                            int stopR = r + dir; boolean stopAttacked = stopR >= 0 && stopR < 8 && (pawnAtt[e] & bit(stopR * 8 + f)) != 0;
                            boolean backward = !isolated && !support && stopAttacked && !passed;
                            add("P rank " + (rr + 1) + (passed ? " passed" : " not passed") + "/" + g, delta);
                            add("P " + (isolated ? "isolated" : "not isolated") + "/" + g, delta);
                            add("P " + (doubled ? "doubled" : "not doubled") + "/" + g, delta);
                            add("P " + (connected ? "connected" : "not connected") + "/" + g, delta);
                            add("P " + (backward ? "backward" : "not backward") + "/" + g, delta);
                            if (!passed && !isolated && !doubled && !backward) add("P plain (none of the above)/" + g, delta);
                            if (passed) { int stop = stopR >= 0 && stopR < 8 ? stopR * 8 + f : s;
                                add("P passed, own king " + near(dist(kings[c], stop)) + "/" + g, delta);
                                add("P passed, enemy king " + near(dist(kings[e], stop)) + "/" + g, delta);
                                add("P passed, " + (connected ? "connected" : "not connected") + "/" + g, delta);
                                boolean blocked = sq[stop] != 0 && stop != s; add("P passed, stop square " + (blocked ? "blocked" : "free") + "/" + g, delta); }
                        } else {
                            int m = Long.bitCount(att[s] & ~occ[c]);
                            mob(T + "/" + g, m, delta);
                            boolean pawnAttacked = (pawnAtt[e] & bit(s)) != 0, attacked = (attBy[e] & bit(s)) != 0, defended = (attBy[c] & bit(s)) != 0;
                            boolean lesser = !pawnAttacked && minAtt[e][s] < VAL[ty];
                            String cat = pawnAttacked ? "pawn-attacked" : lesser ? "lesser-attacked" : (attacked && !defended) ? "hanging" : "safe";
                            add("T " + T + " " + cat + ", " + (ownToMove ? "own to move" : "enemy to move") + "/" + g, delta);
                            if (ty == 2) { boolean safe = true; for (int df = -1; df <= 1; df += 2) { int ff = f + df; if (ff < 0 || ff > 7) continue; for (int x = r + dir; x >= 0 && x < 8; x += dir) if ((pawns[e] & bit(x * 8 + ff)) != 0) safe = false; }
                                boolean outpost = rr >= 3 && rr <= 5 && (pawnAtt[c] & bit(s)) != 0 && safe;
                                add("N " + (outpost ? "outpost (rank 4-6, pawn-supported, no enemy pawn can attack)" : "not outpost") + "/" + g, delta); }
                            if (ty == 3) { add("B " + (bishops[c] >= 2 ? "one of a pair" : "lone bishop") + "/" + g, delta);
                                int same = 0; for (int x = 0; x < 64; x++) if ((pawns[c] & bit(x)) != 0 && (((x & 7) + (x >> 3)) & 1) == ((f + r) & 1)) same++;
                                add("B own pawns on its colour: " + Math.min(same, 4) + (same >= 4 ? "+" : "") + "/" + g, delta); }
                            if (ty == 4) { boolean ownP = false, enP = false; for (int x = 0; x < 8; x++) { if ((pawns[c] & bit(x * 8 + f)) != 0) ownP = true; if ((pawns[e] & bit(x * 8 + f)) != 0) enP = true; }
                                add("R file " + (ownP ? "closed (own pawn)" : enP ? "semi-open" : "open") + "/" + g, delta);
                                add("R " + (rr == 6 ? "on 7th" : "not on 7th") + "/" + g, delta); }
                        }
                    }
                }
            }
            System.out.println("positions: " + positions);
            System.out.println("Mean removal value (value to its owner) by feature. internal units; cp = internal / 3.78; % of the mean pawn in the same group.");
            for (Map.Entry<String, double[]> en : st.entrySet()) {
                String key = en.getKey(); double[] s = en.getValue();
                if (key.startsWith("~mobility")) continue;
                String g = key.substring(key.indexOf('/') + 1); double[] pawn = st.get("P all/" + g); double pv = pawn[1] / pawn[0];
                double mean = s[1] / s[0];
                System.out.printf("%-72s n=%6d  mean %7.0f  (%5.0f cp, %4.0f%% pawn)%n", key, (int) s[0], mean, mean / 3.78, 100 * mean / pv);
            }
            System.out.println("Mobility: least-squares slope of removal value against the piece's number of attacked squares not occupied by its own men.");
            for (Map.Entry<String, double[]> en : st.entrySet()) {
                String key = en.getKey(); if (!key.startsWith("~mobility")) continue; double[] s = en.getValue();
                double nn = s[0], sm = s[1], sd = s[2], smm = s[3], smd = s[4];
                double slope = (nn * smd - sm * sd) / (nn * smm - sm * sm);
                String g = key.substring(key.indexOf('/') + 1); double[] pawn = st.get("P all/" + g); double pv = pawn[1] / pawn[0];
                System.out.printf("%-72s n=%6d  mean mobility %5.1f  slope %6.1f internal/square = %4.1f cp = %4.1f%% pawn per square%n", key, (int) nn, sm / nn, slope, slope / 3.78, 100 * slope / pv);
            }
        }
    }

    // ------------------------------------------------ constructed probes
    static final class Probes {
        final Nnue n;
        Probes(Nnue n) { this.n = n; }

        static final String OPEN = "r1bqkb1r/pppp1ppp/2n2n2/4p3/4P3/2N2N2/PPPP1PPP/R1BQKB1R w - - 0 1";      // 32 pieces, bucket 7
        static final String MG = "r2q1rk1/pp1nbppp/2p1pn2/3p1b2/3P1B2/2P1PN2/PP1NBPPP/R2Q1RK1 w - - 0 1";      // 32, bucket 7, both castled
        static final String MG6 = "r4rk1/pp2bppp/2p1pn2/3p1b2/3P1B2/2P1PN2/PP2BPPP/R4RK1 w - - 0 1";          // 28, bucket 6, queens off
        static final String MGP = "rq2r1k1/pp2bppp/5n2/8/8/5N2/PP2BPPP/RQ2R1K1 w - - 0 1";                  // 22, bucket 5, c-d-e files free
        static final String ENDR = "r5k1/pp3ppp/8/8/8/8/PP3PPP/R5K1 w - - 0 1";                             // 14, bucket 3
        static final String ENDN = "6k1/pp3ppp/2n5/8/8/2N5/PP3PPP/6K1 w - - 0 1";                            // 14, bucket 3
        static final String ENDB_SAME = "6k1/pp1b1ppp/8/8/8/8/PP2BPPP/6K1 w - - 0 1";                        // 14, bucket 3, both light
        static final String ENDB_OPP = "6k1/pp2bppp/8/8/8/8/PP2BPPP/6K1 w - - 0 1";                          // 14, bucket 3, opposite
        static final String ENDP = "6k1/pp3ppp/8/8/8/8/PP3PPP/6K1 w - - 0 1";                                // 12, bucket 2

        double pawnRef(Pos p) {
            int base = n.whiteCp(p); double sum = 0; int k = 0;
            for (int s = 8; s < 56; s++) if (p.sq[s] == 1) { Pos q = p.copy(); q.sq[s] = 0; sum += base - n.whiteCp(q); k++; }
            return k == 0 ? 100 : sum / k;
        }

        void group(String title, String fen, String baseEdits, String... variants) {
            Pos base = Pos.fen(fen).edit(baseEdits);
            int baseCp = n.whiteCp(base); double pr = pawnRef(base);
            System.out.printf("%n== %s%n   base %s  [bucket %d]  eval %+d cp, mean white pawn worth %.0f cp%n", title, base.fen(), (base.count() - 1) / 4, baseCp, pr);
            for (int i = 0; i + 1 < variants.length; i += 2) {
                Pos v = base.edit(variants[i + 1]); int c = n.whiteCp(v); int d = c - baseCp;
                System.out.printf("   %-52s %+5d cp  delta %+5d cp = %+5.0f%% pawn  [b%d]%n", variants[i], c, d, 100.0 * d / pr, (v.count() - 1) / 4);
            }
        }

        void run() {
            String[][] ctx = {{"OPEN", OPEN}, {"MG", MG}, {"MG6", MG6}, {"MGP", MGP}, {"ENDR", ENDR}, {"ENDN", ENDN}, {"ENDB same", ENDB_SAME}, {"ENDB opp", ENDB_OPP}, {"ENDP", ENDP}};
            System.out.println("#### Contexts: eval, tempo and removal boards (cp, white's view)");
            for (String[] c : ctx) {
                Pos p = Pos.fen(c[1]); int w = n.whiteCp(p), bl = n.whiteCp(p.edit("flip"));
                System.out.printf("%n%s %s  bucket %d  wtm %+d  btm %+d  => tempo %.1f cp%n", c[0], c[1], (p.count() - 1) / 4, w, bl, (w - bl) / 2.0);
                n.removalBoard(p);
            }

            System.out.println("\n#### Bishop pair (base: each side one bishop and one knight)");
            group("pair, middlegame closed centre, queens off", MG6, "Xf4 Xf5",
                "white N->B (Xf3 Bd2): white has the pair", "Xf3 Bd2",
                "white B->N (Xe2 Nd2): no pair anywhere", "Xe2 Nd2",
                "black N->B (Xf6 bd7): black has the pair", "Xf6 bd7",
                "black B->N (Xe7 nd7)", "Xe7 nd7");
            group("pair, middlegame open centre", MG6, "Xf4 Xf5 Xc3 Xd4 Xe3 Xc6 Xd5 Xe6",
                "white N->B (Xf3 Bd2)", "Xf3 Bd2",
                "white B->N (Xe2 Nd2)", "Xe2 Nd2");
            group("pair, rook endgame + minors", ENDR, "Nc3 Be2 nc6 be7",
                "white N->B (Xc3 Bd2)", "Xc3 Bd2",
                "white B->N (Xe2 Nd2)", "Xe2 Nd2");
            group("pair, minor endgame", ENDN, "Be2 be7",
                "white N->B (Xc3 Bd2)", "Xc3 Bd2",
                "white B->N (Xe2 Nd2)", "Xe2 Nd2");

            System.out.println("\n#### Rooks on files (rook endgame; files c,d,e have no pawns)");
            group("open file", ENDR, "",
                "Ra1 (behind own pawn) -> Rc1 (open file)", "a1-c1",
                "-> Re1 (open file)", "a1-e1",
                "-> Rd1 (open file)", "a1-d1",
                "-> Rc5 (open file, 5th)", "a1-c5",
                "-> Rc6 (6th)", "a1-c6",
                "-> Rc7 (7th, attacks b7)", "a1-c7");
            group("semi-open vs closed (white d3, black e6 added)", ENDR, "Pd3 pe6",
                "Rd1 (behind own d3: closed)", "a1-d1",
                "Re1 (faces e6 only: semi-open)", "a1-e1",
                "Rc1 (open)", "a1-c1");
            group("closed file both pawns (white e3, black e6 added)", ENDR, "Pe3 pe6",
                "Re1 (closed, both pawns)", "a1-e1",
                "Rd1 (open)", "a1-d1");
            group("middlegame open c-file (c-pawns removed), queens on", MG, "Xc3 Xc6",
                "Rf1 -> Rc1 (open)", "f1-c1",
                "Rf1 -> Re1 (behind own e3: closed)", "f1-e1",
                "Ra1 -> Rc1 (open), Rf1 stays", "a1-c1",
                "Ra1 -> Rb1 (behind own b2: closed)", "a1-b1");
            group("middlegame open c-file (c-pawns removed), queens off", MG6, "Xc3 Xc6",
                "Rf1 -> Rc1 (open)", "f1-c1",
                "Rf1 -> Rd1 (behind own d4: closed)", "f1-d1",
                "Rf1 -> Re1 (behind own e3: closed)", "f1-e1",
                "Ra1 -> Rc1 (open), Rf1 stays", "a1-c1",
                "Ra1 -> Rd1 (closed)", "a1-d1",
                "both rooks: Ra1-c1 and Rf1-d1", "a1-c1 f1-d1");
            group("middlegame semi-open c-file (only white c-pawn removed), queens off", MG6, "Xc3",
                "Rf1 -> Rc1 (semi-open)", "f1-c1",
                "Rf1 -> Rd1 (closed)", "f1-d1",
                "Rf1 -> Re1 (closed)", "f1-e1");

            System.out.println("\n#### Passed pawns (white d-pawn is passed; c-pawn is not, black b7 is adjacent)");
            String[] passers = {"d-passer on d2", "Pd2", "d3", "Pd3", "d4", "Pd4", "d5", "Pd5", "d6", "Pd6", "d7", "Pd7",
                "non-passed c-pawn on c2", "Pc2", "c3", "Pc3", "c4", "Pc4", "c5", "Pc5",
                "protected passer d5 + e4", "Pd5 Pe4", "passer d5 + e3 (not protecting)", "Pd5 Pe3",
                "passer d6 + e5 (protected)", "Pd6 Pe5", "passer d6 + e3", "Pd6 Pe3",
                "two connected passers d5 e5", "Pd5 Pe5", "passer d5 + c-pawn c2", "Pd5 Pc2"};
            group("passed pawn by rank, rook endgame", ENDR, "", passers);
            group("passed pawn by rank, pawn endgame", ENDP, "", passers);
            group("passed pawn by rank, middlegame (Q, 2R, B, N each)", MGP, "", passers);
            group("passed pawn by rank, knight endgame (knights on h3/h6)", "6k1/pp3ppp/7n/8/8/7N/PP3PPP/6K1 w - - 0 1", "", passers);
            group("passer vs king placement, pawn endgame", ENDP, "Pd5",
                "black king g8 -> d7 (blockades)", "g8-d7",
                "black king g8 -> e7", "g8-e7",
                "black king g8 -> f8", "g8-f8",
                "white king g1 -> d4 (behind passer)", "g1-d4",
                "white king g1 -> e5 (in front)", "g1-e5",
                "white king g1 -> c6 (in front, far)", "g1-c6",
                "both: black Kd7, white Kd4", "g8-d7 g1-d4",
                "both: black Kd7, white Ke5", "g8-d7 g1-e5");
            group("passer vs king placement, rook endgame", ENDR, "Pd5",
                "black king g8 -> d7", "g8-d7",
                "black king g8 -> e7", "g8-e7",
                "white king g1 -> d4", "g1-d4",
                "both: black Kd7, white Kd4", "g8-d7 g1-d4");

            System.out.println("\n#### Pawn structure (removing a pawn; compare which one)");
            group("isolated pawns, rook endgame, queenside a2 b2 c2 vs a7 b7 c7", ENDR, "Pc2 pc7",
                "remove b2 (a2 and c2 become isolated)", "Xb2",
                "remove a2 (b2-c2 stay connected)", "Xa2",
                "remove c2 (a2-b2 stay connected)", "Xc2",
                "remove g2 (f2 and h2 isolated)", "Xg2",
                "remove f2 (g2-h2 connected)", "Xf2",
                "remove h2 (f2-g2 connected)", "Xh2",
                "doubled: c2-b3 (a2 b2 b3)", "c2-b3",
                "advance: c2-c3", "c2-c3",
                "doubled+isolated: a2-b3 and c2 removed => (b2 b3), and black a7 removed", "a2-b3 Xc2 Xa7",
                "reference: c2 removed and black a7 removed", "Xc2 Xa7",
                "chain: b2-b3 (a2 protects b3, c2 protects b3)", "b2-b3",
                "backward: b2-b4 c2-c3 with black b7-b5 (c3 backward, c4 attacked by b5)", "b2-b4 c2-c3 b7-b5",
                "reference: b2-b4 c2-c3 with black b7-b6", "b2-b4 c2-c3 b7-b6");
            group("isolated pawns, middlegame (Q, 2R, B, N)", MGP, "Pc2 pc7",
                "remove b2 (a2 and c2 isolated)", "Xb2",
                "remove a2", "Xa2",
                "remove c2", "Xc2",
                "doubled: c2-b3", "c2-b3",
                "advance: c2-c3", "c2-c3",
                "doubled+isolated: a2-b3 Xc2 and black Xa7", "a2-b3 Xc2 Xa7",
                "reference: Xc2 Xa7", "Xc2 Xa7");

            System.out.println("\n#### King shelter and king placement");
            // knights and the f4/f5 bishops removed so the f-pawn can move; rooks a1/f1, bishops e2/e7 remain
            String[] shelter = {"g2-g3", "g2-g3", "h2-h3", "h2-h3", "f2-f3", "f2-f3", "g2-g4", "g2-g4", "h2-h4", "h2-h4", "f2-f4", "f2-f4",
                "g2-g3 and h2-h3", "g2-g3 h2-h3", "g2-g3 and f2-f4", "g2-g3 f2-f4",
                "remove h2", "Xh2", "remove g2", "Xg2", "remove f2", "Xf2", "remove a2 (reference)", "Xa2", "remove b2 (reference)", "Xb2",
                "remove h2 and black h7 (symmetric, open h-file)", "Xh2 Xh7", "remove g2 and black g7", "Xg2 Xg7",
                "fianchetto: g2-g3, Be2-g2", "g2-g3 e2-g2", "king to h1", "g1-h1",
                "uncastled: Kg1-e1, Rf1-h1", "g1-e1 f1-h1", "king f1 rook h1", "f1-h1 g1-f1", "Rf1-e1 then Kg1-f1 (king on f1, rook e1)", "f1-e1 g1-f1"};
            group("shelter, middlegame queens on (28 pieces)", MG, "Xf3 Xf6 Xf4 Xf5", shelter);
            group("shelter, middlegame queens off (24 pieces)", MG6, "Xf3 Xf6 Xf4 Xf5", shelter);
            group("shelter, rook endgame", ENDR, "", "g2-g3", "g2-g3", "h2-h3", "h2-h3", "f2-f3", "f2-f3", "g2-g4", "g2-g4", "h2-h4", "h2-h4", "remove h2", "Xh2", "remove g2", "Xg2", "remove f2", "Xf2", "remove a2", "Xa2", "remove b2", "Xb2");
            group("king centralisation, pawn endgame", ENDP, "", "Kg1-f1", "g1-f1", "Kg1-e2", "g1-e2", "Ke2 & Ke7 both", "g1-e2 g8-e7", "Kg1-e3", "g1-e3", "Kg1-d4", "g1-d4", "Kg1-e4", "g1-e4", "Kg1-d5", "g1-d5", "Kg1-c6 (attacks b7)", "g1-c6");
            group("king centralisation, rook endgame", ENDR, "", "Kg1-e2", "g1-e2", "Kg1-e3", "g1-e3", "Kg1-d4", "g1-d4", "Kg1-e4", "g1-e4");
            group("king centralisation, knight endgame", ENDN, "", "Kg1-e2", "g1-e2", "Kg1-e3", "g1-e3", "Kg1-e4", "g1-e4", "Kg1-d3", "g1-d3");
            group("king activity, queens off middlegame (28 pieces)", MG6, "", "Kg1-h1", "g1-h1", "Kg1-e1 (Rf1 stays)", "g1-e1", "Rf1-d1 then Kg1-f1", "f1-d1 g1-f1", "Rf1-d1, Kg1-e1", "f1-d1 g1-e1");

            System.out.println("\n#### Bad bishop (same-coloured bishops, centre pawns on the bishop's colour or not)");
            group("bad bishop", ENDB_SAME, "",
                "white pawns d3 e4 (light: block Be2), black d6 e5 (dark: Bd7 free)", "Pd3 Pe4 pd6 pe5",
                "white pawns d4 e3 (dark: Be2 free), black d5 e6 (light: block Bd7)", "Pd4 Pe3 pd5 pe6",
                "white d3 e4, black d5 e6 (both bad)", "Pd3 Pe4 pd5 pe6",
                "white d4 e3, black d6 e5 (both good)", "Pd4 Pe3 pd6 pe5",
                "white pawns c4 d3 e4 f3 (four on light), black c6 d6 e5 f6 (dark)", "Pc4 Pd3 Pe4 Pf3 pc6 pd6 pe5 pf6",
                "white pawns c3 d4 e3 f4 (four on dark), black c5 d5 e6 f5 (light)", "Pc3 Pd4 Pe3 Pf4 pc5 pd5 pe6 pf5");
            group("bad bishop with rooks", ENDR, "Be2 bd7",
                "white d3 e4 (block Be2), black d6 e5", "Pd3 Pe4 pd6 pe5",
                "white d4 e3, black d5 e6 (block Bd7)", "Pd4 Pe3 pd5 pe6");

            System.out.println("\n#### Bishop mobility / blocked bishop (bishop endgame, same colours)");
            group("white Be2 (light) with pawns moved onto/off its diagonals", ENDB_SAME, "",
                "f2-f3 (light square, on the f3-h5 diagonal: blocks 3 squares)", "f2-f3",
                "g2-g3 (dark square: does not block)", "g2-g3",
                "h2-h3 (light, off the diagonal)", "h2-h3",
                "f2-f3 and black f7-f6 (symmetric structure, black Bd7 unaffected)", "f2-f3 f7-f6",
                "black f7-f6 only", "f7-f6",
                "black e-pawn e6 added and white e3 added: symmetrical", "Pe3 pe6",
                "Be2-d3 (centre, 10 squares)", "e2-d3",
                "Be2-c4", "e2-c4",
                "Be2-f1 (corner-ish, 5 squares)", "e2-f1",
                "Be2-h5", "e2-h5");
            group("piece attacked by a pawn, middlegame", MG, "",
                "black e6-e5 attacks Bf4 (defended), white to move", "e6-e5",
                "black e6-e5 attacks Bf4, black to move", "e6-e5 flip",
                "black e6-e5 with Bf4 already on g3 (pawn advanced, no threat), wtm", "f4-g3 e6-e5",
                "white Bf4-g3 only", "f4-g3");

            System.out.println("\n#### Knight outpost, middlegame (MGP + e-pawns e4/e5)");
            group("outpost, middlegame", MGP, "Pe4 pe5",
                "Nf3-d5 (outpost supported by e4; attacks Be7/Nf6, both defended)", "f3-d5",
                "Nf3-d5 with e4-e3 (unsupported)", "f3-d5 e4-e3",
                "Nf3-h4 (rim)", "f3-h4",
                "Nf3-d2 (retreat)", "f3-d2",
                "Nf3-c4 (advanced, unsupported)", "f3-c4",
                "black mirror: Nf6-d4 (outpost supported by e5)", "f6-d4",
                "both knights to outposts", "f3-d5 f6-d4");

            System.out.println("\n#### Knight outposts and threats (knight endgame with e-pawns)");
            group("outpost, supported by e4 (black e5)", ENDN, "Pe4 pe5",
                "Nc3-d5 (outpost, supported by e4, cannot be attacked by pawns)", "c3-d5",
                "Nc3-b5 (advanced, unsupported, safe from pawns)", "c3-b5",
                "Nc3-a4 (rim)", "c3-a4",
                "Nc3-e2 (retreat)", "c3-e2",
                "Nc3-d1", "c3-d1",
                "Nc3-b1", "c3-b1",
                "Nc3-f5? attacked by nothing (g7? no: g6 attacks f5) -> Nc3-f5", "c3-f5",
                "Nc3-d5 and black Nc6-d4 (mirror)", "c3-d5 c6-d4");
            group("knight attacked by a pawn (white e3, black e6)", ENDN, "Pe3 pe6",
                "Nc3-d5 (attacked by e6), white to move", "c3-d5",
                "Nc3-d5 (attacked by e6), black to move", "c3-d5 flip",
                "Nc3-b5 (not attacked), white to move", "c3-b5",
                "Nc3-b5, black to move", "c3-b5 flip",
                "Nc3-d5 with black e6-e5 instead (outpost)", "c3-d5 e6-e5");
            group("hanging piece and forks (rook endgame + knights)", ENDR, "Nc3 nc6",
                "Nc3-e4, nothing attacks it", "c3-e4",
                "Nc3-e4 and black Ra8-e8 attacks it, white to move", "c3-e4 a8-e8",
                "Nc3-e4 attacked by Re8, black to move", "c3-e4 a8-e8 flip",
                "Nc3-c7 forks Ra8 (and e8), white to move", "c3-c7",
                "Nc3-c7 forks Ra8, black to move", "c3-c7 flip",
                "Nc3-b5 attacks a7 (defended by Ra8)", "c3-b5",
                "Ra1-e1 and black Nc6-e5 (knight attacked by rook, defended by nothing), wtm", "a1-e1 c6-e5",
                "same, btm", "a1-e1 c6-e5 flip");

            System.out.println("\n#### Material imbalances (middlegame, symmetric base)");
            group("imbalances, middlegame queens on", MG, "",
                "R vs B  (Xa1 Xf5)", "Xa1 Xf5",
                "R vs N  (Xa1 Xf6)", "Xa1 Xf6",
                "R vs B+P (Xa1 Xf5 Xa7)", "Xa1 Xf5 Xa7",
                "R vs B+2P (Xa1 Xf5 Xa7 Xb7)", "Xa1 Xf5 Xa7 Xb7",
                "R vs N+P (Xa1 Xf6 Xa7)", "Xa1 Xf6 Xa7",
                "Q vs 2R (Xd1 Xa8 Xf8)", "Xd1 Xa8 Xf8",
                "Q vs R+B (Xd1 Xa8 Xf5)", "Xd1 Xa8 Xf5",
                "Q vs R+B+P (Xd1 Xa8 Xf5 Xa7)", "Xd1 Xa8 Xf5 Xa7",
                "Q vs R+N+P (Xd1 Xa8 Xf6 Xa7)", "Xd1 Xa8 Xf6 Xa7",
                "B+N vs R (Xd2 Xe2 Xa8)", "Xd2 Xe2 Xa8",
                "B+N vs R+P (Xd2 Xe2 Xa8 Xa7)", "Xd2 Xe2 Xa8 Xa7",
                "B+N vs R+2P (Xd2 Xe2 Xa8 Xa7 Xb7)", "Xd2 Xe2 Xa8 Xa7 Xb7",
                "N vs 3P (Xd2 Xa7 Xb7 Xc6)", "Xd2 Xa7 Xb7 Xc6",
                "B vs 3P (Xf4 Xa7 Xb7 Xc6)", "Xf4 Xa7 Xb7 Xc6",
                "N vs 2P (Xd2 Xa7 Xb7)", "Xd2 Xa7 Xb7",
                "B vs N, black keeps pair (Xe2 Xf6)", "Xe2 Xf6",
                "N vs B, white keeps pair (Xd2 Xf5)", "Xd2 Xf5",
                "pawn up (Xa7)", "Xa7",
                "pawn down (Xa2)", "Xa2",
                "two pawns up (Xa7 Xb7)", "Xa7 Xb7",
                "three pawns up (Xa7 Xb7 Xc6)", "Xa7 Xb7 Xc6");
            group("imbalances, endgame with R+B+N each", ENDR, "Nc3 Be2 nc6 be7",
                "R vs B (Xa1 Xe7)", "Xa1 Xe7",
                "R vs N (Xa1 Xc6)", "Xa1 Xc6",
                "R vs B+P (Xa1 Xe7 Xa7)", "Xa1 Xe7 Xa7",
                "R vs N+P (Xa1 Xc6 Xa7)", "Xa1 Xc6 Xa7",
                "R vs B+2P (Xa1 Xe7 Xa7 Xb7)", "Xa1 Xe7 Xa7 Xb7",
                "B+N vs R (Xc3 Xe2 Xa8)", "Xc3 Xe2 Xa8",
                "B+N vs R+P (Xc3 Xe2 Xa8 Xa7)", "Xc3 Xe2 Xa8 Xa7",
                "N vs 2P (Xc3 Xa7 Xb7)", "Xc3 Xa7 Xb7",
                "N vs 3P (Xc3 Xa7 Xb7 Xh7)", "Xc3 Xa7 Xb7 Xh7",
                "B vs 2P (Xe2 Xa7 Xb7)", "Xe2 Xa7 Xb7",
                "B vs 3P (Xe2 Xa7 Xb7 Xh7)", "Xe2 Xa7 Xb7 Xh7",
                "N vs B: white N+R vs black B+R (Xe2 Xc6)", "Xe2 Xc6",
                "B vs N: white B+R vs black N+R (Xc3 Xe7)", "Xc3 Xe7",
                "pawn up (Xa7)", "Xa7",
                "two pawns up (Xa7 Xb7)", "Xa7 Xb7");

            System.out.println("\n#### Drawishness: a pawn up in different endings");
            group("pawn up by ending type", ENDP, "",
                "pawn ending, Xa7", "Xa7",
                "pawn ending, Xh7", "Xh7",
                "pawn ending, all on one wing (Xa2 Xb2 Xa7 Xb7) then Xh7", "Xa2 Xb2 Xa7 Xb7 Xh7",
                "knight ending (Nc3 nc6) Xa7", "Nc3 nc6 Xa7",
                "same-colour bishops (Be2 bd7) Xa7", "Be2 bd7 Xa7",
                "opposite bishops (Be2 be7) Xa7", "Be2 be7 Xa7",
                "opposite bishops, one wing (Xa2 Xb2 Xa7 Xb7) Xh7", "Be2 be7 Xa2 Xb2 Xa7 Xb7 Xh7",
                "rook ending (Ra1 ra8) Xa7", "Ra1 ra8 Xa7",
                "rook ending, one wing, Xh7", "Ra1 ra8 Xa2 Xb2 Xa7 Xb7 Xh7",
                "queen ending (Qb1 qb8) Xa7", "Qb1 qb8 Xa7",
                "R+N each, Xa7", "Ra1 ra8 Nc3 nc6 Xa7",
                "R+B opposite each, Xa7", "Ra1 ra8 Be2 be7 Xa7",
                "R+B same each, Xa7", "Ra1 ra8 Be2 bd7 Xa7");
            group("pawn up in the opening/middlegame", MG, "", "Xa7", "Xa7", "Xh7 (weakens black king)", "Xh7", "Xc6", "Xc6", "Xd5 (centre)", "Xd5");
            group("pawn up, queens off middlegame", MG6, "", "Xa7", "Xa7", "Xc6", "Xc6", "Xd5", "Xd5");
        }
    }
}
