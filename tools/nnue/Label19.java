import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Labels EPD records with Stockfish 19's evaluation by asking Stockfish itself: the executable is started once, each
 * position is set up and its `eval` command asked for, and the NNUE value it prints in its internal units is turned
 * into centipawns and an expected score with the win rate model of the same version (uci.cpp, win_rate_params).
 *
 * Stockfish 19's network, SFNNv16, has threat and pawn-pair features and a new layer stack that Nnue.java does not
 * reproduce; rather than follow every architecture, this asks the engine, which is slower but right by construction.
 * The output is what Nnue.java's `label` wrote: `ce` in centipawns from white's side, `c8` the expected score for white.
 *
 * One position is asked at a time and its answer read before the next: an eval prints a whole table, and many asked
 * ahead fill the pipe until both sides wait on each other.
 *
 * The win rate model's numbers are Stockfish's, copyright the Stockfish developers, GPL version 3 as Holt is.
 *
 * Usage: java tools/nnue/Label19.java stockfish.exe quiet.epd > quiet-sf19.epd
 */
public class Label19 {
    // Stockfish 19's win rate model: a and b as polynomials in the material, uci.cpp.
    static final double[] AS = {-142.72052667, 372.35176398, -340.71073572, 415.23490212};
    static final double[] BS = {5.93832785, 15.61267078, -30.57816876, 69.63866711};

    static double poly(double[] c, double m) { return ((c[0] * m + c[1]) * m + c[2]) * m + c[3]; }

    static int material(String board) {
        int m = 0;
        for (char c : board.toCharArray()) {
            switch (Character.toLowerCase(c)) {
                case 'p' -> m += 1;
                case 'n', 'b' -> m += 3;
                case 'r' -> m += 5;
                case 'q' -> m += 9;
                default -> {}
            }
        }
        return m;
    }

    /** Stockfish's to_cp: the internal value over the first parameter, in hundredths. */
    static int cp(int v, int material) {
        double m = Math.max(17, Math.min(78, material)) / 58.0;
        return (int) Math.round(100.0 * v / poly(AS, m));
    }

    /** The wins and half the draws, from Stockfish's win_rate_model applied to the value and its negation. */
    static double expected(int v, int material) {
        double m = Math.max(17, Math.min(78, material)) / 58.0;
        double a = poly(AS, m), b = poly(BS, m);
        double win = 1 / (1 + Math.exp((a - v) / b)), loss = 1 / (1 + Math.exp((a + v) / b));
        return 0.5 + (win - loss) / 2;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("usage: Label19 <stockfish executable> <epd>");
        Process engine = new ProcessBuilder(args[0]).redirectErrorStream(true).start();
        try (BufferedWriter in = new BufferedWriter(new OutputStreamWriter(engine.getOutputStream()));
             BufferedReader out = new BufferedReader(new InputStreamReader(engine.getInputStream()))) {
            in.write("uci\n"); in.flush();
            for (String l; (l = out.readLine()) != null && !l.equals("uciok");) {}
            in.write("isready\n"); in.flush();
            for (String l; (l = out.readLine()) != null && !l.equals("readyok");) {}

            int skipped = 0;

            for (String line : Files.readAllLines(Paths.get(args[1]))) {
                String record = line.trim();
                String[] f = record.split("\s+");
                if (f.length < 4 || !f[0].contains("/")) continue;

                in.write("position fen " + f[0] + " " + f[1] + " " + f[2] + " " + f[3] + "\neval\n");
                in.flush();

                Integer v = null;
                for (String l; (l = out.readLine()) != null;) {
                    // "NNUE evaluation          <v> (side to move, internal units)"
                    if (l.startsWith("NNUE evaluation") && l.contains("internal units")) {
                        v = Integer.parseInt(l.substring("NNUE evaluation".length()).trim().split("\s+")[0]);
                    }
                    if (l.startsWith("Final evaluation")) break;
                }
                // A side in check has no evaluation: Stockfish prints "Final evaluation: none (in check)".
                if (v == null) {
                    skipped++;
                    continue;
                }
                if (f[1].equals("b")) v = -v;

                int material = material(f[0]);
                System.out.println(record + " ce " + cp(v, material) + "; c8 \"" + String.format(Locale.ROOT, "%.4f", expected(v, material)) + "\";");
            }
            if (skipped > 0) System.err.println(skipped + " record(s) with the side to move in check were left out");
            in.write("quit\n"); in.flush();
        } finally {
            engine.destroy();
        }
    }
}
