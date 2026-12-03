/*
 * Generates a batch of sentences for task 4.5: given how many sentences to
 * make, which algorithm to use, and the longest a sentence may be, it picks a
 * random starting word for each sentence with StartWordRepository and runs the
 * chosen generator once per sentence. It returns the sentences as a List in
 * the order they were made.
 *
 * Starting words are picked independently, so the same word (and so the same
 * sentence) can come up more than once in a batch. If no word has ever started
 * a sentence, generateBatch throws NoStartWordException before generating
 * anything. Once the batch is made, each sentence is recorded with its starting
 * word in the generated sentence history (see SentenceHistory), so duplicates can
 * be found later. Adding the batch to the corpus is left to the caller (see
 * Importer.importGenerated), and nothing here depends on the UI.
 *
 * Generators are created only in createGenerator, so a change to the generator
 * constructors needs only that method updated.
 *
 * A batch runs on one database connection and one transaction: picking the
 * starting words, every next-word lookup, and recording the history. Opening a
 * connection to Supabase takes about 400 ms, so this is far faster than one per
 * lookup. The repositories also cache next words, so a word that comes up in
 * several sentences is only fetched once per batch.
 *
 * Needs DB_URL, DB_USER, and DB_PASSWORD in .env (see Database).
 *
 * AI-assisted: Claude Code
 *
 * Prompt:
 * Create a new branch from the latest main for the batch-generation part of task 4.5. Add a small
 * service that takes a sentence count, an algorithm choice, and a maximum word count. Use
 * StartWordRepository to pick a random starting word for each sentence, call the existing generators,
 * and return a List. Allow repeated starting words and sentences, validate the inputs, and handle
 * having no eligible starting words clearly.
 *
 * Use the current generator API. Keep generator creation in one place so we can adapt it when the
 * planned refactor lands. Keep this focused on generating the batch—no UI, automatic imports, or
 * changes to the generation algorithms.
 *
 * Follow docs/comment-style.md and include this prompt in the header. Add focused tests without
 * changing shared database data. Run the tests, disclose any exclusions, and summarize before pushing
 * or opening a PR.
 *
 * Follow-up prompt:
 * Update the batch-generation branch for PR #39 with the latest main. Fix the PostgresTransitionRepo
 * and PostgresTrigramRepo imports to use their new database package, and remove the incorrect claim
 * that the Algorithm names come from schema.sql. Preserve the existing behavior and prompt attribution,
 * add this follow-up prompt, and rerun the tests. Summarize before pushing.
 */

package com.sentencebuilder.generator;

import com.sentencebuilder.database.Database;
import com.sentencebuilder.database.PostgresTransitionRepo;
import com.sentencebuilder.database.PostgresTrigramRepo;
import com.sentencebuilder.database.StartWordRepository;
import com.sentencebuilder.repository.TransitionRepository;
import com.sentencebuilder.repository.TrigramRepo;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class SentenceBatchService {

    /** The generation algorithms a batch can use, each backed by one of the existing generators. */
    public enum Algorithm {
        MOST_LIKELY,       // FrequentWordGenerator: always the most frequent next word
        WEIGHTED_RANDOM,   // MarkovGenerator: next word chosen in proportion to how often it follows
        TRIGRAM_BACKOFF    // TrigramBackoffGenerator: uses the last two words, falling back to one
    }

    /**
     * Supplies the starting words for a batch, one per sentence, in order.
     * Throws NoStartWordException if there are none to pick from.
     */
    @FunctionalInterface
    interface StartWordPicker {
        List<String> pick(int count) throws SQLException, NoStartWordException;
    }

    /**
     * Records a finished batch, matching each sentence to its starting word by position. Outside
     * of tests this is SentenceHistory.record.
     */
    @FunctionalInterface
    interface HistoryRecorder {
        void record(Algorithm algorithm, List<String> startWords, List<String> sentences) throws SQLException;
    }

    /** Generates one batch with the starting words, word counts, and history it is given. */
    @FunctionalInterface
    interface BatchWork {
        List<String> run(StartWordPicker startWords, TransitionRepository bigrams, TrigramRepo trigrams,
                         HistoryRecorder history) throws SQLException, NoStartWordException;
    }

    /**
     * Supplies the starting words, word counts, and history for one batch and runs the work with
     * them. Outside of tests this opens one connection for the whole batch (see runOnDatabase).
     */
    @FunctionalInterface
    interface BatchSources {
        List<String> withSources(BatchWork work) throws SQLException, NoStartWordException;
    }

    private final BatchSources sources;   // The database, unless a test supplies its own

    /**
     * Creates a service that reads starting words and word counts from the shared database and
     * records every batch in the generated sentence history.
     */
    public SentenceBatchService() {
        this.sources = SentenceBatchService::runOnDatabase;
    }

    /**
     * Creates a service with the given sources that records nothing. Package-private so tests can
     * avoid the database.
     */
    SentenceBatchService(StartWordPicker startWords, TransitionRepository bigrams, TrigramRepo trigrams) {
        this(startWords, bigrams, trigrams, (algorithm, words, sentences) -> {});
    }

    /** Creates a service with the given sources and history. Package-private for tests. */
    SentenceBatchService(StartWordPicker startWords, TransitionRepository bigrams, TrigramRepo trigrams,
                         HistoryRecorder history) {
        this.sources = work -> work.run(startWords, bigrams, trigrams, history);
    }

    /**
     * Generates sentenceCount sentences with the given algorithm, each starting
     * with its own randomly picked word and at most maxWords words long, and
     * records them in the generated sentence history. Returns them in the order
     * they were made, repeats included. Throws
     * IllegalArgumentException if sentenceCount or maxWords is below 1 or the
     * algorithm is null, before anything is read.
     *
     * @throws NoStartWordException if no word has ever started a sentence
     */
    public List<String> generateBatch(int sentenceCount, Algorithm algorithm, int maxWords)
            throws SQLException, NoStartWordException {
        // Check every input up front, so a bad request never reaches the database
        if (sentenceCount < 1) {
            throw new IllegalArgumentException("Sentence count must be at least 1, but was " + sentenceCount);
        }
        if (algorithm == null) {
            throw new IllegalArgumentException("Choose an algorithm to generate with");
        }
        if (maxWords < 1) {
            throw new IllegalArgumentException("Maximum word count must be at least 1, but was " + maxWords);
        }

        return sources.withSources((startWords, bigrams, trigrams, history) -> {
            List<String> starts = startWords.pick(sentenceCount);

            // A new generator per sentence, because each one is built around its starting word
            List<String> sentences = new ArrayList<>(sentenceCount);
            for (String startWord : starts) {
                sentences.add(createGenerator(algorithm, maxWords, startWord, bigrams, trigrams).generateSentence());
            }

            // Recorded only once the whole batch is made, so a failed batch leaves no partial history
            history.record(algorithm, starts, sentences);
            return sentences;
        });
    }

    /**
     * Creates the generator for one sentence. This is the only place generators
     * are constructed, so it is the one method to change when their constructors
     * change. TrigramBackoffGenerator takes two starting words, but a batch has
     * only one, so the second is null and it falls back to bigrams for the
     * second word.
     */
    static AbstractGenerator createGenerator(Algorithm algorithm, int maxWords, String startWord,
                                             TransitionRepository bigrams, TrigramRepo trigrams) {
        return switch (algorithm) {
            case MOST_LIKELY -> new FrequentWordGenerator(maxWords, bigrams, startWord);
            case WEIGHTED_RANDOM -> new MarkovGenerator(maxWords, bigrams, startWord);
            case TRIGRAM_BACKOFF -> new TrigramBackoffGenerator(maxWords, bigrams, trigrams, startWord, null);
        };
    }

    /**
     * Picks count random starting words using the given repository, each pick
     * independent of the others, so repeats are allowed. Package-private so tests
     * can run it against a temporary table.
     *
     * @throws NoStartWordException if no word has a start_count above zero
     */
    static List<String> pickStartWords(StartWordRepository repository, int count)
            throws SQLException, NoStartWordException {
        List<String> words = new ArrayList<>(count);
        for (int pick = 0; pick < count; pick++) {
            Optional<String> word = repository.randomStartWord();
            // Empty means no eligible words at all, so stop rather than return a short batch
            if (word.isEmpty()) {
                throw new NoStartWordException("No word has started a sentence yet, so there is nothing "
                        + "to start from. Import a text file first.");
            }
            words.add(word.get());
        }
        return words;
    }

    /**
     * Runs one batch against the shared database on a single connection, in one transaction that
     * commits only if the whole batch is made and recorded. Every repository shares the connection,
     * so the batch pays for opening it once.
     */
    private static List<String> runOnDatabase(BatchWork work) throws SQLException, NoStartWordException {
        return Database.inTransaction(conn -> work.run(
                count -> pickStartWords(new StartWordRepository(conn), count),
                new PostgresTransitionRepo(conn),
                new PostgresTrigramRepo(conn),
                (algorithm, startWords, sentences) -> SentenceHistory.write(conn, algorithm, startWords, sentences)));
    }
}
