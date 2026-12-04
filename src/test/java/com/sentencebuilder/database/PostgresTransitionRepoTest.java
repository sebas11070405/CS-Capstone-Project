package com.sentencebuilder.database;

import com.sentencebuilder.model.WordTransition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class PostgresTransitionRepoTest {

    @Test
    public void testGetTransitions() {

        PostgresTransitionRepo repo = new PostgresTransitionRepo();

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
        PostgresTransitionRepo repo = new PostgresTransitionRepo();

        List<WordTransition> transitions = repo.getTransitions("the");
        assertFalse(transitions.isEmpty(), "Expected imported text that uses \"the\"");

        // Each next word's probability must match end_count / total_count in the words table
        try (java.sql.Connection conn = Database.getConnection();
             java.sql.PreparedStatement statement = conn.prepareStatement(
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
    public void testWordExists(){

        PostgresTransitionRepo repo = new PostgresTransitionRepo();

        boolean exists = repo.wordExists("fawfgjiobo");

        assertFalse(exists, "The word should not exist in an empty database");

        System.out.println("Word exists: " + exists);
    }
}