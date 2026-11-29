package com.hex.ai;

import com.hex.core.Game;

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
        int block = -1;
        for (int cell = 0; cell < board.length; cell++) {
            if (board[cell] != 0) continue;
            if (stones >= size - 1 && winsAt(board, size, player, cell)) return cell;
            if (board.length - empty - stones >= size - 1 && winsAt(board, size, 3 - player, cell)) block = cell;
        }
        if (block >= 0) return block;
        if (empty <= 8) {
            return new Endgame(board, size, empty).choose(player);
        }
        if (stones >= size - 2) {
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
        return -1;
    }

    private static boolean winsAt(byte[] board, int size, int player, int cell) {
        board[cell] = (byte) player;
        boolean won = TreeGameAI.connected(board, size, player);
        board[cell] = 0;
        return won;
    }

    // Each initially empty cell is one base-three digit: empty, red, or blue.
    // The fixed stones and side to move are implicit for a search from one root.
    private static final class Endgame {
        final byte[] board;
        final int size;
        final int[] cells;
        final int[] powers;
        final byte[] scores;

        Endgame(byte[] board, int size, int empty) {
            this.board = board;
            this.size = size;
            cells = new int[empty];
            powers = new int[empty];
            int states = 1;
            int index = 0;
            for (int cell = 0; cell < board.length; cell++) {
                if (board[cell] != 0) continue;
                cells[index] = cell;
                powers[index++] = states;
                states *= 3;
            }
            scores = new byte[states];
        }

        int choose(int player) {
            int best = 0;
            int move = -1;
            for (int i = 0; i < cells.length; i++) {
                board[cells[i]] = (byte) player;
                int score = -search(3 - player, cells.length - 1, player * powers[i]);
                board[cells[i]] = 0;
                if (score > best) {
                    best = score;
                    move = cells[i];
                }
            }
            return move;
        }

        int search(int player, int empty, int key) {
            if (scores[key] != 0) return scores[key];
            int best = -cells.length;
            for (int i = 0; i < cells.length; i++) {
                int cell = cells[i];
                if (board[cell] != 0) continue;
                board[cell] = (byte) player;
                int score = TreeGameAI.connected(board, size, player) ? empty
                        : -search(3 - player, empty - 1, key + player * powers[i]);
                board[cell] = 0;
                best = Math.max(best, score);
                if (best == empty) break;
            }
            // Hex has no draws, so zero denotes an unevaluated position.
            scores[key] = (byte) best;
            return best;
        }
    }

    private WinningMoves() {}
}
