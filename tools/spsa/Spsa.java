import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tunes the numbers Holt's search runs on, or those of Bjerk, its port to Rust, by SPSA, simultaneous perturbation
 * stochastic approximation, on the schedule fishtest runs it by.
 *
 * Every number being tuned is moved a step to one side or the other, each by the toss of a coin, and the engine with
 * those values plays a batch of game pairs against the engine with every number moved the same step the opposite way.
 * Whichever side won more, each number is then moved a little towards the value that side had. One batch says next to
 * nothing of any one number, since all of them were moved at once and the games are few; but a number that matters is
 * on the winning side more often than not, and over a thousand batches it drifts to where the engine plays best, while
 * one that does not matter wanders about where it started. The steps and the learning shrink as the run goes on, so
 * that it settles.
 *
 * The run lives in a folder: `spsa.properties` says what to tune and what to play with, `state.properties` is where
 * the run stands after the last batch that was played to its end, and `history.csv` has a line for every batch. A run
 * that is stopped, with Ctrl-C or by putting a file named `stop` in the folder, goes on from its standing when it is
 * started again.
 *
 * The engine is asked for its numbers and their ranges with `tune`, and each side is started with a word for every
 * number being tuned: `-Dholt.tune.<Name>=<value>` for Holt and `tune.<Name>=<value>` for Bjerk. The games are played
 * by fastchess under the conditions Holt's matches are played under. A batch in which a game was lost on time or to a
 * lost connection is played again and not counted, since such a game says nothing of the numbers.
 *
 * Usage: java tools/spsa/Spsa.java <run folder> [simulate | values]
 */
public class Spsa {

    /** A number of the engine's as `tune` lists it: what it is set to, and the range it may be given. */
    record Tunable(String name, int value, int min, int max) {
        double clip(double value) {
            return Math.max(min, Math.min(max, value));
        }

        int range() {
            return max - min;
        }
    }

    /**
     * A number being tuned, with the step it is moved to either side in the last batch of the run, and the rate it
     * learns at there: fishtest's c_end and r_end.
     */
    record Parameter(Tunable tunable, double lastStep, double lastRate) {
        String name() {
            return tunable.name();
        }
    }

    /**
     * How the steps and the learning shrink over a run of [pairs] game pairs, as fishtest has it: the step by the
     * tenth root of the pairs played, nearly, and the learning by a little more than their square root, held back
     * over the first tenth of the run so that the first batches do not throw the numbers about.
     */
    record Schedule(int pairs) {
        static final double LEARNING_DECAY = 0.602;
        static final double STEP_DECAY = 0.101;
        static final double HELD_BACK_SHARE = 0.1;

        /** How far [parameter] is moved to either side once [played] pairs have been played: c at k. */
        double step(Parameter parameter, int played) {
            return parameter.lastStep() * Math.pow(pairs, STEP_DECAY) / Math.pow(played + 1, STEP_DECAY);
        }

        /**
         * How far [parameter] moves, once [played] pairs have been played, for each game the side it was stepped
         * towards won more than it lost: a at k over c at k, which is fishtest's R times c.
         */
        double gain(Parameter parameter, int played) {
            double heldBack = HELD_BACK_SHARE * pairs;
            double lastLearning = parameter.lastRate() * parameter.lastStep() * parameter.lastStep();
            double learning =
                    lastLearning * Math.pow(heldBack + pairs, LEARNING_DECAY)
                            / Math.pow(heldBack + played + 1, LEARNING_DECAY);
            return learning / step(parameter, played);
        }
    }

    /** What a batch came to for the side stepped one way, and how many of its games said nothing of the numbers. */
    record Outcome(int wins, int losses, int draws, int spoilt) {
        int net() {
            return wins - losses;
        }

        int pairs() {
            return (wins + losses + draws) / 2;
        }
    }

    /**
     * The two sides of a batch: every number stepped one way for [plus] and the other way for [minus], with the way
     * each went for [plus] in [signs].
     */
    record Sides(Map<String, Integer> signs, Map<String, Integer> plus, Map<String, Integer> minus) {}

    /** Plays a batch of game pairs between the engine with one set of values and the engine with another. */
    interface Match {
        Outcome play(Map<String, Integer> plus, Map<String, Integer> minus, int pairs, long seed) throws Exception;
    }

    /** What a run plays with and what it tunes, read from `spsa.properties` in its folder. */
    record Settings(Properties properties) {
        static Settings read(Path folder) throws IOException {
            Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(folder.resolve("spsa.properties"))) {
                properties.load(reader);
            }
            return new Settings(properties);
        }

        String text(String key) {
            String value = properties.getProperty(key);
            if (value == null || value.isBlank()) throw new IllegalArgumentException("spsa.properties has no " + key);
            return value.trim();
        }

        String text(String key, String unlessGiven) {
            return properties.getProperty(key, unlessGiven).trim();
        }

        int number(String key, int unlessGiven) {
            return Integer.parseInt(text(key, String.valueOf(unlessGiven)));
        }

        double fraction(String key, double unlessGiven) {
            return Double.parseDouble(text(key, String.valueOf(unlessGiven)));
        }

        /** Whether the engine is a program of its own, which Bjerk is, and not a jar the virtual machine runs. */
        boolean program() {
            boolean program = !text("engine", "").isEmpty();
            if (program && !(text("jar", "") + text("java", "") + text("javaOptions", "")).isEmpty()) {
                throw new IllegalArgumentException("spsa.properties has an engine beside a java, javaOptions or jar");
            }
            return program;
        }

        /** The program that is started: the engine, or the java executable that runs it. */
        String engine() {
            return text(program() ? "engine" : "java");
        }

        /** The word that starts the engine with [value] for the number [name]. */
        String word(String name, int value) {
            return (program() ? "tune." : "-Dholt.tune.") + name + '=' + value;
        }

        /** The words that start the engine with [values] set, after the program itself. */
        List<String> engineArguments(Map<String, Integer> values) {
            List<String> arguments = new ArrayList<>();
            if (!text("javaOptions", "").isEmpty()) arguments.addAll(List.of(text("javaOptions").split("\\s+")));
            values.forEach((name, value) -> arguments.add(word(name, value)));
            if (!program()) arguments.addAll(List.of("-jar", text("jar")));
            return arguments;
        }

        /**
         * The numbers the engine says it can be tuned by, in the order it lists them. It is asked again with every one
         * of them set to what it is, since the ordinary build of Bjerk lists its numbers but refuses to be given any,
         * and fastchess would only say that the engine did not start.
         */
        Map<String, Tunable> tunables() throws IOException, InterruptedException {
            Map<String, Tunable> tunables = tunables(Map.of());
            Map<String, Integer> values = new LinkedHashMap<>();
            tunables.forEach((name, tunable) -> values.put(name, tunable.value()));
            tunables(values);
            return tunables;
        }

        /** The numbers the engine lists when it is started with [values] set. */
        private Map<String, Tunable> tunables(Map<String, Integer> values) throws IOException, InterruptedException {
            List<String> command = new ArrayList<>(List.of(engine()));
            command.addAll(engineArguments(values));
            Process engine = new ProcessBuilder(command).redirectErrorStream(true).start();
            try (Writer toEngine = engine.outputWriter()) {
                toEngine.write("tune\nquit\n");
            } catch (IOException e) {
                // An engine that refused its words is gone before it is asked, and what it said of them is read below.
            }
            String last = "nothing";
            Map<String, Tunable> tunables = new LinkedHashMap<>();
            try (BufferedReader fromEngine = engine.inputReader()) {
                for (String line; (line = fromEngine.readLine()) != null; ) {
                    String[] words = line.trim().split("\\s+");
                    if (words.length == 5 && words[0].equals("tune")) {
                        tunables.put(
                                words[1], new Tunable(words[1], parse(words[2]), parse(words[3]), parse(words[4])));
                    }
                    if (!line.isBlank()) last = line;
                }
            }
            engine.waitFor();
            if (tunables.isEmpty()) {
                throw new IOException(engine() + " did not list its numbers; its last words were: " + last);
            }
            return tunables;
        }

        /**
         * The numbers this run tunes: those `parameters` names, or every one the engine lists where it says `all`.
         * Each is stepped a twentieth of its range in the last batch unless `step.<Name>` says otherwise, and never
         * less than a half, so that the two sides differ once the values are rounded; and learns at fishtest's usual
         * rate unless `rate.<Name>` says otherwise.
         */
        List<Parameter> parameters() throws IOException, InterruptedException {
            Map<String, Tunable> tunables = tunables();
            String named = text("parameters");
            List<String> names =
                    named.equals("all") ? List.copyOf(tunables.keySet()) : List.of(named.split("[,\\s]+"));
            List<Parameter> parameters = new ArrayList<>();
            for (String name : names) {
                Tunable tunable = tunables.get(name);
                if (tunable == null) throw new IllegalArgumentException("the engine has no number named " + name);
                double step = Math.max(tunable.range() * fraction("stepShare", 0.05), 0.5);
                parameters.add(
                        new Parameter(tunable, fraction("step." + name, step), fraction("rate." + name, 0.002)));
            }
            return parameters;
        }

        private static int parse(String word) {
            return Integer.parseInt(word);
        }
    }

    /** Where a run stands: the pairs played and what each number has come to, kept after every batch. */
    static final class Standing {
        private static final String PLAYED = "played";
        private static final String THETA = "theta.";

        int played;
        final Map<String, Double> theta = new LinkedHashMap<>();

        /** The standing kept in [file], or that of a run not yet begun, with every number as the engine has it. */
        static Standing read(Path file, List<Parameter> parameters) throws IOException {
            Standing standing = new Standing();
            Properties kept = new Properties();
            if (Files.exists(file)) {
                try (Reader reader = Files.newBufferedReader(file)) {
                    kept.load(reader);
                }
            }
            standing.played = Integer.parseInt(kept.getProperty(PLAYED, "0"));
            for (Parameter parameter : parameters) {
                String value = kept.getProperty(THETA + parameter.name());
                if (value == null && standing.played > 0) {
                    throw new IllegalStateException(file + " is of a run that did not tune " + parameter.name());
                }
                standing.theta.put(
                        parameter.name(), value == null ? parameter.tunable().value() : Double.parseDouble(value));
            }
            return standing;
        }

        /** Keeps the standing in [file], written beside it first so that a stop halfway leaves the old one whole. */
        void write(Path file) throws IOException {
            List<String> lines = new ArrayList<>(List.of(PLAYED + " = " + played));
            theta.forEach((name, value) -> lines.add(String.format(Locale.ROOT, "%s%s = %.4f", THETA, name, value)));
            Path beside = file.resolveSibling(file.getFileName() + ".new");
            Files.write(beside, lines);
            Files.move(beside, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }

        int rounded(String name) {
            return (int) Math.round(theta.get(name));
        }
    }

    /** Plays the batches with fastchess, under the conditions Holt's matches are played under. */
    record Fastchess(Settings settings, Path folder) implements Match {
        private static final Pattern RESULT =
                Pattern.compile("^Games: (\\d+), Wins: (\\d+), Losses: (\\d+), Draws: (\\d+)");
        private static final Pattern SPOILT = Pattern.compile("loses on time|disconnects|stalls|illegal move");

        /** Where fastchess leaves the batch it last played as it saw it, for looking into one that went wrong. */
        private static final String LAST_BATCH = "last-batch.json";

        @Override
        public Outcome play(Map<String, Integer> plus, Map<String, Integer> minus, int pairs, long seed)
                throws IOException, InterruptedException {
            String engine = "cmd=" + settings.engine();
            String book = settings.text("book");
            String bookFormat = "format=" + book.substring(book.lastIndexOf('.') + 1);
            List<String> command =
                    List.of(
                            settings.text("fastchess"),
                            "-engine", engine, "name=plus", "args=" + String.join(" ", settings.engineArguments(plus)),
                            "-engine", engine, "name=minus",
                                    "args=" + String.join(" ", settings.engineArguments(minus)),
                            "-each", "proto=uci", "tc=" + settings.text("timeControl", "8+0.08"),
                            "option.Hash=" + settings.number("hash", 64), "option.Threads=1",
                            "-openings", "file=" + book, bookFormat, "order=random",
                            "-games", "2", "-repeat", "-rounds", String.valueOf(pairs),
                            "-concurrency", String.valueOf(settings.number("concurrency", 8)),
                            "-draw", "movenumber=40", "movecount=8", "score=10",
                            "-resign", "movecount=4", "score=600", "twosided=true",
                            "-srand", String.valueOf(seed),
                            "-autosaveinterval", "0", "-config", "outname=" + LAST_BATCH);
            Process fastchess =
                    new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).start();
            Outcome outcome = null;
            int spoilt = 0;
            String last = "";
            try (BufferedReader output = new BufferedReader(new InputStreamReader(fastchess.getInputStream()))) {
                for (String line; (line = output.readLine()) != null; ) {
                    Matcher result = RESULT.matcher(line);
                    if (result.find()) {
                        outcome = new Outcome(count(result, 2), count(result, 3), count(result, 4), 0);
                    }
                    if (SPOILT.matcher(line).find()) spoilt++;
                    if (!line.isBlank()) last = line;
                }
            }
            fastchess.waitFor();
            if (outcome == null) throw new IOException("fastchess gave no result; its last words were: " + last);
            return new Outcome(outcome.wins(), outcome.losses(), outcome.draws(), spoilt);
        }

        private static int count(Matcher result, int group) {
            return Integer.parseInt(result.group(group));
        }
    }

    /**
     * Stands in for the games where a run is tried out without playing: every number has a best value a quarter of
     * its range from where it starts, to one side or the other by turns, and a side loses strength by the square of
     * how far each of its numbers is from that. A run should end with each number most of the way to its best value,
     * which is what `simulate` shows. The games are drawn by [lot], which is the match's own and not seeded by the
     * batch as the coins are: two generators begun from one seed fall alike, and the numbers would be pushed one way.
     */
    record Simulated(List<Parameter> parameters, Random lot) implements Match {
        static final double ELO_LOST_ACROSS_THE_RANGE = 160.0;
        static final double DRAWS = 0.5;

        double best(int index) {
            Tunable tunable = parameters.get(index).tunable();
            return tunable.clip(tunable.value() + (index % 2 == 0 ? 0.25 : -0.25) * tunable.range());
        }

        private double elo(Map<String, Integer> values) {
            double elo = 0;
            for (int index = 0; index < parameters.size(); index++) {
                Tunable tunable = parameters.get(index).tunable();
                double off = (values.get(tunable.name()) - best(index)) / tunable.range();
                elo -= ELO_LOST_ACROSS_THE_RANGE * off * off;
            }
            return elo;
        }

        @Override
        public Outcome play(Map<String, Integer> plus, Map<String, Integer> minus, int pairs, long seed) {
            double expected = 1 / (1 + Math.pow(10, (elo(minus) - elo(plus)) / 400));
            double win = Math.max(0, expected - DRAWS / 2);
            int wins = 0, losses = 0, draws = 0;
            for (int game = 0; game < 2 * pairs; game++) {
                double drawn = lot.nextDouble();
                if (drawn < win) wins++;
                else if (drawn < win + DRAWS) draws++;
                else losses++;
            }
            return new Outcome(wins, losses, draws, 0);
        }
    }

    private static final int MOST_SPOILT_BATCHES_RUNNING = 3;

    private final Path folder;
    private final Settings settings;
    private final List<Parameter> parameters;
    private final Schedule schedule;
    private final Path standingFile;
    private final Path historyFile;
    private final Standing standing;

    Spsa(Path folder, String filePrefix) throws IOException, InterruptedException {
        this.folder = folder;
        settings = Settings.read(folder);
        parameters = settings.parameters();
        schedule = new Schedule(settings.number("pairs", 20_000));
        standingFile = folder.resolve(filePrefix + "state.properties");
        historyFile = folder.resolve(filePrefix + "history.csv");
        standing = Standing.read(standingFile, parameters);
    }

    /** Plays batches with [match] until the run's pairs are played or a file named `stop` is found in the folder. */
    void run(Match match) throws Exception {
        int batchPairs = settings.number("batchPairs", 16);
        long seed = settings.number("seed", 1);
        Path stop = folder.resolve("stop");
        int spoiltRunning = 0;

        if (!Files.exists(historyFile)) Files.writeString(historyFile, historyHeader());

        while (standing.played < schedule.pairs() && !Files.deleteIfExists(stop)) {
            long batchSeed = seed * 1_000_003L + standing.played * 7L + spoiltRunning;
            Sides sides = sidesTossedBy(new Random(batchSeed));
            Outcome outcome = match.play(sides.plus(), sides.minus(), batchPairs, batchSeed);

            if (outcome.spoilt() > 0) {
                System.out.printf(
                        "batch not counted: %d of its games were lost on time or to a lost connection%n",
                        outcome.spoilt());
                if (++spoiltRunning == MOST_SPOILT_BATCHES_RUNNING) {
                    throw new IllegalStateException("three batches running were spoilt: is the machine asleep?");
                }
                continue;
            }
            spoiltRunning = 0;

            learnFrom(outcome, sides);
            standing.write(standingFile);
            Files.writeString(historyFile, historyLine(outcome), StandardOpenOption.APPEND);
            System.out.printf(
                    "%d of %d pairs: +%d -%d =%d%n",
                    standing.played, schedule.pairs(), outcome.wins(), outcome.losses(), outcome.draws());
        }
    }

    /** The sides of the next batch: each number a step from where it stands, to the side [coin] falls on. */
    private Sides sidesTossedBy(Random coin) {
        Sides sides = new Sides(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>());
        for (Parameter parameter : parameters) {
            Tunable tunable = parameter.tunable();
            int sign = coin.nextBoolean() ? 1 : -1;
            double theta = standing.theta.get(tunable.name());
            double step = schedule.step(parameter, standing.played);
            sides.signs().put(tunable.name(), sign);
            sides.plus().put(tunable.name(), (int) Math.round(tunable.clip(theta + sign * step)));
            sides.minus().put(tunable.name(), (int) Math.round(tunable.clip(theta - sign * step)));
        }
        return sides;
    }

    /** Moves each number towards the value the side that won more of the batch had, and counts the batch. */
    private void learnFrom(Outcome outcome, Sides sides) {
        for (Parameter parameter : parameters) {
            int sign = sides.signs().get(parameter.name());
            double moved = schedule.gain(parameter, standing.played) * outcome.net() * sign;
            standing.theta.compute(parameter.name(), (name, theta) -> parameter.tunable().clip(theta + moved));
        }
        standing.played += outcome.pairs();
    }

    private String historyHeader() {
        StringBuilder header = new StringBuilder("played,wins,losses,draws");
        parameters.forEach(parameter -> header.append(',').append(parameter.name()));
        return header.append('\n').toString();
    }

    private String historyLine(Outcome outcome) {
        StringBuilder line =
                new StringBuilder(
                        String.format(
                                "%d,%d,%d,%d", standing.played, outcome.wins(), outcome.losses(), outcome.draws()));
        parameters.forEach(
                parameter -> line.append(String.format(Locale.ROOT, ",%.3f", standing.theta.get(parameter.name()))));
        return line.append('\n').toString();
    }

    /** Prints what each number started as and has come to, and the words that start the engine with them. */
    void printValues() {
        System.out.printf("after %d of %d pairs%n", standing.played, schedule.pairs());
        List<String> words = new ArrayList<>();
        for (Parameter parameter : parameters) {
            Tunable tunable = parameter.tunable();
            int now = standing.rounded(tunable.name());
            System.out.printf(
                    Locale.ROOT,
                    "%-28s %7d -> %7d   (%.2f, in %d to %d)%n",
                    tunable.name(),
                    tunable.value(),
                    now,
                    standing.theta.get(tunable.name()),
                    tunable.min(),
                    tunable.max());
            if (now != tunable.value()) words.add(settings.word(tunable.name(), now));
        }
        System.out.println(words.isEmpty() ? "nothing has moved" : String.join(" ", words));
    }

    /** Prints how near a run without games came to the best values it was given to find. */
    void printSimulated(Simulated simulated) {
        double before = 0, after = 0;
        for (int index = 0; index < parameters.size(); index++) {
            Tunable tunable = parameters.get(index).tunable();
            double way = simulated.best(index) - tunable.value();
            double gone = standing.theta.get(tunable.name()) - tunable.value();
            before += Math.abs(way) / tunable.range();
            after += Math.abs(way - gone) / tunable.range();
            System.out.printf(
                    Locale.ROOT,
                    "%-28s %7d -> %9.2f   best %9.2f%n",
                    tunable.name(), tunable.value(), standing.theta.get(tunable.name()), simulated.best(index));
        }
        System.out.printf(
                Locale.ROOT,
                "the numbers began %.3f of their ranges from their best values on average and ended %.3f from them%n",
                before / parameters.size(), after / parameters.size());
    }

    public static void main(String[] arguments) throws Exception {
        if (arguments.length < 1) throw new IllegalArgumentException("usage: Spsa <run folder> [simulate | values]");
        Path folder = Path.of(arguments[0]);
        String command = arguments.length > 1 ? arguments[1] : "run";

        switch (command) {
            case "run" -> {
                Spsa spsa = new Spsa(folder, "");
                spsa.run(new Fastchess(spsa.settings, folder));
                spsa.printValues();
            }
            case "values" -> new Spsa(folder, "").printValues();
            case "simulate" -> {
                Files.deleteIfExists(folder.resolve("simulated-state.properties"));
                Files.deleteIfExists(folder.resolve("simulated-history.csv"));
                Spsa spsa = new Spsa(folder, "simulated-");
                Simulated simulated = new Simulated(spsa.parameters, new Random(0));
                spsa.run(simulated);
                spsa.printSimulated(simulated);
            }
            default -> throw new IllegalArgumentException("no such command: " + command);
        }
    }
}
