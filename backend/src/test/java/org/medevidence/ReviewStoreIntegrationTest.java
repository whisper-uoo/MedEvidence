package org.medevidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in: run only against a dedicated, already-migrated test database. Never use production. */
@EnabledIfEnvironmentVariable(named = "MEDEVIDENCE_TEST_DB_URL", matches = ".+")
class ReviewStoreIntegrationTest {
    private final String url = System.getenv("MEDEVIDENCE_TEST_DB_URL");
    private final String user = System.getenv("MEDEVIDENCE_TEST_DB_USER");
    private final String password = System.getenv("MEDEVIDENCE_TEST_DB_PASSWORD");
    private ReviewStore store() { return new ReviewStore(url, user, password, new ObjectMapper()); }

    @Test
    void concurrentSubmitStartPollFinishDeduplicatesAndPersists() throws Exception {
        var store = store();
        var pool = Executors.newFixedThreadPool(8);
        var ids = new HashSet<String>();
        try {
            // Unique test fingerprints; no deletion or alteration of other task data.
            for (int round = 0; round < 20; round++) {
                String fingerprint = UUID.randomUUID().toString();
                var submissions = new ArrayList<Callable<ReviewStore.Submission>>();
                for (int i = 0; i < 8; i++) submissions.add(() -> store.submit(fingerprint, "Integration fixture", List.of("1")));
                var completed = pool.invokeAll(submissions);
                var batch = new ArrayList<ReviewStore.Submission>();
                for (var item : completed) batch.add(item.get());
                assertEquals(1, batch.stream().filter(ReviewStore.Submission::created).count());
                String id = batch.get(0).task().id();
                ids.add(id);
                assertTrue(batch.stream().allMatch(item -> item.task().id().equals(id)));
                var operations = new ArrayList<Callable<Boolean>>();
                for (int i = 0; i < 4; i++) operations.add(() -> store.start(id));
                for (int i = 0; i < 4; i++) operations.add(() -> { assertNotNull(store.get(id)); return false; });
                int started = 0;
                for (var item : pool.invokeAll(operations)) if (item.get()) started++;
                assertEquals(1, started);
                store.finish(id, "SUCCEEDED", "{\"verified\":true}", null, null);
                assertEquals("SUCCESS", store().get(id).state());
                assertTrue(store().get(id).result().path("verified").asBoolean());
                assertFalse(store.submit(fingerprint, "Integration fixture", List.of("1")).created());
            }
        } finally {
            pool.shutdownNow();
            try (var db = DriverManager.getConnection(url, user, password);
                 var sql = db.prepareStatement("DELETE FROM review_tasks WHERE id = ?")) {
                for (String id : ids) { sql.setString(1, id); sql.executeUpdate(); }
            }
        }
    }

    @Test
    void expiredRestartedAndFailedTasksCannotBeResurrected() throws Exception {
        var store = store();
        var task = store.submit(UUID.randomUUID().toString(), "Integration fixture", List.of("1")).task();
        try (var db = DriverManager.getConnection(url, user, password)) {
            assertTrue(store.start(task.id()));
            try (var sql = db.prepareStatement("UPDATE review_tasks SET deadline = TIMESTAMPADD(SECOND, -1, CURRENT_TIMESTAMP(6)) WHERE id = ?")) {
                sql.setString(1, task.id()); sql.executeUpdate();
            }
            assertEquals("TIMED_OUT", store().get(task.id()).state());
            store.finish(task.id(), "SUCCEEDED", "{}", null, null);
            assertEquals("TIMED_OUT", store.get(task.id()).state());
            assertFalse(store.start(task.id()));
            var retry = store.submit(UUID.randomUUID().toString(), "Integration fixture", List.of("1")).task();
            try {
                store.finish(retry.id(), "FAILED", null, "TEST_FAILURE", "Controlled test failure");
                assertEquals("TEST_FAILURE", store().get(retry.id()).errorCode());
                assertEquals("FAILED", store().get(retry.id()).state());
            } finally { delete(db, retry.id()); }
        } finally {
            try (var db = DriverManager.getConnection(url, user, password)) { delete(db, task.id()); }
        }
    }

    private void delete(Connection db, String id) throws SQLException {
        try (var sql = db.prepareStatement("DELETE FROM review_tasks WHERE id = ?")) {
            sql.setString(1, id); sql.executeUpdate();
        }
    }
}
