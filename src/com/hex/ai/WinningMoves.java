package com.hex.ai;

import com.hex.core.Game;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Prove short wins before letting the difficulty-specific strategy rank moves. */
final class WinningMoves {
    static int choose(Game game, int player) {
        int size = game.gameOptions.gridSize;
        byte[] board = new byte[size * size];
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) board[x * size + y] = game.gamePieces[x][y].getTeam();
        }
        return choose(board, size, player, game.gameOptions.swap && game.getMoveNumber() == 2);
    }

    static int choose(byte[] board, int size, int player, boolean canSwap) {
        int empty = 0, stones = 0;
        for (byte cell : board) {
            if (cell == 0) empty++;
            if (cell == player) stones++;
        }
        if (canSwap || empty == board.length) return -1;
        int win = -1, block = -1;
        for (int cell = 0; cell < board.length; cell++) {
            if (board[cell] != 0) continue;
            if (stones >= size - 1 && winsAt(board, size, player, cell)) return cell;
            if (board.length - empty - stones >= size - 1 && winsAt(board, size, 3 - player, cell)) block = cell;
        }
        if (block >= 0) return block;
        if (empty <= 8) {
            Map<String,Integer> cache = new HashMap<String,Integer>();
            int best = 0;
            for (int cell = 0; cell < board.length; cell++) {
                if (board[cell] != 0) continue;
                board[cell] = (byte) player;
                int score = -search(board, size, 3 - player, empty - 1, cache);
                board[cell] = 0;
                if (score > best) { best = score; win = cell; }
            }
        } else if (stones >= size - 2) {
            // A stone on a two-gap connection can leave two distinct winning replies.
            TreeGameAI.PathDistances edges = TreeGameAI.distances(board, size, player);
            if (edges.best != 2) return -1;
            for (int cell = 0; cell < board.length; cell++) {
                if (board[cell] != 0 || edges.start[cell] + edges.end[cell] - 1 != 2) continue;
                board[cell] = (byte) player;
                TreeGameAI.PathDistances after = TreeGameAI.distances(board, size, player);
                board[cell] = 0;
                int replies = 0;
                for (int other = 0; other < board.length; other++) {
                    if (other != cell && board[other] == 0 && after.start[other] == 1 && after.end[other] == 1 && ++replies == 2) return cell;
                }
            }
        }
        return win;
    }

    private static boolean winsAt(byte[] board, int size, int player, int cell) {
        board[cell] = (byte) player;
        boolean won = TreeGameAI.connected(board, size, player);
        board[cell] = 0;
        return won;
    }

    // At each turn, an earlier win scores higher. The opponent chooses its best reply.
    private static int search(byte[] board, int size, int player, int empty, Map<String,Integer> cache) {
        String key = Arrays.toString(board);
        Integer known = cache.get(key);
        if (known != null) return known;
        int best = -board.length;
        for (int cell = 0; cell < board.length; cell++) {
            if (board[cell] != 0) continue;
            board[cell] = (byte) player;
            int score = TreeGameAI.connected(board, size, player) ? empty : -search(board, size, 3 - player, empty - 1, cache);
            board[cell] = 0;
            best = Math.max(best, score);
            if (best == empty) break;
        }
        cache.put(key, best);
        return best;
    }

    private WinningMoves() {}
}
