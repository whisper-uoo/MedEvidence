package org.medevidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
final class EvidenceEngine {
    private static final Pattern INLINE_PMID = Pattern.compile("(?i)\\bPMID\\s*[:：]?\\s*([0-9]+)");
    private final ModelClient model;
    private final int candidateLimit;
    record Source(String pmid, String title, String abstractText, List<String> quotes) {
        Source(String pmid, String title, String abstractText) {
            this(pmid, title, abstractText, quoteCandidates(abstractText));
        }
    }
    record Evidence(String pmid, String studyDesign, String finding, String limitation, String quote,
                    String population, String objective, String interpretation) {}
    record Support(String pmid, String quote) {}
    record Point(String text, List<String> pmids, List<Support> supportingQuotes) {
        Point(String text, List<String> pmids) { this(text, pmids, List.of()); }
    }
    record Review(List<Evidence> evidence, List<Point> findings, List<Point> differences, List<Point> limitations,
                  List<String> missingAbstractPmids, String question, List<Point> agreement, List<Point> conclusion,
                  List<Article> references, List<String> qualityWarnings) {
        Review(List<Evidence> evidence, List<Point> findings, List<Point> differences, List<Point> limitations,
               List<String> missingAbstractPmids, String question, List<Point> agreement, List<Point> conclusion,
               List<Article> references) {
            this(evidence, findings, differences, limitations, missingAbstractPmids, question, agreement,
                conclusion, references, List.of());
        }
    }
    record Claim(String id, String text, List<String> pmids) {}
    private static final List<String> EVIDENCE_FIELDS = List.of("population", "objective", "studyDesign", "finding", "limitation", "interpretation");

    EvidenceEngine(ModelClient model, @org.springframework.beans.factory.annotation.Value("${ai.rerank-limit:20}") int candidateLimit) {
        this.model = model;
        if (candidateLimit < 1 || candidateLimit > 50) throw new IllegalArgumentException("AI_RERANK_LIMIT must be 1–50");
        this.candidateLimit = candidateLimit;
    }

    List<Bm25.Ranked> rerank(String question, List<Bm25.Ranked> ranked) {
        var candidates = ranked.stream().limit(candidateLimit).toList();
        JsonNode scores = model.ask("""
            给每个输入文献按其标题和摘要与研究问题的相关性打 0–100 整数分，并用中文说明研究对象、因素和结局与问题的匹配或缺口。
            分数只衡量相关性。每个给定 PMID 恰好出现一次。结构为
            {"scores":[{"pmid":"输入 PMID","score":0,"reason":"相关性理由"}]}。
            """, Map.of("question", question, "articles", candidates.stream()
                .map(item -> source(item.article(), 2400)).toList())).path("scores");
        var byId = candidates.stream().collect(Collectors.toMap(item -> item.article().pmid(), Function.identity()));
        var sorted = new ArrayList<Bm25.Ranked>();
        if (!scores.isArray() || scores.size() != candidates.size()) throw ModelClient.invalid();
        for (var item : scores) {
            var base = byId.remove(required(item, "pmid", 12));
            var score = item.path("score");
            if (base == null || !score.isIntegralNumber() || !score.canConvertToInt()
                || score.intValue() < 0 || score.intValue() > 100) throw ModelClient.invalid();
            sorted.add(new Bm25.Ranked(base.article(), base.bm25(), score.intValue(), checkedText(item, "reason", 500, Set.of(base.article().pmid()))));
        }
        sorted.sort(Comparator.comparingInt(Bm25.Ranked::semanticScore).reversed()
            .thenComparing(Comparator.comparingDouble(Bm25.Ranked::bm25).reversed()));
        sorted.addAll(ranked.subList(candidates.size(), ranked.size()));
        return sorted;
    }

    Review review(String question, List<Article> articles) {
        return review(question, articles, java.time.Duration.ofSeconds(140));
    }

    Review review(String question, List<Article> articles, java.time.Duration budget) {
        long deadline = System.nanoTime() + Math.max(0L, Math.min(budget.toNanos(), java.time.Duration.ofSeconds(140).toNanos()));
        var sources = articles.stream().filter(a -> a.abstractText() != null).map(a -> source(a, 6000)).toList();
        if (sources.isEmpty()) {
            throw new SearchProblem(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                "NO_ABSTRACTS", "所选文献均无摘要，无法提取证据。");
        }
        JsonNode extracted = askReview(deadline, """
            对每篇摘要独立提取证据。仅依据提供的摘要，使用中文描述研究对象、研究目的、研究方法、作者报告的发现、局限和模型解读。
            未报告的内容使用“摘要未提供”，相关性只能描述为相关性。将作者报告的发现与模型解释分列。
            interpretation 仅说明证据的适用范围和无法判断之处，不补写机制、临床建议或摘要未给出的推断。
            未随机分组的比较不得标为随机试验；未检出显著差异不得改写成“证明无影响”。
            摘要提到行为学无差异而生理指标有差异时必须分别报告，禁止自行解释为代偿机制。
            每篇文献包含 quotes 原文片段数组。选择最支持主要发现的一个片段，用 quoteId 返回其从 0 开始的整数索引。
            不要返回 quote 文本。后端将按索引取得原文，禁止改写或组合原文。
            limitation 仅记录摘要明确报告的局限，否则填“摘要未提供”；推测的样本量或外推局限只可写入 interpretation。
            每个输入 PMID 恰好出现一次。
            {"evidence":[{"pmid":"输入 PMID","population":"研究对象","objective":"目的","studyDesign":"研究方法","finding":"作者报告的发现","limitation":"局限","interpretation":"模型解读","quoteId":0}]}
            """, Map.of("question", question, "articles", sources)).path("evidence");
        var evidence = validateEvidence(extracted, sources);
        JsonNode synthesis = askReview(deadline, """
            只依据输入结构化证据撰写中文综述。每条陈述都列出支持它的输入 PMID，绝不能补写摘要未报告的事实。
            输入只包含提取字段和原摘要，请用原摘要复核每项提取，排除没有原文支持的解释。
            明确区分观察关联与因果，未检出显著差异只表示本研究未检出，不能证明没有影响。
            对研究对象、设计、环境和终点不同的结果，只描述差异与可比性限制，不能据此称为“证据冲突”。
            禁止添加原摘要未明确报告的机制、代偿性变化、临床建议或因果断言。
            limitations 区分“作者明确报告的局限”和“本综述的可比性或摘要信息不足”，不得冒称为作者报告。
            conclusion 优先写明现有摘要可支持的有限结论，无法回答研究问题时直接说明证据不足。
            无法比较时留空。有结论时说明适用范围；证据不足时说明原因。使用纯文本，引用只放 pmids 字段。
            所有章节均为相同结构的对象数组，每个对象必须包含 text、pmids 和 supports。
            supports 为 [{"pmid":"输入 PMID","quoteId":0}]，为每个引用 PMID 选择支持本条陈述的原文完整句索引；同篇可选择多句，但不要重复同一个索引。
            仅引用与本条陈述直接相关的句子，禁止选择仅介绍研究目的或方法的句子来支持研究发现。
            一条只写一个可以由引句直接支持的有限结论；找不到直接支持时删除该条，不要补写机制或扩大结论。
            PMID 必须保持字符串类型，哪怕仅含数字。不要返回纯字符串数组或单个对象。无内容的章节用 []。
            {"findings":[{"text":"发现","pmids":["输入 PMID"],"supports":[{"pmid":"输入 PMID","quoteId":0}]}],
             "agreement":[{"text":"可比研究的一致性","pmids":["输入 PMID"],"supports":[{"pmid":"输入 PMID","quoteId":0}]}],
             "differences":[{"text":"研究间差异与可比性","pmids":["输入 PMID"],"supports":[{"pmid":"输入 PMID","quoteId":0}]}],
             "limitations":[{"text":"信息缺失或适用范围","pmids":["输入 PMID"],"supports":[{"pmid":"输入 PMID","quoteId":0}]}],
             "conclusion":[{"text":"有限结论","pmids":["输入 PMID"],"supports":[{"pmid":"输入 PMID","quoteId":0}]}]}
            """, Map.of("question", question, "evidence", synthesisEvidence(evidence, sources)));
        var groundingWarnings = new ArrayList<String>();
        var draft = new Review(evidence, reviewSection(synthesis, "findings", sources, groundingWarnings),
            reviewSection(synthesis, "differences", sources, groundingWarnings), reviewSection(synthesis, "limitations", sources, groundingWarnings),
            articles.stream().filter(a -> a.abstractText() == null).map(Article::pmid).toList(),
            question, reviewSection(synthesis, "agreement", sources, groundingWarnings), reviewSection(synthesis, "conclusion", sources, groundingWarnings),
            List.copyOf(articles), List.copyOf(groundingWarnings));
        var claims = auditClaims(draft);
        JsonNode checks = askReview(deadline, """
            你是严格的摘要证据核查器。对每条 claims 独立对照对应 PMID 的原摘要，逐条返回 supported 布尔值。
            仅当该条全部实质信息可由原摘要直接支持时为 true；部分支持、不确定、信息缺失、自行补充均为 false。
            特别拒绝摘要未说明的平原/海拔/慢性时长、样本较小的主观评价、代偿或处理负荷机制、未经验证的因果、
            将未检出显著差异改写成无效应、将行为学无差异改写成记忆能力已下降，以及擅自判定证据等级。
            作者明确结论应标明作者报告；综述自己的可比性限制必须标为本综述判断且由对象/方法/终点差异支持。
            “摘要未提供”或无法判断类表述，若摘要确实未说明，则可通过。核查全部字段和章节，不生成或修改结论。
            每个输入 id 恰好出现一次，不得添加 id。只返回 {"checks":[{"id":"输入 id","supported":true}]}。
            """, Map.of("claims", claims, "sources", sources)).path("checks");
        return applyAudit(draft, checks);
    }

    private JsonNode askReview(long deadline, String instructions, Object input) {
        return model.ask(instructions, input, java.time.Duration.ofNanos(deadline - System.nanoTime()));
    }

    static List<Map<String, Object>> synthesisEvidence(List<Evidence> evidence, List<Source> sources) {
        var abstracts = sources.stream().collect(Collectors.toMap(Source::pmid, Source::abstractText));
        return evidence.stream().map(item -> Map.<String, Object>of(
            "pmid", item.pmid(), "population", item.population(), "objective", item.objective(),
            "studyDesign", item.studyDesign(), "finding", item.finding(), "limitation", item.limitation(),
            "quote", item.quote(), "abstractText", abstracts.get(item.pmid()),
            "quotes", quoteCandidates(abstracts.get(item.pmid())))).toList();
    }

    static List<Evidence> validateEvidence(JsonNode rows, List<Source> sources) {
        if (!rows.isArray() || rows.size() != sources.size()) throw ModelClient.invalid();
        var byId = sources.stream().collect(Collectors.toMap(Source::pmid, Function.identity()));
        var result = new ArrayList<Evidence>();
        for (var row : rows) {
            String id = required(row, "pmid", 12);
            var source = byId.remove(id);
            if (source == null) throw ModelClient.invalid();
            String quote;
            if (row.has("quoteId")) {
                var index = row.path("quoteId");
                if (!index.isIntegralNumber() || !index.canConvertToInt() || index.intValue() < 0
                    || index.intValue() >= source.quotes().size()) throw ModelClient.invalid();
                quote = source.quotes().get(index.intValue());
            } else {
                // Validate previously supported quote text with the same exact-source requirement.
                quote = required(row, "quote", 600);
                if (!source.abstractText().contains(quote)) throw ModelClient.invalid();
            }
            var allowed = Set.of(id);
            result.add(new Evidence(id, checkedText(row, "studyDesign", 600, allowed),
                checkedText(row, "finding", 1000, allowed), checkedText(row, "limitation", 1000, allowed), quote,
                checkedText(row, "population", 600, allowed), checkedText(row, "objective", 600, allowed),
                checkedText(row, "interpretation", 800, allowed)));
        }
        return List.copyOf(result);
    }

    static List<Point> reviewSection(JsonNode synthesis, String section, List<Source> sources, List<String> warnings) {
        JsonNode rows = synthesis.path(section);
        if (!rows.isArray() || rows.size() > 12) throw schemaInvalid("section_structure");
        var result = new ArrayList<Point>();
        int removed = 0;
        for (JsonNode row : rows) {
            try {
                var singleton = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode().add(row);
                result.addAll(groundedPoints(singleton, sources));
            } catch (SearchProblem invalid) {
                if (!invalid.code.equals("AI_INVALID_RESPONSE")) throw invalid;
                removed++;
            }
        }
        if (removed > 0) warnings.add("章节 " + section + " 有 " + removed + " 条陈述缺少合法原文依据，已剔除。请核对摘要，结果可能不完整。");
        return List.copyOf(result);
    }

    static List<Point> groundedPoints(JsonNode rows, List<Source> sources) {
        var byId = sources.stream().collect(Collectors.toMap(Source::pmid, Function.identity()));
        var parsed = points(rows, byId.keySet());
        var result = new ArrayList<Point>();
        for (int i = 0; i < parsed.size(); i++) {
            Point point = parsed.get(i);
            JsonNode supports = rows.get(i).path("supports");
            if (!supports.isArray() || supports.size() < point.pmids().size() || supports.size() > point.pmids().size() * 4) throw schemaInvalid("support_count");
            var remaining = new HashSet<>(point.pmids());
            var seen = new HashSet<String>();
            var quotes = new ArrayList<Support>();
            for (JsonNode support : supports) {
                String id = required(support, "pmid", 12);
                if (!point.pmids().contains(id)) throw schemaInvalid("support_pmid");
                remaining.remove(id);
                JsonNode index = support.path("quoteId");
                var source = byId.get(id);
                if (!index.isIntegralNumber() || !index.canConvertToInt() || index.intValue() < 0
                    || index.intValue() >= source.quotes().size()) throw schemaInvalid("support_index");
                if (!seen.add(id + ":" + index.intValue())) throw schemaInvalid("duplicate_support");
                quotes.add(new Support(id, source.quotes().get(index.intValue())));
            }
            if (!remaining.isEmpty()) throw schemaInvalid("missing_support");
            result.add(new Point(point.text(), point.pmids(), List.copyOf(quotes)));
        }
        return List.copyOf(result);
    }

    static List<Point> points(JsonNode rows, Set<String> allowed) {
        if (!rows.isArray() || rows.size() > 12) throw schemaInvalid("section_structure");
        var result = new ArrayList<Point>();
        for (var row : rows) {
            var ids = row.path("pmids");
            if (!ids.isArray() || ids.isEmpty() || ids.size() > allowed.size()) throw schemaInvalid("citation_count");
            var citations = new LinkedHashSet<String>();
            for (var id : ids) {
                if (!id.isTextual() || !allowed.contains(id.asText()) || !citations.add(id.asText())) {
                    throw schemaInvalid("citation_pmid");
                }
            }
            result.add(new Point(checkedText(row, "text", 1200, citations), List.copyOf(citations)));
        }
        return List.copyOf(result);
    }

    private static String checkedText(JsonNode node, String key, int max, Set<String> allowed) {
        String value = required(node, key, max);
        if (INLINE_PMID.matcher(value).results().anyMatch(match -> !allowed.contains(match.group(1)))) {
            throw ModelClient.invalid();
        }
        return value;
    }

    static String required(JsonNode node, String key, int max) {
        var value = node.path(key);
        if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > max) {
            throw schemaInvalid("required_text_" + key);
        }
        return value.asText();
    }

    static List<Claim> auditClaims(Review review) {
        var claims = new ArrayList<Claim>();
        for (var evidence : review.evidence()) {
            for (String field : EVIDENCE_FIELDS) {
                claims.add(new Claim("e:" + evidence.pmid() + ":" + field,
                    evidenceValue(evidence, field), List.of(evidence.pmid())));
            }
        }
        for (var entry : sections(review).entrySet()) {
            for (int i = 0; i < entry.getValue().size(); i++) {
                Point point = entry.getValue().get(i);
                claims.add(new Claim("p:" + entry.getKey() + ":" + i, point.text(), point.pmids()));
            }
        }
        return List.copyOf(claims);
    }

    static Review applyAudit(Review draft, JsonNode rows) {
        var claims = auditClaims(draft);
        if (!rows.isArray() || rows.size() != claims.size()) throw schemaInvalid("audit_count");
        var remaining = claims.stream().map(Claim::id).collect(Collectors.toSet());
        var rejected = new HashSet<String>();
        for (JsonNode row : rows) {
            String id = required(row, "id", 100);
            if (!remaining.remove(id) || !row.path("supported").isBoolean()) throw schemaInvalid("audit_id_or_flag");
            if (!row.path("supported").booleanValue()) rejected.add(id);
        }
        // A narrow, conservative safeguard complements the fallible model audit.
        // Review publication type alone cannot establish a causal effect.
        var reviewIds = draft.references().stream().filter(article -> article.publicationTypes() != null
            && article.publicationTypes().stream().anyMatch(type -> type.equalsIgnoreCase("Review")))
            .map(Article::pmid).collect(Collectors.toSet());
        int causalWarnings = 0;
        var causal = Pattern.compile("(?:会|可|能够|可以)(?:导致|引起|造成)|导致了|引起了|造成了");
        for (Claim claim : claims) {
            if (claim.pmids().stream().anyMatch(reviewIds::contains) && causal.matcher(claim.text()).find()) {
                if (rejected.add(claim.id())) causalWarnings++;
            }
        }
        var evidence = draft.evidence().stream().map(item -> new Evidence(item.pmid(),
            auditedValue(item, "studyDesign", rejected), auditedValue(item, "finding", rejected),
            auditedValue(item, "limitation", rejected), item.quote(), auditedValue(item, "population", rejected),
            auditedValue(item, "objective", rejected), auditedValue(item, "interpretation", rejected))).toList();
        var sections = sections(draft);
        var filtered = new HashMap<String, List<Point>>();
        for (var entry : sections.entrySet()) {
            var points = new ArrayList<Point>();
            for (int i = 0; i < entry.getValue().size(); i++) {
                if (!rejected.contains("p:" + entry.getKey() + ":" + i)) points.add(entry.getValue().get(i));
            }
            filtered.put(entry.getKey(), List.copyOf(points));
        }
        long fields = rejected.stream().filter(id -> id.startsWith("e:")).count();
        var warnings = new ArrayList<String>(draft.qualityWarnings());
        if (causalWarnings > 0) warnings.add("已按保守规则隐藏 " + causalWarnings + " 项含综述来源因果措辞的内容；这不代表对原论文因果结论的判定，请人工核查。");
        warnings.add("已执行模型摘要一致性复核；自动复核仍可能漏判，所有陈述须人工核查。");
        if (!rejected.isEmpty()) warnings.add("自动复核未通过：已隐藏 " + fields + " 个提取字段、剔除 "
            + (rejected.size() - fields) + " 条综述陈述。结果可能不完整，请核对原始摘要。");
        return new Review(evidence, filtered.get("findings"), filtered.get("differences"), filtered.get("limitations"),
            draft.missingAbstractPmids(), draft.question(), filtered.get("agreement"), filtered.get("conclusion"),
            draft.references(), List.copyOf(warnings));
    }

    private static Map<String, List<Point>> sections(Review review) {
        var result = new LinkedHashMap<String, List<Point>>();
        result.put("findings", review.findings()); result.put("agreement", review.agreement());
        result.put("differences", review.differences()); result.put("limitations", review.limitations());
        result.put("conclusion", review.conclusion());
        return result;
    }

    private static String auditedValue(Evidence evidence, String field, Set<String> rejected) {
        return rejected.contains("e:" + evidence.pmid() + ":" + field)
            ? "自动核查未通过，请核对原始摘要" : evidenceValue(evidence, field);
    }

    private static String evidenceValue(Evidence e, String field) {
        return switch (field) {
            case "population" -> e.population(); case "objective" -> e.objective();
            case "studyDesign" -> e.studyDesign(); case "finding" -> e.finding();
            case "limitation" -> e.limitation(); case "interpretation" -> e.interpretation();
            default -> throw new IllegalArgumentException("Unknown evidence field");
        };
    }

    private static SearchProblem schemaInvalid(String reason) {
        // Fixed schema labels only: never log model text, source abstracts or credentials.
        org.slf4j.LoggerFactory.getLogger(EvidenceEngine.class).warn("Model evidence schema rejected: {}", reason);
        return ModelClient.invalid();
    }

    private static List<String> quoteCandidates(String abstractText) {
        if (abstractText == null || abstractText.isBlank()) return List.of();
        var candidates = new ArrayList<String>();
        for (String paragraph : abstractText.split("\n+")) {
            for (String sentence : paragraph.split("(?<=[.!?])\\s+")) {
                // Preserve complete sentences: fixed-size fragments can lose the reported result.
                if (!sentence.isBlank()) candidates.add(sentence.strip());
            }
        }
        return List.copyOf(candidates);
    }

    private Source source(Article article, int max) {
        String summary = article.abstractText();
        if (summary != null && summary.length() > max) summary = summary.substring(0, max);
        return new Source(article.pmid(), article.title(), summary);
    }
}
