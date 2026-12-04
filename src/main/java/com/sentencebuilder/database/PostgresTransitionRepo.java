package com.sentencebuilder.database;

import com.sentencebuilder.repository.TransitionRepository;
import com.sentencebuilder.model.WordTransition;

import java.sql.*;
import java.util.*;


/**
 * PostgreSQL implementation of the TransitionRepository interface.
 *
 * This class provides database operations for retrieving and managing
 * word transitions used by the sentence generation and autocomplete
 * components of the Sentence Builder application.
 *
 * Word transitions are retrieved from the bigrams table, which stores
 * pairs of consecutive words and their frequencies of occurrence.
 * The repository converts these database records into WordTransition
 * objects that can be used by sentence generation algorithms.
 *
 * The repository also supports checking whether a word exists,
 * inserting new words, and recording user selections made through
 * the autocomplete feature.
 *
 * Every query runs on the connection passed to the constructor, which
 * the caller opens and closes. Opening a connection to Supabase takes
 * about 400 ms, so callers open one for a whole sentence, batch, or
 * autocomplete step instead of one per query. The repository never
 * commits, so the caller also decides the transaction.
 *
 * getTransitions results are cached for the life of the repository, so
 * a word that comes up again in the same sentence or batch, like "the",
 * is fetched only once. Make a new repository for each sentence, batch,
 * or autocomplete step so newly imported text is picked up next time.
 *
 * @see TransitionRepository
 * @see WordTransition
 * @see Database
 */
public class PostgresTransitionRepo implements TransitionRepository{

    private final Connection conn;   // Caller opens, commits, and closes it

    // Next words already fetched, by word, so repeats skip the round trip to Supabase
    private final Map<String, List<WordTransition>> transitionCache = new HashMap<>();

    /** Creates a repository that runs every query on the given open connection. */
    public PostgresTransitionRepo(Connection conn) {
        this.conn = conn;
    }

    /**
     * Retrieves all possible next-word transitions for a given word.
     *
     * The method queries the bigrams table to find words that follow
     * the specified word in the corpus. Each matching record contains
     * a possible next word and its frequency of occurrence.
     *
     * The results are converted into WordTransition objects and
     * returned as a list. Each one also carries the next word's end_count
     * and total_count, so generators can end a sentence after it without
     * another query. These transitions are used by the Markov
     * and Most Frequent Word generators to predict the next word. The
     * list is cached, so asking again for the same word costs no query.
     *
     * Claude Prompt: Write an SQL query to retrieve possible next words and their occurrence frequencies
     * from the bigrams table by joining the words table and filtering by current word.
     *
     * @param word the current word used to search for possible next words
     * @return a list of WordTransition objects containing possible next words and their frequencies; an empty list if
     *         no matching transitions exist
     * @throws RuntimeException if a database operation fails
     */
    @Override
    public List<WordTransition> getTransitions(String word) {

        List<WordTransition> cached = transitionCache.get(word);
        if (cached != null) {
            return cached;
        }

        List<WordTransition> transitions = new ArrayList<>();

        String sql = """
                SELECT w2.word, b.occurrences, b.user_selected, w2.end_count, w2.total_count
                FROM bigrams b
                JOIN words w1 ON b.word_id = w1.word_id
                JOIN words w2 ON b.next_word_id = w2.word_id
                WHERE w1.word = ?
                """;

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, word);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String nextWord = rs.getString("word");
                    int frequency = rs.getInt("occurrences");
                    int userSelected = rs.getInt("user_selected");

                    // The next word's own counts tell the generators how likely a sentence ends there
                    transitions.add(new WordTransition(nextWord, frequency, userSelected,
                            rs.getInt("end_count"), rs.getInt("total_count")));
                }
            }

        }catch (SQLException e){
            throw new RuntimeException("Error retrieving word transitions", e);
        }

        // Unmodifiable, so a caller can't change the copy later callers get
        List<WordTransition> result = List.copyOf(transitions);
        transitionCache.put(word, result);
        return result;
    }

    /**
     * Checks whether a specified word exists in the database.
     *
     * The method searches the words table for an exact match.
     * This operation can be used by the autocomplete component
     * to determine whether a word has already been stored.
     *
     * @param word the word to search for in the database
     * @return true if the word exists; false otherwise
     * @throws RuntimeException if a database operation fails
     */
    @Override
    public boolean wordExists(String word) {
        String sql = "SELECT 1 FROM words WHERE word = ?";

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, word);

            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error checking word existence", e);
        }
    }

    /**
     * Inserts a new word into the words table.
     *
     * The method attempts to insert the specified word into the
     * database. If the word already exists, the ON CONFLICT clause
     * prevents a duplicate entry from being created.
     *
     * This operation supports the autocomplete feature by allowing
     * previously unknown words to be added to the database.
     *
     * Claude Prompt: Write an SQL query to insert a new word into the words table and handle duplicate
     * words to prevent inserting existing records.
     *
     * @param word the word to insert into the database
     * @throws RuntimeException if a database operation fails
     */
    @Override
    public void addWord(String word) {
        String sql = """
                INSERT INTO words (word)
                VALUES (?)
                ON CONFLICT (word) DO NOTHING
                """;

        try (PreparedStatement stmt = conn.prepareStatement(sql)){
            stmt.setString(1, word);
            stmt.executeUpdate();
        } catch (SQLException e){
            throw new RuntimeException("Error adding word", e);
        }
    }

    /**
     * Records a user's selection of an autocomplete suggestion.
     *
     * The method updates the user_selected count for a bigram
     * consisting of the previous word and the selected next word.
     * Each successful selection increments the count by one.
     *
     * The user_selected value can be used by the autocomplete
     * component to track how frequently users choose a particular
     * word suggestion.
     *
     * If the specified bigram does not exist in the database,
     * a new relationship is created with occurrences = 0 and user_selected = 1.
     * The previous word's cached next words are dropped, so the next lookup
     * sees the new count.
     *
     * @param previousWord the word preceding the selected suggestion
     * @param nextWord the word selected by the user
     * @throws IllegalArgumentException if the specified bigram does not exist
     * @throws RuntimeException if a database operation fails
     */
    @Override
    public void recordSelection(String previousWord, String nextWord) {
        String sql = """
                INSERT INTO bigrams (
                    word_id,
                    next_word_id,
                    occurrences,
                    user_selected
                )
                SELECT
                    w1.word_id,
                    w2.word_id,
                    0,
                    1
                FROM words w1
                CROSS JOIN words w2
                WHERE w1.word = ?
                  AND w2.word = ?
                ON CONFLICT (word_id, next_word_id)
                DO UPDATE SET
                    user_selected = bigrams.user_selected + 1
                """;


        // Its user_selected count is about to change, so the cached copy would be stale
        transitionCache.remove(previousWord);

        try (PreparedStatement stmt = conn.prepareStatement(sql)){

            stmt.setString(1, previousWord);
            stmt.setString(2, nextWord);

            int rowsUpdated = stmt.executeUpdate();

            if (rowsUpdated == 0){
                throw new IllegalArgumentException("Both words must exist in the database: " + previousWord + " -> " + nextWord);

            }
        } catch (SQLException e){
            throw new RuntimeException("Error recording autocomplete section", e);
        }
    }
}
