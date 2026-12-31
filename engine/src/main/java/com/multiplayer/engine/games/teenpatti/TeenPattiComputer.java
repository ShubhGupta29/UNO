package com.multiplayer.engine.games.teenpatti;

import com.multiplayer.engine.games.teenpatti.TeenPattiMessages.*;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** A casual Teen Patti player. It knows only what a person in the same seat would. */
final class TeenPattiComputer {
    private static final double LOOKS = 0.4;
    private static final double BLIND_RAISE = 0.15;
    private static final double BLUFFS = 0.08;
    /** From this many times the boot, it always looks before paying. */
    private static final int TOO_DEAR_TO_PLAY_BLIND = 4;

    /** The score of every possible hand, sorted, so a hand's place in it says how many others it beats. */
    private static final int[] ALL_SCORES = allScores();

    private TeenPattiComputer() {
    }

    static Record move(String me, TeenPattiState state, Random random) {
        SideShowRequest request = state.sideShow();
        if (request != null && request.targetId().equals(me)) {
            return new AnswerSideShow(strength(mine(me, state).cards()) > 0.6 || random.nextDouble() < 0.4);
        }
        Options options = state.options();
        if (options == null) return null;

        PlayerView seat = mine(me, state);
        if (seat.status() == Status.BLIND) {
            boolean dear = state.stake() >= state.boot() * TOO_DEAR_TO_PLAY_BLIND || options.allIn();
            if (dear || random.nextDouble() < LOOKS) return new SeeCards();
            return new Bet(options.raise() != null && random.nextDouble() < BLIND_RAISE);
        }

        long rivals = state.players().stream()
                .filter(p -> !p.playerId().equals(me) && (p.status() == Status.BLIND || p.status() == Status.SEEN)).count();
        double strength = strength(seat.cards());
        double winChance = Math.pow(strength, rivals);
        double price = (double) options.bet() / (state.pot() + options.bet());
        if (winChance < price && random.nextDouble() > BLUFFS) return new Pack();
        if (options.show() != null && winChance < 0.85) return new Show();
        if (options.sideShow() != null && strength < 0.9 && random.nextDouble() < 0.4) return new AskSideShow();
        return new Bet(options.raise() != null && winChance > 0.7 && random.nextDouble() < 0.5);
    }

    /** The share of all hands this one beats. */
    static double strength(List<Card> cards) {
        int score = HandRank.of(cards).score();
        int low = 0, high = ALL_SCORES.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (ALL_SCORES[middle] < score) low = middle + 1;
            else high = middle;
        }
        return (double) low / ALL_SCORES.length;
    }

    private static PlayerView mine(String me, TeenPattiState state) {
        return state.players().stream().filter(p -> p.playerId().equals(me)).findFirst().orElseThrow();
    }

    private static int[] allScores() {
        List<Card> deck = Card.deck();
        int[] scores = new int[22_100]; // 52 choose 3
        int n = 0;
        for (int a = 0; a < deck.size(); a++) {
            for (int b = a + 1; b < deck.size(); b++) {
                for (int c = b + 1; c < deck.size(); c++) {
                    scores[n++] = HandRank.of(List.of(deck.get(a), deck.get(b), deck.get(c))).score();
                }
            }
        }
        Arrays.sort(scores);
        return scores;
    }
}
