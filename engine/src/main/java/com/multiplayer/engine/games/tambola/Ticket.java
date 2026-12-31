package com.multiplayer.engine.games.tambola;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * A 3 by 9 ticket: five numbers in each row, one to three in each column, rising down the column.
 * Column 1 holds 1-9, column 2 holds 10-19, and so on to 80-90. Zero is a blank cell.
 */
record Ticket(List<List<Integer>> rows) {
    static final int ROWS = 3;
    static final int COLUMNS = 9;
    private static final int PER_ROW = 5;

    static Ticket random(Random random) {
        int[][] cells = new int[ROWS][COLUMNS];
        boolean[][] filled = layout(random);
        for (int column = 0; column < COLUMNS; column++) {
            int first = column == 0 ? 1 : column * 10;
            int last = column == COLUMNS - 1 ? 90 : column * 10 + 9;
            List<Integer> range = new ArrayList<>(IntStream.rangeClosed(first, last).boxed().toList());
            Collections.shuffle(range, random);
            int count = 0;
            for (boolean[] row : filled) if (row[column]) count++;
            List<Integer> picked = range.subList(0, count).stream().sorted().toList();
            int next = 0;
            for (int row = 0; row < ROWS; row++) if (filled[row][column]) cells[row][column] = picked.get(next++);
        }
        return new Ticket(Arrays.stream(cells).map(r -> Arrays.stream(r).boxed().toList()).toList());
    }

    /** Which cells hold a number. Redrawn until no column is empty, which takes a few tries on average. */
    private static boolean[][] layout(Random random) {
        List<Integer> columns = new ArrayList<>(IntStream.range(0, COLUMNS).boxed().toList());
        while (true) {
            boolean[][] filled = new boolean[ROWS][COLUMNS];
            boolean[] used = new boolean[COLUMNS];
            for (boolean[] row : filled) {
                Collections.shuffle(columns, random);
                for (int column : columns.subList(0, PER_ROW)) row[column] = used[column] = true;
            }
            if (IntStream.range(0, COLUMNS).allMatch(c -> used[c])) return filled;
        }
    }

    List<Integer> row(int index) {
        return rows.get(index).stream().filter(n -> n != 0).toList();
    }

    List<Integer> numbers() {
        return rows.stream().flatMap(List::stream).filter(n -> n != 0).toList();
    }
}
