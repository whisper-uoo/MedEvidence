package org.medevidence;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Component
final class QueryAdapter {
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");
    private static final Map<String, String> TERMS = Map.ofEntries(
        Map.entry("2型糖尿病", "Diabetes Mellitus, Type 2"),
        Map.entry("二型糖尿病", "Diabetes Mellitus, Type 2"),
        Map.entry("1型糖尿病", "Diabetes Mellitus, Type 1"),
        Map.entry("糖尿病", "Diabetes Mellitus"),
        Map.entry("二甲双胍", "Metformin"),
        Map.entry("胰岛素", "Insulin"),
        Map.entry("胰岛素抵抗", "Insulin Resistance"),
        Map.entry("高血压", "Hypertension"),
        Map.entry("血压", "Blood Pressure"),
        Map.entry("血糖", "Blood Glucose"),
        Map.entry("血脂", "Lipids"),
        Map.entry("胆固醇", "Cholesterol"),
        Map.entry("他汀", "Hydroxymethylglutaryl-CoA Reductase Inhibitors"),
        Map.entry("阿司匹林", "Aspirin"),
        Map.entry("氯吡格雷", "Clopidogrel"),
        Map.entry("华法林", "Warfarin"),
        Map.entry("布洛芬", "Ibuprofen"),
        Map.entry("对乙酰氨基酚", "Acetaminophen"),
        Map.entry("抗生素", "Anti-Bacterial Agents"),
        Map.entry("心肌梗死", "Myocardial Infarction"),
        Map.entry("脑卒中", "Stroke"),
        Map.entry("卒中", "Stroke"),
        Map.entry("中风", "Stroke"),
        Map.entry("房颤", "Atrial Fibrillation"),
        Map.entry("血栓", "Thrombosis"),
        Map.entry("心力衰竭", "Heart Failure"),
        Map.entry("冠心病", "Coronary Artery Disease"),
        Map.entry("心血管疾病", "Cardiovascular Diseases"),
        Map.entry("心脏病", "Heart Diseases"),
        Map.entry("肥胖", "Obesity"),
        Map.entry("超重", "Overweight"),
        Map.entry("代谢综合征", "Metabolic Syndrome"),
        Map.entry("减重", "Weight Loss"),
        Map.entry("哮喘", "Asthma"),
        Map.entry("吸入糖皮质激素", "Inhaled Corticosteroids"),
        Map.entry("糖化血红蛋白", "Glycated Hemoglobin"),
        Map.entry("糖化血红蛋白水平", "Glycated Hemoglobin"),
        Map.entry("患病风险", "Disease Risk"),
        Map.entry("死亡率", "Mortality"),
        Map.entry("发病率", "Incidence"),
        Map.entry("生存率", "Survival Rate"),
        Map.entry("预后", "Prognosis"),
        Map.entry("生活质量", "Quality of Life"),
        Map.entry("不良反应", "Drug-Related Side Effects and Adverse Reactions"),
        Map.entry("乳腺癌", "Breast Neoplasms"),
        Map.entry("肺癌", "Lung Neoplasms"),
        Map.entry("癌症", "Neoplasms"),
        Map.entry("肿瘤", "Neoplasms"),
        Map.entry("慢性肾病", "Chronic Kidney Disease"),
        Map.entry("肾病", "Kidney Diseases"),
        Map.entry("肝病", "Liver Diseases"),
        Map.entry("抑郁症", "Depressive Disorder"),
        Map.entry("抑郁", "Depressive Disorder"),
        Map.entry("焦虑症", "Anxiety"),
        Map.entry("焦虑", "Anxiety"),
        Map.entry("失眠", "Sleep Initiation and Maintenance Disorders"),
        Map.entry("睡眠质量", "Sleep Quality"),
        Map.entry("睡眠不足", "Sleep Deprivation"),
        Map.entry("睡眠剥夺", "Sleep Deprivation"),
        Map.entry("认知功能", "Cognition"),
        Map.entry("认知障碍", "Cognitive Dysfunction"),
        Map.entry("痴呆", "Dementia"),
        Map.entry("阿尔茨海默病", "Alzheimer Disease"),
        Map.entry("偏头痛", "Migraine Disorders"),
        Map.entry("心理健康", "Mental Health"),
        Map.entry("压力", "Stress, Psychological"),
        Map.entry("骨折", "Fractures, Bone"),
        Map.entry("骨质疏松", "Osteoporosis"),
        Map.entry("关节炎", "Arthritis"),
        Map.entry("运动", "Exercise"),
        Map.entry("锻炼", "Exercise"),
        Map.entry("身体活动", "Exercise"),
        Map.entry("体力活动", "Exercise"),
        Map.entry("久坐", "Sedentary Behavior"),
        Map.entry("吸烟", "Smoking"),
        Map.entry("戒烟", "Smoking Cessation"),
        Map.entry("饮酒", "Alcohol Drinking"),
        Map.entry("饮食", "Diet"),
        Map.entry("地中海饮食", "Diet, Mediterranean"),
        Map.entry("维生素D", "Vitamin D"),
        Map.entry("鱼油", "Fish Oils"),
        Map.entry("益生菌", "Probiotics"),
        Map.entry("感染", "Infections"),
        Map.entry("肺炎", "Pneumonia"),
        Map.entry("新冠", "COVID-19"),
        Map.entry("疫苗", "Vaccines"),
        Map.entry("化疗", "Drug Therapy"),
        Map.entry("免疫治疗", "Immunotherapy"),
        Map.entry("手术", "Surgical Procedures, Operative"),
        Map.entry("空气污染", "Air Pollution"),
        Map.entry("成年人", "Adult"),
        Map.entry("成人", "Adult"),
        Map.entry("老年人", "Aged"),
        Map.entry("老年", "Aged"),
        Map.entry("青少年", "Adolescent"),
        Map.entry("儿童", "Child"),
        Map.entry("婴儿", "Infant"),
        Map.entry("孕妇", "Pregnant Women"),
        Map.entry("妊娠", "Pregnancy"),
        Map.entry("怀孕", "Pregnancy"),
        Map.entry("大学生", "Students"),
        Map.entry("记忆能力", "Memory"),
        Map.entry("记忆", "Memory"),
        Map.entry("人工智能", "Artificial Intelligence"),
        Map.entry("机器学习", "Machine Learning"),
        Map.entry("深度学习", "Deep Learning"),
        Map.entry("大语言模型", "Large Language Models")
    );
    private static final Map<String, String> SYNONYMS = Map.ofEntries(
        Map.entry("2型糖尿病", "\"type 2 diabetes\"[Title/Abstract] OR T2DM[Title/Abstract]"),
        Map.entry("二型糖尿病", "\"type 2 diabetes\"[Title/Abstract] OR T2DM[Title/Abstract]"),
        Map.entry("1型糖尿病", "\"type 1 diabetes\"[Title/Abstract] OR T1DM[Title/Abstract]"),
        Map.entry("大学生", "\"college students\"[Title/Abstract] OR \"university students\"[Title/Abstract]"),
        Map.entry("睡眠不足", "\"insufficient sleep\"[Title/Abstract] OR \"sleep restriction\"[Title/Abstract]"),
        Map.entry("记忆能力", "\"memory performance\"[Title/Abstract]"),
        Map.entry("糖化血红蛋白", "HbA1c[Title/Abstract]"),
        Map.entry("运动", "\"physical activity\"[Title/Abstract] OR exercise[Title/Abstract]"),
        Map.entry("锻炼", "\"physical activity\"[Title/Abstract] OR exercise[Title/Abstract]"),
        Map.entry("身体活动", "\"physical activity\"[Title/Abstract] OR exercise[Title/Abstract]"),
        Map.entry("体力活动", "\"physical activity\"[Title/Abstract] OR exercise[Title/Abstract]"),
        Map.entry("抑郁症", "depression[Title/Abstract] OR depressive[Title/Abstract]"),
        Map.entry("抑郁", "depression[Title/Abstract] OR depressive[Title/Abstract]"),
        Map.entry("焦虑症", "anxiety[Title/Abstract]"),
        Map.entry("焦虑", "anxiety[Title/Abstract]"),
        Map.entry("癌症", "cancer[Title/Abstract] OR neoplasm[Title/Abstract]"),
        Map.entry("肿瘤", "cancer[Title/Abstract] OR neoplasm[Title/Abstract]"),
        Map.entry("老年人", "\"older adults\"[Title/Abstract] OR elderly[Title/Abstract]"),
        Map.entry("老年", "\"older adults\"[Title/Abstract] OR elderly[Title/Abstract]"),
        Map.entry("儿童", "children[Title/Abstract] OR pediatric[Title/Abstract]"),
        Map.entry("青少年", "adolescents[Title/Abstract] OR youth[Title/Abstract]"),
        Map.entry("吸烟", "smoking[Title/Abstract]"),
        Map.entry("他汀", "statin[Title/Abstract] OR statins[Title/Abstract]"),
        Map.entry("疫苗", "vaccine[Title/Abstract] OR vaccination[Title/Abstract]"),
        Map.entry("失眠", "insomnia[Title/Abstract]"),
        Map.entry("睡眠质量", "\"sleep quality\"[Title/Abstract]"),
        Map.entry("认知功能", "\"cognitive function\"[Title/Abstract]"),
        Map.entry("减重", "\"weight loss\"[Title/Abstract]"),
        Map.entry("人工智能", "\"artificial intelligence\"[Title/Abstract]"),
        Map.entry("机器学习", "\"machine learning\"[Title/Abstract]"),
        Map.entry("深度学习", "\"deep learning\"[Title/Abstract]"),
        Map.entry("大语言模型", "\"large language model\"[Title/Abstract] OR \"large language models\"[Title/Abstract]"),
        Map.entry("免疫治疗", "immunotherapy[Title/Abstract]"),
        Map.entry("化疗", "chemotherapy[Title/Abstract]"),
        Map.entry("预后", "prognosis[Title/Abstract]")
    );
    private static final Pattern TOKENS = Pattern.compile(
        String.join("|", TERMS.keySet().stream()
            .sorted(java.util.Comparator.comparingInt(String::length).reversed()).toList())
        + "|随机对照试验|系统评价|是否|能否|可以|能够|影响|效果|疗效|治疗|降低|升高|增加|减少|改善|缓解|预防|导致|引发|相关|相关性|有关|关系|关联|风险|缺乏|不足|患者|人群|作用|什么|哪些|哪种|如何|怎样|多少|对于|用于|研究|比较|对比|优于|有效|安全性|剂量|长期|短期|应该|需要|建议|适合|水平|[的对在中有能是吗和与及或\\s\\p{P}？]"
    );

    String adapt(String question, String englishQuery) {
        validate(question);
        if (englishQuery != null && !englishQuery.isBlank()) {
            validate(englishQuery);
            if (HAN.matcher(englishQuery).find()) {
                throw new SearchProblem(BAD_REQUEST, "INVALID_QUERY", "补充检索词须使用英文。");
            }
            return validateEnglishSyntax(englishQuery.strip());
        }
        if (!HAN.matcher(question).find()) {
            return validateEnglishSyntax(question.strip());
        }

        var concepts = new LinkedHashSet<String>();
        String normalized = question.replaceAll("\\s+", "");
        var tokens = TOKENS.matcher(normalized);
        int end = 0;
        while (tokens.find()) {
            if (end != tokens.start()) {
                throw unsupported();
            }
            end = tokens.end();
            String term = TERMS.get(tokens.group());
            if (term != null) {
                String synonym = SYNONYMS.get(tokens.group());
                String mesh = tokens.group().equals("大学生") ? "" : "\"" + term + "\"[MeSH Terms] OR ";
                String text = tokens.group().equals("大学生") ? synonym
                    : mesh + "\"" + term + "\"[Title/Abstract]" + (synonym == null ? "" : " OR " + synonym);
                concepts.add("(" + text + ")");
            } else if (tokens.group().equals("随机对照试验")) {
                concepts.add("\"Randomized Controlled Trial\"[Publication Type]");
            } else if (tokens.group().equals("系统评价")) {
                concepts.add("\"Systematic Review\"[Publication Type]");
            }
        }
        if (end != normalized.length() || concepts.isEmpty()) {
            throw unsupported();
        }
        return String.join(" AND ", concepts);
    }

    private String validateEnglishSyntax(String query) {
        int groups = 0;
        boolean quoted = false;
        boolean field = false;
        for (int i = 0; i < query.length(); i++) {
            char next = query.charAt(i);
            if (next == '"' && !field) {
                quoted = !quoted;
            } else if (!quoted) {
                switch (next) {
                    case '[' -> {
                        if (field) throw malformedQuery();
                        field = true;
                    }
                    case ']' -> {
                        if (!field) throw malformedQuery();
                        field = false;
                    }
                    case '(' -> {
                        if (!field) groups++;
                    }
                    case ')' -> {
                        if (!field && --groups < 0) throw malformedQuery();
                    }
                    default -> { }
                }
            }
        }
        if (quoted || field || groups != 0) throw malformedQuery();
        return query;
    }

    private SearchProblem malformedQuery() {
        return new SearchProblem(BAD_REQUEST, "INVALID_QUERY", "检索式中的引号、括号或字段标签未成对闭合。");
    }

    private void validate(String value) {
        if (value == null || value.isBlank() || value.length() > 1000) {
            throw new SearchProblem(BAD_REQUEST, "INVALID_QUERY", "检索问题和补充检索词须为 1–1000 个字符。");
        }
    }

    private SearchProblem unsupported() {
        return new SearchProblem(BAD_REQUEST, "ENGLISH_QUERY_REQUIRED", "当前术语表无法覆盖该问题，请补充英文检索词。");
    }
}
