package com.sentencebuilder.generator;

import com.sentencebuilder.database.PostgresTransitionRepo;
import com.sentencebuilder.repository.TransitionRepository;
import java.util.*;

import com.sentencebuilder.database.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for the FrequentWordGenerator class.
 *
 * These tests verify that the Most Frequent Word generator can
 * generate sentences using transitions retrieved from the PostgreSQL
 * database and handle cases where no transitions are available.
 *
 * @see FrequentWordGenerator
 * @see PostgresTransitionRepo
 */
public class FrequentWordTest {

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
     * Tests sentence generation using word transitions from PostgreSQL.
     * Verifies that the generated sentence is not null or empty.
     */
    @Test
    public void testGetTransitions() {
        TransitionRepository repo = new PostgresTransitionRepo(conn);

        FrequentWordGenerator generator = new FrequentWordGenerator(10, repo, "sherlock");


        String sentence = generator.generateSentence();

        assertNotNull(sentence);
        assertFalse(sentence.isEmpty());

        System.out.println("Sentence: " + sentence);

    }

    /**
     * Tests sentence generation when no word transitions are available.
     *
     * Uses a starting word that is not expected to exist in the
     * database. When no transitions are found, the generator should
     * stop and return only the starting word.
     *
     * Verifies that the generator handles missing transitions
     * without generating additional words.
     */
    @Test
    public void testNoTransitions(){
        TransitionRepository repo = new PostgresTransitionRepo(conn);

        FrequentWordGenerator generator = new FrequentWordGenerator(5, repo, "abcde");

        String sentence = generator.generateSentence();

        assertEquals("abcde", sentence);

        System.out.println("Sentence: " + sentence);
    }

    /**
     * Test that no pair appears twice.
     */
    @Test
    public void testAvoidsRepeats(){
        TransitionRepository repo = new PostgresTransitionRepo(conn);

        FrequentWordGenerator generator = new FrequentWordGenerator(10, repo, "the");

        String sentence = generator.generateSentence();

        String[] words = sentence.split(" ");

        Set<String> pairs = new HashSet<>();

        for(int i = 0; i < words.length-1; i++){
            String pair = words[i] + "->" + words[i+1];

            assertTrue(pairs.add(pair), "Repeated word: " + pair);
        }
        System.out.println("Sentence: " + sentence);
    }

}
