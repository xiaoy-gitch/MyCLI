package com.paicli.rag;

import com.huaban.analysis.jieba.JiebaSegmenter;
import com.paicli.util.JiebaSegmenterFactory;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RAG 查询分词器。
 *
 * 目标不是做复杂 NLP，而是把自然语言问题里的“代码关键词”尽量保留下来，
 * 例如类名、方法名、ReAct、Agent、index、memory 等，用于混合检索加权。
 * 把用户输入的问题拆成有价值的关键词，保留代码相关词（类名、方法名、技术名词等），
 * 过滤掉无意义的自然语言词，用于后面的关键词检索和混合排序。
 */
final class RagQueryTokenizer {
    private static final JiebaSegmenter SEGMENTER = JiebaSegmenterFactory.createSilently();
    //专门提取代码里的英文标识，因为Jieba可能处理不好英文单词
    private static final Pattern ASCII_TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_.$-]{1,}");

    private RagQueryTokenizer() {
    }

    static Set<String> tokenize(String query) {
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        /**
         * 为什么用：
         * LinkedHashSet？
         * 二个特点：去重，保持顺序
         */
        if (query == null || query.isBlank()) {
            return tokens;
        }
        //中文分词
        String normalized = query.trim();
        List<String> words = SEGMENTER.sentenceProcess(normalized);
        for (String word : words) {
            String token = word.trim();
            if (isUsefulToken(token)) {
                tokens.add(token);
            }
        }
        //英文代码token
        Matcher matcher = ASCII_TOKEN.matcher(normalized);
        while (matcher.find()) {
            String token = matcher.group();
            //过滤无意义词
            if (isUsefulToken(token)) {
                tokens.add(token);
            }
        }

        return tokens;
    }

    private static boolean isUsefulToken(String token) {
        if (token == null) {
            return false;
        }

        String normalized = token.trim();
        if (normalized.length() < 2) {
            return false;
        }

        String lower = normalized.toLowerCase(Locale.ROOT);
        boolean stopword = switch (lower) {
            case "怎么", "如何", "什么", "哪些", "一下", "实现", "的是", "一个", "可以", "这里", "那里" -> true;
            default -> false;
        };
        return !stopword && isMeaningful(normalized);
    }

    private static boolean isMeaningful(String token) {
        boolean hasHan = token.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
        boolean hasAsciiWord = token.codePoints().anyMatch(Character::isLetterOrDigit);
        return hasHan || hasAsciiWord;
    }
}
