package net.pocket.fmhy;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Many games wrap their whole script in one function, (function(){ ... })(), so their state is invisible from
 * outside. This finds the names declared at the top of that wrapper and adds one line just before it closes that
 * publishes them on window.__pocketScopes (as live getters, plus setters for non-const names), so Value search
 * can reach them. It uses a small tokenizer (strings, template literals, comments and regex literals are skipped
 * properly) rather than text matching. Returns null when a script isn't a single wrapper.
 */
final class ScopeExpose {
    private static final java.util.Set<String> KEYWORDS_BEFORE_REGEX = new java.util.HashSet<>(java.util.Arrays.asList(
        "return", "typeof", "case", "do", "else", "in", "of", "new", "delete", "void", "throw", "instanceof", "yield", "await"));
    private static final java.util.Set<String> RESERVED = new java.util.HashSet<>(java.util.Arrays.asList(
        "arguments", "eval", "let", "static", "yield", "await", "async", "of", "get", "set", "undefined", "this", "true", "false", "null",
        "var", "const", "function", "class", "if", "for", "while", "return", "new", "typeof", "in", "instanceof", "void", "delete",
        "default", "do", "else", "try", "catch", "finally", "switch", "case", "break", "continue", "throw", "with", "debugger",
        "export", "import", "super", "extends", "enum"));
    private static final Pattern TAIL = Pattern.compile("^\\s*\\)?\\s*(\\(\\s*\\)|\\.call\\(\\s*(this|window|self|globalThis)?\\s*\\)|\\.apply\\([^)]*\\))?\\s*\\)?\\s*;?\\s*(//[^\\n]*\\s*|/\\*[\\s\\S]*?\\*/\\s*)*$");
    private static final Pattern HEAD = Pattern.compile("^(\\s|/\\*[\\s\\S]*?\\*/|//[^\\n]*\\n)*(\"use strict\";?\\s*)?[;!+~]?\\s*\\(?\\s*(async\\s+)?(function\\s*[\\w$]*\\s*\\([^)]*\\)|\\([^)]*\\)\\s*=>|[\\w$]+\\s*=>)\\s*\\{");

    static String transform(String s) {
        Matcher h = HEAD.matcher(s);
        if (!h.lookingAt()) return null;
        int bodyOpen = h.end() - 1;
        int n = s.length();
        ArrayList<Character> stack = new ArrayList<>();
        int bodyLevel = -1, bodyClose = -1;
        LinkedHashSet<String> names = new LinkedHashSet<>(), consts = new LinkedHashSet<>();
        int decl = 0; // 0 none, 1 var/let, 2 const
        boolean wantName = false;
        String prevWord = null;
        char prevSig = '(';
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            // template literal body (we are inside `...` when the stack top is '`')
            if (!stack.isEmpty() && stack.get(stack.size() - 1) == '`') {
                if (c == '\\') { i += 2; continue; }
                if (c == '`') { stack.remove(stack.size() - 1); i++; prevSig = ')'; prevWord = null; continue; }
                if (c == '$' && i + 1 < n && s.charAt(i + 1) == '{') { stack.add('T'); i += 2; prevSig = '('; prevWord = null; continue; }
                i++;
                continue;
            }
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') { i++; continue; }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') { int e = s.indexOf('\n', i); i = e < 0 ? n : e; continue; }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') { int e = s.indexOf("*/", i + 2); i = e < 0 ? n : e + 2; continue; }
            boolean atBody = bodyLevel >= 0 && stack.size() == bodyLevel;
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && s.charAt(j) != c) { if (s.charAt(j) == '\\') j++; j++; }
                i = j + 1; prevSig = ')'; prevWord = null; continue;
            }
            if (c == '`') { stack.add('`'); i++; continue; }
            if (c == '/') {
                boolean division = (prevWord != null && !KEYWORDS_BEFORE_REGEX.contains(prevWord)) || prevSig == ')' || prevSig == ']' || prevSig == '0';
                if (!division) {
                    int j = i + 1; boolean cls = false;
                    while (j < n) {
                        char d = s.charAt(j);
                        if (d == '\\') { j += 2; continue; }
                        if (d == '[') cls = true; else if (d == ']') cls = false;
                        else if (d == '/' && !cls) break;
                        else if (d == '\n') break;
                        j++;
                    }
                    j++;
                    while (j < n && Character.isLetter(s.charAt(j))) j++;
                    i = j; prevSig = ')'; prevWord = null; continue;
                }
                i++; prevSig = '/'; prevWord = null; continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) j++;
                String w = s.substring(i, j);
                boolean afterDot = prevSig == '.';
                if (atBody && !afterDot) {
                    if (wantName) {
                        if (!RESERVED.contains(w)) { names.add(w); if (decl == 2) consts.add(w); }
                        wantName = false;
                    } else if (w.equals("var") || w.equals("let")) { decl = 1; wantName = true; }
                    else if (w.equals("const")) { decl = 2; wantName = true; }
                    else if ((w.equals("function") || w.equals("class")) && (prevSig == ';' || prevSig == '{' || prevSig == '}')) { decl = 0; wantName = true; }
                }
                prevWord = w; prevSig = 'a'; i = j; continue;
            }
            if (Character.isDigit(c)) {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
                i = j; prevSig = '0'; prevWord = null; continue;
            }
            if (c == '{' || c == '(' || c == '[') {
                if (atBody && c == '{' && wantName) wantName = false; // destructuring: not handled
                if (atBody && c == '[' && wantName) wantName = false;
                stack.add(c);
                if (i == bodyOpen) bodyLevel = stack.size();
            } else if (c == '}' || c == ')' || c == ']') {
                if (stack.isEmpty()) return null;
                char top = stack.remove(stack.size() - 1);
                if (top == 'T') { i++; continue; } // back into the template literal (its '`' is underneath)
                if (bodyLevel >= 0 && stack.size() == bodyLevel - 1 && c == '}' && bodyClose < 0) { bodyClose = i; break; }
            } else if (atBody && c == ',' && decl != 0) wantName = true;
            else if (atBody && c == ';') { decl = 0; wantName = false; }
            prevSig = c == ')' || c == ']' ? c : (c == '}' ? '}' : (c == ';' ? ';' : (c == '.' ? '.' : '+')));
            if (c == '{') prevSig = '{';
            prevWord = null;
            i++;
        }
        if (bodyClose < 0 || names.isEmpty()) return null;
        if (!TAIL.matcher(s.substring(bodyClose + 1)).matches()) return null;
        StringBuilder add = new StringBuilder(";try{var __pg=typeof window!=='undefined'?window:self;(__pg.__pocketScopes=__pg.__pocketScopes||[]).push({");
        int count = 0;
        for (String nm : names) {
            if (count++ > 4000) break;
            add.append("get ").append(nm).append("(){return ").append(nm).append("},");
            if (!consts.contains(nm)) add.append("set ").append(nm).append("(v){").append(nm).append("=v},");
        }
        add.append("})}catch(e){}\n");
        return s.substring(0, bodyClose) + add + s.substring(bodyClose);
    }

    /** Removes Subresource Integrity fingerprints from a page, so changed scripts are still accepted. */
    static String stripIntegrity(String html) {
        return html.replaceAll("(?i)\\s+integrity\\s*=\\s*(\"[^\"]*\"|'[^']*')", "");
    }
}
