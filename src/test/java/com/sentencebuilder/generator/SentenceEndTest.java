/*
 * Checks that every generator ends a sentence on its own, using each word's end probability
 * (end_count / total_count) from WordTransition. Uses an in-memory repository, so it never
 * touches the shared database. Words that always end a sentence (probability 1) and words that
 * never do (probability 0) make the results certain. The one random test, for probability 0.5,
 * fails only if 200 sentences all come out the same length, which is about a 1 in 2^199 chance.
 */

package com.sentencebuilder.generator;

import com.sentencebuilder.model.WordTransition;
import com.sentencebuilder.repository.TransitionRepository;
import com.sentencebuilder.repository.TrigramRepo;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SentenceEndTest {

    /** Bigram counts held in a map, with only getTransitions in use. */
    private static final class MapRepo implements TransitionRepository {

        private final Map<String, List<WordTransition>> followers = new HashMap<>();

        /** Says that next follows word, ending a sentence endCount out of totalCount times. */
        MapRepo follow(String word, String next, int endCount, int totalCount) {
            followers.computeIfAbsent(word, key -> new ArrayList<>())
                    .add(new WordTransition(next, 1, 0, endCount, totalCount));
            return this;
        }

        @Override
        public List<WordTransition> getTransitions(String word) {
            return followers.getOrDefault(word, List.of());
        }

        @Override
        public boolean wordExists(String word) {
            return followers.containsKey(word);
        }

        @Override
        public void addWord(String word) {
        }

        @Override
        public void recordSelection(String previousWord, String nextWord) {
        }
    }

    // "the cat sat down", where only "sat" ends sentences, and "down" would go on to "again"
    private static MapRepo catRepo() {
        return new MapRepo()
                .follow("the", "cat", 0, 10)
                .follow("cat", "sat", 5, 5)
                .follow("sat", "down", 0, 4)
                .follow("down", "again", 0, 4);
    }

    private static final TrigramRepo NO_TRIGRAMS = (previousWord, currentWord) -> List.of();

    @Test
    void weightedRandomEndsAtAWordThatAlwaysEnds() {
        assertEquals("the cat sat", new MarkovGenerator(20, catRepo(), "the").generateSentence());
    }

    @Test
    void mostFrequentEndsAtAWordThatAlwaysEnds() {
        assertEquals("the cat sat", new FrequentWordGenerator(20, catRepo(), "the").generateSentence());
    }

    @Test
    void trigramBackoffEndsAtAWordThatAlwaysEnds() {
        TrigramBackoffGenerator generator = new TrigramBackoffGenerator(20, catRepo(), NO_TRIGRAMS, "the", null);
        assertEquals("the cat sat", generator.generateSentence());
    }

    @Test
    void trigramBackoffEndsAtATrigramWordThatAlwaysEnds() {
        // The trigram picks "ran", which always ends, instead of the bigram's "sat"
        TrigramRepo trigrams = (previousWord, currentWord) ->
                previousWord.equals("the") && currentWord.equals("cat")
                        ? List.of(new WordTransition("ran", 1, 0, 3, 3))
                        : List.of();
        TrigramBackoffGenerator generator = new TrigramBackoffGenerator(20, catRepo(), trigrams, "the", "cat");
        assertEquals("the cat ran", generator.generateSentence());
    }

    @Test
    void wordsThatNeverEndRunToMaxWords() {
        // "go" and "on" never end a sentence, so only the word limit stops it
        MapRepo repo = new MapRepo().follow("go", "on", 0, 9).follow("on", "go", 0, 9);
        assertEquals(6, new MarkovGenerator(6, repo, "go").generateSentence().split(" ").length);
    }

    @Test
    void startWordNeverEndsTheSentence() {
        // "sat" always ends, but as the starting word it must still get at least one more word
        assertEquals("sat down again", new MarkovGenerator(3, catRepo(), "sat").generateSentence());
    }

    @Test
    void halfwayEndProbabilityGivesSentencesOfDifferentLengths() {
        // "on" ends half its sentences and follows itself, so lengths should vary from run to run
        MapRepo repo = new MapRepo().follow("on", "on", 1, 2);
        Set<Integer> lengths = new HashSet<>();
        for (int run = 0; run < 200; run++) {
            lengths.add(new MarkovGenerator(50, repo, "on").generateSentence().split(" ").length);
        }
        assertTrue(lengths.size() > 1, "Every sentence had the same length: " + lengths);
    }

    @Test
    void endProbabilityIsEndCountOverTotalCount() {
        assertEquals(0.25, new WordTransition("word", 1, 0, 1, 4).getEndProbability());
        assertEquals(0.0, new WordTransition("word", 1, 0, 0, 4).getEndProbability());
        assertEquals(1.0, new WordTransition("word", 1, 0, 4, 4).getEndProbability());
    }

    @Test
    void wordNeverSeenInTextNeverEnds() {
        // Words added only through autocomplete have no counts, which must not divide by zero
        assertEquals(0.0, new WordTransition("word", 0, 1).getEndProbability());
    }
}
