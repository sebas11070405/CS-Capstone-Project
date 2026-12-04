/*
 * Base class for every sentence generation algorithm, so the UI can run any
 * of them the same way. Holds the maximum sentence length; each algorithm
 * extends this class and implements generateSentence.
 *
 * Sentences end on their own: after each word a generator adds, it calls
 * endsSentence, which stops the sentence with that word's chance of ending
 * one in the corpus (end_count / total_count). maxWords only cuts off a
 * sentence that hasn't ended by then.
 */

package com.sentencebuilder.generator;

import com.sentencebuilder.model.WordTransition;

import java.util.Random;

public abstract class AbstractGenerator {

    protected int maxWords;   // Longest sentence a generator may build, in words

    private final Random endRandom = new Random();   // Decides whether a sentence ends after a word

    /** Creates a generator that builds sentences of at most maxWords words. */
    public AbstractGenerator(int maxWords){

        this.maxWords = maxWords;
    }

    /** Generates one sentence of at most maxWords words and returns its text. */
    public abstract String generateSentence();

    /**
     * Decides whether the sentence ends after the word just added. Takes the transition that was
     * picked and returns true with the next word's end probability, so a word that ends 30% of
     * its sentences in the corpus ends about 30% of generated ones too. Words that never end a
     * sentence never stop it, and words that always do always stop it.
     */
    protected boolean endsSentence(WordTransition chosen) {
        return endRandom.nextDouble() < chosen.getEndProbability();
    }
}
