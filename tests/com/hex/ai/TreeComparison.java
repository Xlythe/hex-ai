package com.hex.ai;

import java.io.File;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.Random;

/** Compare the current search with a previous hex-ai.jar in a separate class loader. */
public final class TreeComparison {
    public static void main(String[] args) throws Exception {
        if (args.length < 5 || args.length > 6) throw new IllegalArgumentException(
                "Arguments: previous.jar boardSize simulations openingPairs seed [baselineSimulations]");
        int size = Integer.parseInt(args[1]);
        int simulations = Integer.parseInt(args[2]);
        int pairs = Integer.parseInt(args[3]);
        long seed = Long.parseLong(args[4]);
        int baselineBudget = args.length == 6 ? Integer.parseInt(args[5]) : simulations;

        String[] classpath = System.getProperty("java.class.path").split(File.pathSeparator);
        URL[] urls = new URL[classpath.length + 1];
        urls[0] = new File(args[0]).toURI().toURL();
        for (int i = 0; i < classpath.length; i++) urls[i + 1] = new File(classpath[i]).toURI().toURL();
        try (URLClassLoader baseline = new URLClassLoader(urls, null)) {
            Class<?> previousTree = baseline.loadClass(TreeGameAI.class.getName());
            if (!urls[0].equals(previousTree.getProtectionDomain().getCodeSource().getLocation())) {
                throw new IllegalArgumentException("The previous JAR must contain TreeGameAI");
            }
            Method previous = previousTree.getMethod("choose",
                    byte[].class, int.class, int.class, boolean.class, int.class, long.class);
            byte[] position = new byte[size * size];
            position[position.length / 2] = 1;
            position[position.length / 2 - 1] = 2;
            position[position.length / 2 + 1] = 1;
            long[][] times = new long[2][11];
            for (int run = -5; run < times[0].length; run++) {
                for (int j = 0; j < 2; j++) {
                    int side = (run + j) & 1;
                    long start = System.nanoTime();
                    move(previous, side == 1, position, size, 2, false, side == 1 ? simulations : baselineBudget, seed + run);
                    if (run >= 0) times[side][run] = System.nanoTime() - start;
                }
            }
            for (long[] samples : times) Arrays.sort(samples);
            System.out.printf("%dx%d, %d baseline / %d current simulations, median previous %.2f ms, current %.2f ms%n",
                    size, size, baselineBudget, simulations, times[0][5] / 1e6, times[1][5] / 1e6);

            if (pairs == 0) return;
            Random openings = new Random(seed);
            int[] wins = new int[3];
            for (int pair = 0; pair < pairs; pair++) {
                int opening = openings.nextInt(position.length);
                long gameSeed = openings.nextLong();
                for (int candidate = 1; candidate <= 2; candidate++) {
                    byte[] board = new byte[size * size];
                    board[opening] = 1;
                    for (int ply = 1; ply <= board.length; ply++) {
                        int player = 1 + (ply & 1);
                        int cell = move(previous, player == candidate, board, size, player,
                                ply == 1, player == candidate ? simulations : baselineBudget, gameSeed + ply);
                        if (ply == 1 && cell == board.length) {
                            board[opening] = 0;
                            cell = (opening % size) * size + opening / size;
                        }
                        if (cell < 0 || cell >= board.length || board[cell] != 0)
                            throw new AssertionError("Illegal move " + cell);
                        board[cell] = (byte) player;
                        if (TreeGameAI.connected(board, size, player)) {
                            if (player == candidate) wins[candidate]++;
                            break;
                        }
                    }
                }
            }
            System.out.printf("Current wins %d/%d (as first %d/%d, as second %d/%d), seed %d%n",
                    wins[1] + wins[2], pairs * 2, wins[1], pairs, wins[2], pairs, seed);
        }
    }

    private static int move(Method previous, boolean current, byte[] board, int size,
                            int player, boolean swap, int simulations, long seed) throws Exception {
        return current ? TreeGameAI.choose(board, size, player, swap, simulations, seed)
                : (Integer) previous.invoke(null, board, size, player, swap, simulations, seed);
    }
}
