package com.campus.trading.common.sensitive;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class DfaSensitiveWordFilter {

    private volatile TrieNode root = new TrieNode();

    @Autowired
    public DfaSensitiveWordFilter() {
        reload(loadDefaultWords());
    }

    public DfaSensitiveWordFilter(Collection<String> words) {
        reload(words);
    }

    public void reload(Collection<String> words) {
        TrieNode newRoot = new TrieNode();
        if (words != null) {
            for (String raw : words) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String word = raw.trim().toLowerCase(Locale.ROOT);
                TrieNode current = newRoot;
                for (int i = 0; i < word.length(); i++) {
                    char ch = word.charAt(i);
                    if (isIgnoredSeparator(ch)) {
                        continue;
                    }
                    current = current.children.computeIfAbsent(ch, k -> new TrieNode());
                }
                if (current != newRoot) {
                    current.end = true;
                }
            }
        }
        this.root = newRoot;
    }

    public boolean containsSensitiveWord(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        TrieNode rootNode = this.root;
        String lower = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); i++) {
            if (matchLength(rootNode, lower, i) > 0) {
                return true;
            }
        }
        return false;
    }

    public String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        TrieNode rootNode = this.root;
        String lower = text.toLowerCase(Locale.ROOT);
        char[] chars = text.toCharArray();
        int i = 0;
        while (i < lower.length()) {
            int len = matchLength(rootNode, lower, i);
            if (len > 0) {
                for (int k = i; k < i + len; k++) {
                    chars[k] = '*';
                }
                i += len;
            } else {
                i++;
            }
        }
        return new String(chars);
    }

    private int matchLength(TrieNode rootNode, String text, int start) {
        if (isIgnoredSeparator(text.charAt(start))) {
            return 0;
        }
        TrieNode current = rootNode;
        int matchedLen = 0;
        for (int j = start; j < text.length(); j++) {
            char ch = text.charAt(j);
            if (isIgnoredSeparator(ch)) {
                continue;
            }
            TrieNode next = current.children.get(ch);
            if (next == null) {
                break;
            }
            current = next;
            if (current.end) {
                matchedLen = j - start + 1;
            }
        }
        return matchedLen;
    }

    private boolean isIgnoredSeparator(char ch) {
        if (Character.isWhitespace(ch) || ch == '\u200B' || ch == '\u200C' || ch == '\u200D' || ch == '\uFEFF') {
            return true;
        }
        int type = Character.getType(ch);
        return type == Character.CONNECTOR_PUNCTUATION
                || type == Character.DASH_PUNCTUATION
                || type == Character.OTHER_PUNCTUATION
                || type == Character.MATH_SYMBOL
                || type == Character.OTHER_SYMBOL;
    }

    private List<String> loadDefaultWords() {
        ClassPathResource resource = new ClassPathResource("sensitive-words.txt");
        if (!resource.exists()) {
            return List.of();
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        } catch (IOException ex) {
            return List.of();
        }
    }

    private static final class TrieNode {
        final Map<Character, TrieNode> children = new HashMap<>();
        boolean end;
    }
}
