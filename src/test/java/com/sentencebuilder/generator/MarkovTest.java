package com.sentencebuilder.generator;

import com.sentencebuilder.database.PostgresTransitionRepo;
import com.sentencebuilder.repository.TransitionRepository;
import com.sentencebuilder.database.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for the MarkovGenerator class.
 *
 * These tests verify that the Markov generator can generate
 * sentences using word transitions retrieved from the PostgreSQL
 * database and handle cases where no transitions are available.
 *
 * @see MarkovGenerator
 * @see PostgresTransitionRepo
 */
public class MarkovTest {

    private Connection conn;   // One connection per test, shared by the repositories it makes

    @BeforeEach
    void openConnection() throws SQLException {
        conn = Database.getConnection();
    }

    @AfterEach
    void closeConnection() throws SQLException {
        conn.close();
    }


    /**
     * Tests sentence generation using transitions from PostgreSQL.
     * Verifies that the generated sentence is not null or empty.
     */
    @Test
    public void testGetTransitions() {
        TransitionRepository repo = new PostgresTransitionRepo(conn);

        MarkovGenerator generator = new MarkovGenerator(10, repo, "sherlock");


            String sentence = generator.generateSentence();

            assertNotNull(sentence);
            assertFalse(sentence.isEmpty());

            System.out.println("Sentence: " + sentence);


    }
    /**
     * Tests sentence generation when no word transitions exist.
     *
     * Uses a starting word that is not expected to exist
     * in the database. When no transitions are available,
     * the generator should stop and return only the starting word.
     *
     * Verifies that the generator handles missing transitions
     * without throwing an exception.
     */
    @Test
    public void testNoTransitions() {
        TransitionRepository repo = new PostgresTransitionRepo(conn);

        MarkovGenerator generator = new MarkovGenerator(5, repo, "abcde");

        String sentence = generator.generateSentence();

        assertEquals("abcde", sentence);

        System.out.println("Sentence: " + sentence);
    }
}
