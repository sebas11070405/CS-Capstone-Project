package com.sentencebuilder.model;

/**
 * Represents a possible next-word transition in the Sentence Builder application.
 *
 * Each WordTransition object stores a candidate next word, its occurrences
 * of occurrence in the training corpus, and the number of times users have
 * selected it through the autocomplete feature.
 *
 * Transition data can be retrieved from the PostgreSQL database and
 * converted into WordTransition objects for use by the sentence generation
 * algorithms.
 *
 */
public class WordTransition {

    /** The candidate word that may follow the current word. */
    private final String nextWord;
    private final int occurrences;
    private final int userSelected;
    private final int endCount;     // Times the next word ended a sentence in the corpus
    private final int totalCount;   // Times the next word appeared in the corpus at all

    /**
     * Constructs a WordTransition with a next word and its occurrences.
     *
     * The user selection count is initialized to zero. This constructor
     * is primarily used by sentence generators that only require
     * occurrence frequencies.
     *
     * @param nextWord the possible next word
     * @param occurrences the number of times the transition occurs in the corpus
     */
    public WordTransition(String nextWord, int occurrences){
        this(nextWord, occurrences, 0);
    }

    /**
     * Constructs a WordTransition with a next word, occurrence occurrences,
     * and autocomplete selection count.
     *
     * @param nextWord the possible next word
     * @param occurrences the number of times the transition occurs in the corpus
     * @param userSelected the number of times users have selected this transition
     */
    public WordTransition(String nextWord, int occurrences, int userSelected) {
        this(nextWord, occurrences, userSelected, 0, 0);
    }

    /**
     * Creates a transition that also knows how often the next word ends a sentence, so a
     * generator can decide whether to stop after picking it. Takes the next word, how often it
     * followed the current word, how often users picked it in autocomplete, and the next word's
     * end_count and total_count from the words table.
     */
    public WordTransition(String nextWord, int occurrences, int userSelected, int endCount, int totalCount) {
        this.nextWord = nextWord;
        this.occurrences = occurrences;
        this.userSelected = userSelected;
        this.endCount = endCount;
        this.totalCount = totalCount;
    }


    public String getNextWord() {

        return nextWord;
    }

    public int getOccurrences() {

        return occurrences;
    }
   /**
     * Returns the number of times users have selected this transition
     * through the autocomplete feature.
     *
     * @return the autocomplete selection count
     */
    public int getUserSelected(){
        return userSelected;
    }

    /**
     * Returns the chance that a sentence ends after the next word: the share of its appearances
     * in the corpus that ended a sentence (end_count / total_count). Returns 0 when the word was
     * never seen in imported text, such as a word added only through autocomplete.
     */
    public double getEndProbability() {
        if (totalCount <= 0) {
            return 0;
        }
        return Math.min(1.0, (double) endCount / totalCount);
    }
}
