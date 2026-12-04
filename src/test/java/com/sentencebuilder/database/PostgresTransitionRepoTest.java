package com.sentencebuilder.database;

import com.sentencebuilder.model.WordTransition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class PostgresTransitionRepoTest {

    private Connection conn;   // One connection per test, shared by the repositories it makes

    @BeforeEach
    void openConnection() throws SQLException {
        conn = Database.getConnection();
    }

    @AfterEach
    void closeConnection() throws SQLException {
        conn.close();
    }


    @Test
    public void testGetTransitions() {

        PostgresTransitionRepo repo = new PostgresTransitionRepo(conn);

        List<WordTransition> transitions = repo.getTransitions("the");

        assertNotNull(transitions);

        System.out.println("Number of transitions: " + transitions.size());

        for (WordTransition transition : transitions) {
            System.out.println(
                    transition.getNextWord() + ": " +
                            transition.getOccurrences()
            );
        }
    }

    @Test
    public void transitionsCarryTheNextWordsEndProbability() throws Exception {
        PostgresTransitionRepo repo = new PostgresTransitionRepo(conn);

        List<WordTransition> transitions = repo.getTransitions("the");
        assertFalse(transitions.isEmpty(), "Expected imported text that uses \"the\"");

        // Each next word's probability must match end_count / total_count in the words table
        try (java.sql.PreparedStatement statement = conn.prepareStatement(
                     "SELECT end_count, total_count FROM words WHERE word = ?")) {
            for (WordTransition transition : transitions.subList(0, Math.min(5, transitions.size()))) {
                statement.setString(1, transition.getNextWord());
                try (java.sql.ResultSet rs = statement.executeQuery()) {
                    assertTrue(rs.next());
                    double expected = rs.getInt("total_count") == 0 ? 0
                            : (double) rs.getInt("end_count") / rs.getInt("total_count");
                    assertEquals(expected, transition.getEndProbability(), 1e-9, transition.getNextWord());
                }
            }
        }
    }

    @Test
    public void repeatLookupsComeFromTheCache() throws SQLException {
        PostgresTransitionRepo repo = new PostgresTransitionRepo(conn);
        List<WordTransition> first = repo.getTransitions("the");

        // A closed connection can't run a query, so the second answer must come from the cache
        conn.close();
        assertSame(first, repo.getTransitions("the"));
    }

    @Test
    public void recordingAPickRefreshesTheCachedCounts() throws SQLException {
        // Rolled back at the end, so the shared database keeps its real counts
        conn.setAutoCommit(false);
        try {
            PostgresTransitionRepo repo = new PostgresTransitionRepo(conn);
            WordTransition before = repo.getTransitions("the").get(0);

            repo.recordSelection("the", before.getNextWord());

            WordTransition after = repo.getTransitions("the").stream()
                    .filter(transition -> transition.getNextWord().equals(before.getNextWord()))
                    .findFirst().orElseThrow();
            assertEquals(before.getUserSelected() + 1, after.getUserSelected());
        } finally {
            conn.rollback();
        }
    }

    @Test
    public void testWordExists(){

        PostgresTransitionRepo repo = new PostgresTransitionRepo(conn);

        boolean exists = repo.wordExists("fawfgjiobo");

        assertFalse(exists, "The word should not exist in an empty database");

        System.out.println("Word exists: " + exists);
    }
}