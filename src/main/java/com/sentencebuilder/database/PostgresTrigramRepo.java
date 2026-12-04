package com.sentencebuilder.database;

import com.sentencebuilder.repository.TrigramRepo;
import com.sentencebuilder.model.WordTransition;

import java.sql.*;
import java.util.*;

/**
 * PostgreSQL implementation of the TrigramRepo interface.
 *
 * This class retrieves trigram transitions from the PostgreSQL
 * database for use by the TrigramBackoffGenerator.
 *
 * A trigram consists of three consecutive words. Given two
 * preceding words, the repository retrieves possible next words
 * and their occurrence frequencies from the training corpus.
 *
 * The retrieved database records are converted into WordTransition
 * objects, which the generator uses for weighted random selection.
 *
 * If no matching trigram transitions exist, an empty list is returned.
 *
 * Every query runs on the connection passed to the constructor, which
 * the caller opens and closes, so a whole sentence or batch shares one
 * connection (see PostgresTransitionRepo). Results are cached for the
 * life of the repository, so a word pair that comes up again is fetched
 * only once. Make a new repository for each sentence or batch.
 *
 * @see TrigramRepo
 * @see WordTransition
 * @see Database
 */
public class PostgresTrigramRepo implements TrigramRepo{

    private final Connection conn;   // Caller opens, commits, and closes it

    // Next words already fetched, keyed by "previous current". Words never hold a space, so
    // the key can't be ambiguous
    private final Map<String, List<WordTransition>> transitionCache = new HashMap<>();

    /** Creates a repository that runs every query on the given open connection. */
    public PostgresTrigramRepo(Connection conn) {
        this.conn = conn;
    }

    /**
     * Retrieves possible next-word transitions based on two preceding words.
     *
     * The method queries the trigrams table using the previous word
     * and current word as search parameters. The words table is joined
     * to retrieve the actual word strings associated with the stored
     * word IDs.
     *
     * Each matching record contains a possible next word and its
     * frequency of occurrence in the corpus. These values are converted
     * into WordTransition objects and returned to the generator.
     *
     * AI Prompt: Implement an SQL query to retrieve possible next words and their occurrence frequencies from the trigrams table.
     *
     * @param previousWord the first word in the two-word context
     * @param currentWord the second word in the two-word context
     * @return a list of possible next-word transitions and their
     *         occurrence frequencies, or an empty list if no
     *         matching trigrams exist
     * @throws RuntimeException if a database operation fails
     */
    @Override
    public List<WordTransition> getTrigramTransitions(String previousWord, String currentWord) {

        String cacheKey = previousWord + " " + currentWord;
        List<WordTransition> cached = transitionCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        List<WordTransition> transitions = new ArrayList<>();

        String sql = """
                SELECT w3.word AS next_word, t.occurrences, w3.end_count, w3.total_count
                FROM trigrams t
                JOIN words w1 ON t.word1_id = w1.word_id
                JOIN words w2 ON t.word2_id = w2.word_id
                JOIN words w3 ON t.next_word_id = w3.word_id
                WHERE w1.word = ?
                AND w2.word = ?
                """;

        try (PreparedStatement stmt = conn.prepareStatement(sql)){

            // Assign two preceding words to the query parameters
            stmt.setString(1, previousWord);
            stmt.setString(2, currentWord);

            // Execute the query and retrieve matching trigram records
            try (ResultSet rs = stmt.executeQuery()){

                while(rs.next()){
                    String nextWord = rs.getString("next_word");
                    int frequency = rs.getInt("occurrences");

                    // Convert records into WordTransition objects, with the next word's end and total
                    // counts so the generator can end the sentence there
                    transitions.add(new WordTransition(nextWord, frequency, 0,
                            rs.getInt("end_count"), rs.getInt("total_count")));
                };
            }
        } catch(SQLException e){
            throw new RuntimeException("Error retrieving trigram transition", e);
        }

        // Unmodifiable, so a caller can't change the copy later callers get
        List<WordTransition> result = List.copyOf(transitions);
        transitionCache.put(cacheKey, result);
        return result;
    }
}
