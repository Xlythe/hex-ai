package com.hex.ai;

import com.hex.core.AI;
import com.hex.core.Game;
import com.hex.core.GameAction;
import com.hex.core.Point;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.PriorityQueue;
import java.util.Random;

/** A bounded Monte Carlo tree search bot with connection-path move ordering. */
public final class TreeGameAI extends AI {
    private static final long serialVersionUID = 1L;
    private static final int[] DX = {-1, 1, 0, 0, -1, 1};
    private static final int[] DY = {0, 0, -1, 1, 1, -1};
    private static final int INF = 100000;
    private final int simulations;

    public TreeGameAI(int team, int simulations) {
        super(team);
        if (team != 1 && team != 2) throw new IllegalArgumentException("Invalid team");
        if (simulations < 1) throw new IllegalArgumentException("Simulation count must be positive");
        this.simulations = simulations;
    }

    @Override
    public String getAIType() {
        return "Tree";
    }

    @Override
    public Serializable getSaveState() {
        return null;
    }

    @Override
    public void setSaveState(Serializable state) {
        // The search reconstructs its position from the game on every turn.
    }

    @Override
    public void win() {}

    @Override
    public void lose(Game game) {}

    @Override
    public void getPlayerTurn(Game game) {
        super.getPlayerTurn(game);
        int size = game.gameOptions.gridSize;
        byte[] board = new byte[size * size];
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) board[x * size + y] = game.gamePieces[x][y].getTeam();
        }
        boolean canSwap = game.gameOptions.swap && game.getMoveNumber() == 2 && team == 2;
        int move = choose(board, size, team, canSwap, simulations, System.nanoTime(), this);
        if (move < 0 || getSkipMove()) return;
        Point point;
        if (move == board.length) {
            int opening = openingStone(board);
            point = new Point(opening / size, opening % size);
        } else {
            point = new Point(move / size, move % size);
        }
        GameAction.makeMove(this, point, game);
    }

    /** Returns a cell index, or size*size for the pie-rule swap. */
    public static int choose(byte[] position, int size, int player, boolean canSwap,
                             int simulations, long seed) {
        return choose(position, size, player, canSwap, simulations, seed, null);
    }

    private static int choose(byte[] position, int size, int player, boolean canSwap,
                              int simulations, long seed, TreeGameAI owner) {
        if (size < 2 || size > 19 || position.length != size * size || (player != 1 && player != 2)
                || simulations < 1) throw new IllegalArgumentException("Invalid search position");
        byte[] board = position.clone();
        int empty = 0;
        for (byte value : board) {
            if (value == 0) empty++;
            else if (value != 1 && value != 2) throw new IllegalArgumentException("Invalid stone");
        }
        if (empty == 0) return -1;
        if (empty == board.length) return (size / 2) * size + size / 2;
        if (canSwap && (player != 2 || empty != board.length - 1)) {
            throw new IllegalArgumentException("Swap is only legal after the opening move");
        }

        int win = WinningMoves.choose(board, size, player, canSwap);
        if (win >= 0) return win;

        double[] priority = priorities(board, size, player);
        int[] order = orderedMoves(priority);
        Node root = new Node(null, -1, 3 - player);
        // The swap is searched as its own root move, before ordinary placements.
        root.nextMove = canSwap ? -1 : 0;
        Random random = new Random(seed);
        byte[] state = new byte[board.length];
        int[] remaining = new int[board.length];
        int[] slots = new int[board.length];
        int[][] neighbors = neighborRings(size);
        for (int sample = 0; sample < simulations; sample++) {
            if (owner != null && (sample & 31) == 0 && owner.getSkipMove()) break;
            System.arraycopy(board, 0, state, 0, board.length);
            Node node = root;
            int turn = player;
            while (true) {
                int capacity = 2 + (int) Math.sqrt(node.visits);
                if (node.children.size() < capacity) {
                    while (node.nextMove >= 0 && node.nextMove < order.length && state[order[node.nextMove]] != 0) {
                        node.nextMove++;
                    }
                }
                if (node.nextMove < order.length && node.children.size() < capacity) {
                    int move = node.nextMove == -1 ? board.length : order[node.nextMove];
                    node.nextMove++;
                    apply(state, size, move, turn);
                    Node child = new Node(node, move, turn);
                    node.children.add(child);
                    node = child;
                    turn = 3 - turn;
                    break;
                }
                if (node.children.isEmpty()) break;
                node = select(node, random);
                apply(state, size, node.move, turn);
                turn = 3 - turn;
            }
            int winner = rollout(state, size, turn, node.move, remaining, slots, neighbors, random);
            for (Node path = node; path != null; path = path.parent) {
                path.visits++;
                if (path.justMoved == winner) path.wins++;
                // Every legal child cell belongs to at most one player in a playout.
                // Use only direct results at a swap-eligible root: ownership can change.
                if (path == root && canSwap) continue;
                for (Node child : path.children) {
                    if (state[child.move] == child.justMoved) {
                        child.amafVisits++;
                        if (child.justMoved == winner) child.amafWins++;
                    }
                }
            }
        }
        Node best = null;
        for (Node child : root.children) {
            if (best == null || child.visits > best.visits
                    || child.visits == best.visits && child.wins > best.wins) best = child;
        }
        return best == null ? -1 : best.move;
    }

    private static Node select(Node node, Random random) {
        Node best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        double logVisits = Math.log(node.visits + 1.0);
        for (Node child : node.children) {
            double direct = (double) child.wins / child.visits;
            // RAVE shares information about cells played later in the same simulation.
            // Direct evidence takes over as the child receives more visits.
            double beta = child.amafVisits / (child.amafVisits + child.visits
                    + child.amafVisits * (child.visits / 300.0));
            double shared = child.amafVisits == 0 ? direct : (double) child.amafWins / child.amafVisits;
            double score = direct + beta * (shared - direct)
                    + 0.45 * Math.sqrt(logVisits / child.visits) + random.nextDouble() * 1e-9;
            if (score > bestScore) {
                best = child;
                bestScore = score;
            }
        }
        return best;
    }

    static int[][] neighborRings(int size) {
        int[][] rings = new int[size * size][6];
        int[] dx = {1, 1, 0, -1, -1, 0};
        int[] dy = {0, -1, -1, 0, 1, 1};
        for (int cell = 0; cell < rings.length; cell++) {
            for (int i = 0; i < 6; i++) {
                int x = cell / size + dx[i], y = cell % size + dy[i];
                rings[cell][i] = x >= 0 && y >= 0 && x < size && y < size ? x * size + y : -1;
            }
        }
        return rings;
    }

    // If the last placement attacks a bridge, its two endpoints flank the
    // remaining connector in the six-cell ring around the attack.
    static int bridgeReply(byte[] board, int turn, int[] ring) {
        for (int dir = 0; dir < 6; dir++) {
            int gap = ring[dir];
            if (gap < 0 || board[gap] != 0) continue;
            int a = ring[(dir + 5) % 6], b = ring[(dir + 1) % 6];
            if (a >= 0 && b >= 0 && board[a] == turn && board[b] == turn) return gap;
        }
        return -1;
    }

    private static int rollout(byte[] board, int size, int turn, int previous,
                               int[] remaining, int[] slots, int[][] rings, Random random) {
        int count = 0;
        for (int i = 0; i < board.length; i++) {
            if (board[i] == 0) {
                slots[i] = count;
                remaining[count++] = i;
            }
        }
        while (count > 0) {
            int reply = previous >= 0 && previous < board.length ? bridgeReply(board, turn, rings[previous]) : -1;
            int selected = reply >= 0 ? slots[reply] : random.nextInt(count);
            previous = remaining[selected];
            board[previous] = (byte) turn;
            int last = remaining[--count];
            slots[last] = selected;
            remaining[selected] = last;
            turn = 3 - turn;
        }
        return connected(board, size, 1) ? 1 : 2;
    }

    static boolean connected(byte[] board, int size, int player) {
        boolean[] seen = new boolean[board.length];
        int[] queue = new int[board.length];
        int head = 0, tail = 0;
        for (int i = 0; i < size; i++) {
            int cell = player == 1 ? i : i * size;
            if (board[cell] == player) { queue[tail++] = cell; seen[cell] = true; }
        }
        while (head < tail) {
            int cell = queue[head++], x = cell / size, y = cell % size;
            if (player == 1 ? x == size - 1 : y == size - 1) return true;
            for (int dir = 0; dir < 6; dir++) {
                int nx = x + DX[dir], ny = y + DY[dir];
                if (nx < 0 || ny < 0 || nx >= size || ny >= size) continue;
                int next = nx * size + ny;
                if (!seen[next] && board[next] == player) {
                    seen[next] = true;
                    queue[tail++] = next;
                }
            }
        }
        return false;
    }

    private static void apply(byte[] board, int size, int move, int player) {
        if (move == board.length) {
            int opening = openingStone(board);
            board[opening] = 0;
            board[(opening % size) * size + opening / size] = 2;
        } else {
            board[move] = (byte) player;
        }
    }

    private static int openingStone(byte[] board) {
        for (int i = 0; i < board.length; i++) if (board[i] == 1) return i;
        throw new IllegalArgumentException("No opening stone to swap");
    }

    // The root priorities are fixed for the entire search. Rank once, including
    // the opening cell, which can become legal again after an off-diagonal swap.
    private static int[] orderedMoves(double[] priority) {
        Integer[] ranked = new Integer[priority.length];
        for (int i = 0; i < ranked.length; i++) ranked[i] = i;
        Arrays.sort(ranked, (a, b) -> Double.compare(priority[b], priority[a]));
        int[] moves = new int[ranked.length];
        for (int i = 0; i < ranked.length; i++) moves[i] = ranked[i];
        return moves;
    }

    private static double[] priorities(byte[] board, int size, int player) {
        PathDistances own = distances(board, size, player);
        PathDistances rival = distances(board, size, 3 - player);
        double[] result = new double[board.length];
        for (int i = 0; i < board.length; i++) {
            if (board[i] != 0) continue;
            int x = i / size, y = i % size;
            int ownSlack = own.start[i] + own.end[i] - 1 - own.best;
            int rivalSlack = rival.start[i] + rival.end[i] - 1 - rival.best;
            double center = 1.0 - (Math.abs(x - (size - 1) / 2.0)
                    + Math.abs(y - (size - 1) / 2.0)) / size;
            result[i] = 1.0 + Math.max(0, 5 - ownSlack) * 1.5
                    + Math.max(0, 5 - rivalSlack) + center;
        }
        return result;
    }

    static PathDistances distances(byte[] board, int size, int player) {
        int[] start = dijkstra(board, size, player, false);
        int[] end = dijkstra(board, size, player, true);
        int best = INF;
        for (int i = 0; i < size; i++) {
            int cell = player == 1 ? (size - 1) * size + i : i * size + size - 1;
            best = Math.min(best, start[cell]);
        }
        return new PathDistances(start, end, best);
    }

    private static int[] dijkstra(byte[] board, int size, int player, boolean reverse) {
        int[] distance = new int[board.length];
        Arrays.fill(distance, INF);
        PriorityQueue<int[]> queue = new PriorityQueue<>(11, (a, b) -> a[0] - b[0]);
        for (int i = 0; i < size; i++) {
            int cell = player == 1 ? (reverse ? (size - 1) * size + i : i)
                    : (reverse ? i * size + size - 1 : i * size);
            int cost = board[cell] == player ? 0 : board[cell] == 0 ? 1 : INF;
            if (cost < INF) { distance[cell] = cost; queue.add(new int[] {cost, cell}); }
        }
        while (!queue.isEmpty()) {
            int[] current = queue.remove();
            int cell = current[1];
            if (current[0] != distance[cell]) continue;
            int x = cell / size, y = cell % size;
            for (int dir = 0; dir < 6; dir++) {
                int nx = x + DX[dir], ny = y + DY[dir];
                if (nx < 0 || ny < 0 || nx >= size || ny >= size) continue;
                int next = nx * size + ny;
                int cost = board[next] == player ? 0 : board[next] == 0 ? 1 : INF;
                if (current[0] + cost < distance[next]) {
                    distance[next] = current[0] + cost;
                    queue.add(new int[] {distance[next], next});
                }
            }
        }
        return distance;
    }

    private static final class Node {
        final Node parent;
        final int move;
        final int justMoved;
        final ArrayList<Node> children = new ArrayList<>();
        int nextMove;
        int visits;
        int wins;
        int amafVisits;
        int amafWins;

        Node(Node parent, int move, int justMoved) {
            this.parent = parent;
            this.move = move;
            this.justMoved = justMoved;
        }
    }

    static final class PathDistances {
        final int[] start;
        final int[] end;
        final int best;

        PathDistances(int[] start, int[] end, int best) {
            this.start = start;
            this.end = end;
            this.best = best;
        }
    }
}
