package org.medevidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EvidenceEngineTest {
    private final ObjectMapper json = new ObjectMapper();

    private Article article(String id, String title, String summary) {
        return new Article(id, title, summary, List.of(), null, null, null, null);
    }

    @Test
    void ranksTitleAndAbstractAndHandlesMissingFields() {
        var ranked = Bm25.rank("asthma[Title/Abstract]", List.of(
            article("1", "Editorial", null), article("2", "Asthma", "Asthma cohort")));
        assertEquals("2", ranked.get(0).article().pmid());
        assertTrue(ranked.get(0).bm25() > 0);
        assertEquals(0, ranked.get(1).bm25());
    }

    @Test
    void validatesSemanticScoresAgainstCandidateSet() throws Exception {
        var model = mock(ModelClient.class);
        var engine = new EvidenceEngine(model, 20);
        var ranked = Bm25.rank("asthma", List.of(article("1", "Asthma", null), article("2", "Other", null)));
        when(model.ask(anyString(), any())).thenReturn(json.readTree("""
            {"scores":[{"pmid":"2","score":90,"reason":"relevant"},{"pmid":"1","score":10,"reason":"weak"}]}
            """), json.readTree("""
            {"scores":[{"pmid":"9","score":90,"reason":"unknown"},{"pmid":"1","score":10,"reason":"weak"}]}
            """));
        assertEquals("2", engine.rerank("asthma", ranked).get(0).article().pmid());
        assertEquals("AI_INVALID_RESPONSE", assertThrows(SearchProblem.class, () -> engine.rerank("asthma", ranked)).code);
        when(model.ask(anyString(), any())).thenReturn(json.readTree("""
            {"scores":[{"pmid":"2","score":90,"reason":"first"},{"pmid":"2","score":50,"reason":"duplicate"}]}
            """));
        assertEquals("AI_INVALID_RESPONSE", assertThrows(SearchProblem.class, () -> engine.rerank("asthma", ranked)).code);
    }

    @Test
    void extractionRequiresVerbatimQuoteAndKnownId() throws Exception {
        var sources = List.of(new EvidenceEngine.Source("1", "Title", "An exact test fixture."));
        var rows = """
            [{"pmid":"1","population":"摘要未提供","objective":"Test","interpretation":"无法判断","studyDesign":"Test","finding":"Test","limitation":"Test","quote":"exact test fixture"}]
            """;
        assertEquals("1", EvidenceEngine.validateEvidence(json.readTree(rows), sources).get(0).pmid());
        assertThrows(SearchProblem.class, () ->
            EvidenceEngine.validateEvidence(json.readTree(rows.replace("exact", "invented")), sources));
        assertThrows(SearchProblem.class, () ->
            EvidenceEngine.validateEvidence(json.readTree(rows.replace("\"1\"", "\"2\"")), sources));
    }

    @Test
    void quoteIndexPreservesOriginalUnicodeAndRejectsInvalidReferences() throws Exception {
        var sources = List.of(new EvidenceEngine.Source("1", "Title", "A narrow\u2009space remains exact."));
        String row = """
            [{"pmid":"1","population":"摘要未提供","objective":"Test","interpretation":"无法判断",
              "studyDesign":"Test","finding":"Test","limitation":"摘要未提供","quoteId":0}]
            """;
        assertEquals(sources.get(0).abstractText(),
            EvidenceEngine.validateEvidence(json.readTree(row), sources).get(0).quote());
        assertThrows(SearchProblem.class, () ->
            EvidenceEngine.validateEvidence(json.readTree(row.replace(":0", ":99")), sources));
    }

    @Test
    void synthesisUsesOriginalAbstractAndExcludesModelInterpretation() {
        var source = new EvidenceEngine.Source("1", "Title", "Original reported result.");
        var evidence = new EvidenceEngine.Evidence("1", "Method", "Reported result", "摘要未提供",
            "Original reported result.", "Adults", "Objective", "Unverified interpretation");
        var input = EvidenceEngine.synthesisEvidence(List.of(evidence), List.of(source)).get(0);
        assertEquals(source.abstractText(), input.get("abstractText"));
        assertEquals(evidence.finding(), input.get("finding"));
        assertFalse(input.containsKey("interpretation"));
        assertFalse(input.containsValue("Unverified interpretation"));
    }

    @Test
    void synthesisRequiresExactSourceSupportForEveryCitation() throws Exception {
        var sources = List.of(new EvidenceEngine.Source("1", "Title", "First result. Second result."));
        String row = "[{\"text\":\"Result\",\"pmids\":[\"1\"],\"supports\":[{\"pmid\":\"1\",\"quoteId\":1}]}]";
        assertEquals("Second result.", EvidenceEngine.groundedPoints(json.readTree(row), sources)
            .get(0).supportingQuotes().get(0).quote());
        for (String invalid : List.of(row.replace(":1}", ":99}"), row.replace("\"pmid\":\"1\"", "\"pmid\":\"9\""),
                row.replace("[{\"pmid\":\"1\",\"quoteId\":1}]", "[]"))) {
            assertThrows(SearchProblem.class, () -> EvidenceEngine.groundedPoints(json.readTree(invalid), sources));
        }
    }

    @Test
    void quoteCandidatesPreserveLongCompleteSentences() {
        String sentence = "A reported finding " + "with context ".repeat(30) + "remains intact.";
        var source = new EvidenceEngine.Source("1", "Title", sentence);
        assertEquals(List.of(sentence), source.quotes());
    }

    @Test
    void auditRemovesUnsupportedClaimsAndRequiresCompleteUniqueDecisions() throws Exception {
        var evidence = new EvidenceEngine.Evidence("1", "Reported method", "Unsupported mechanism", "摘要未提供",
            "Reported result.", "Adults", "Objective", "无法判断");
        var draft = new EvidenceEngine.Review(List.of(evidence), List.of(new EvidenceEngine.Point("Unsupported conclusion", List.of("1"))),
            List.of(), List.of(), List.of(), "Question", List.of(), List.of(), List.of());
        var checks = json.createArrayNode();
        for (var claim : EvidenceEngine.auditClaims(draft)) {
            checks.addObject().put("id", claim.id()).put("supported", !claim.id().endsWith(":finding") && !claim.id().startsWith("p:"));
        }
        var audited = EvidenceEngine.applyAudit(draft, checks);
        assertTrue(audited.findings().isEmpty());
        assertEquals("自动核查未通过，请核对原始摘要", audited.evidence().get(0).finding());
        assertEquals("Reported method", audited.evidence().get(0).studyDesign());
        assertEquals(2, audited.qualityWarnings().size());
        var missing = checks.deepCopy(); missing.remove(0);
        assertThrows(SearchProblem.class, () -> EvidenceEngine.applyAudit(draft, missing));
        var duplicate = checks.deepCopy(); duplicate.set(0, duplicate.get(1));
        assertThrows(SearchProblem.class, () -> EvidenceEngine.applyAudit(draft, duplicate));
        var unknown = checks.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode) unknown.get(0)).put("id", "unknown");
        assertThrows(SearchProblem.class, () -> EvidenceEngine.applyAudit(draft, unknown));
    }

    @Test
    void permitsDistinctSupportingSentencesFromOneSource() throws Exception {
        var sources = List.of(new EvidenceEngine.Source("1", "Title", "One result. Another result."));
        var row = json.readTree("[{\"text\":\"Combined result\",\"pmids\":[\"1\"],\"supports\":[{\"pmid\":\"1\",\"quoteId\":0},{\"pmid\":\"1\",\"quoteId\":1}]}]");
        assertEquals(2, EvidenceEngine.groundedPoints(row, sources).get(0).supportingQuotes().size());
        var repeated = row.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode) repeated.get(0).path("supports").get(1)).put("quoteId",0);
        assertThrows(SearchProblem.class, () -> EvidenceEngine.groundedPoints(repeated, sources));
    }

    @Test
    void reviewDiscardsUnsupportedRowsWithoutPublishingThem() throws Exception {
        var sources = List.of(new EvidenceEngine.Source("1", "Title", "Reported result."));
        var synthesis = json.readTree("{\"findings\":[{\"text\":\"Unbacked claim\",\"pmids\":[\"1\"],\"supports\":[]},{\"text\":\"Reported result\",\"pmids\":[\"1\"],\"supports\":[{\"pmid\":\"1\",\"quoteId\":0}]}]}");
        var warnings = new ArrayList<String>();
        var kept = EvidenceEngine.reviewSection(synthesis, "findings", sources, warnings);
        assertEquals(1, kept.size());
        assertEquals("Reported result", kept.get(0).text());
        assertTrue(warnings.get(0).contains("1 条"));
    }

    @Test
    void reviewCausalWordingIsConservativelyHiddenEvenWhenModelApproves() {
        var evidence = new EvidenceEngine.Evidence("1", "Review", "因素会导致结局变化", "摘要未提供", "Fixture.", "Fixture", "Fixture", "无法判断");
        var reference = new Article("1", "Fixture", "Fixture.", List.of(), null, null, null, null, List.of("Review"));
        var draft = new EvidenceEngine.Review(List.of(evidence), List.of(new EvidenceEngine.Point("因素会导致结局变化", List.of("1"))),
            List.of(), List.of(), List.of(), "Fixture", List.of(), List.of(), List.of(reference));
        var checks = json.createArrayNode();
        for (var claim : EvidenceEngine.auditClaims(draft)) checks.addObject().put("id", claim.id()).put("supported", true);
        var result = EvidenceEngine.applyAudit(draft, checks);
        assertTrue(result.findings().isEmpty());
        assertEquals("自动核查未通过，请核对原始摘要", result.evidence().get(0).finding());
        assertTrue(result.qualityWarnings().stream().anyMatch(message -> message.contains("保守规则")));
    }

    @Test
    void synthesisRequiresAllowedNonemptyCitations() throws Exception {
        assertEquals(List.of("1"), EvidenceEngine.points(
            json.readTree("[{\"text\":\"Test\",\"pmids\":[\"1\"]}]"), Set.of("1")).get(0).pmids());
        assertThrows(SearchProblem.class, () -> EvidenceEngine.points(
            json.readTree("[{\"text\":\"PMID 999\",\"pmids\":[\"1\"]}]"), Set.of("1")));
        assertThrows(SearchProblem.class, () -> EvidenceEngine.points(
            json.readTree("[{\"text\":\"Test\",\"pmids\":[\"2\"]}]"), Set.of("1")));
        assertThrows(SearchProblem.class, () -> EvidenceEngine.points(
            json.readTree("[{\"text\":\"Test\",\"pmids\":[]}]"), Set.of("1")));
    }
}
