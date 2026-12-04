package com.twincheck;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

/** Applied to every log file and every string written to a report. */
@Component
public final class Redactor {
    public static final String MASK = "***REDACTED***";

    private record Rule(Pattern pattern, String replacement) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("(?i)(\"password\"\\s*:\\s*)\"[^\"]*\""), "$1\"" + MASK + "\""),
            new Rule(Pattern.compile("(?i)(\"token\"\\s*:\\s*)\"[^\"]*\""), "$1\"" + MASK + "\""),
            new Rule(Pattern.compile("(?i)(\"secret\"\\s*:\\s*)\"[^\"]*\""), "$1\"" + MASK + "\""),
            new Rule(Pattern.compile("(?i)(\"session(?:id)?\"\\s*:\\s*)\"[^\"]*\""), "$1\"" + MASK + "\""),
            new Rule(Pattern.compile("(?i)(--spring\\.datasource\\.password=)[^\\s]+"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)([?&](?:password|pwd|token|secret|session(?:id)?|jsessionid)=)[^&\\s]+"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)(authorization\\s*[:=]\\s*)(?:bearer\\s+)?[^\\s,;\"]+"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)(\\bbearer\\s+)[A-Za-z0-9._~+/=-]{8,}"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)\\b(api[_-]?key|access[_-]?token|session(?:id)?|jsessionid)([:=]\\s*)\\S+"), "$1$2" + MASK),
            new Rule(Pattern.compile("(?i)\\b(password|passwd|pwd|secret|token)([:=]\\s*)\\S+"), "$1$2" + MASK),
            new Rule(Pattern.compile("(?i)(set-cookie\\s*:\\s*)([^\\r\\n\"]+)"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)(cookie\\s*:\\s*)([^\\r\\n\"]+)"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)\\b(JSESSIONID|SESSION)=([^\\s;,\"\\]]+)"), "$1=" + MASK)
    );

    public String redact(String input) {
        if (input == null) {
            return null;
        }
        String result = input;
        for (Rule rule : RULES) {
            result = rule.pattern().matcher(result).replaceAll(rule.replacement());
        }
        return result;
    }

    public void redactFiles(Path... files) throws IOException {
        for (Path file : files) {
            if (file == null || !Files.exists(file)) {
                continue;
            }
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            Files.write(file, lines.stream().map(this::redact).toList(), StandardCharsets.UTF_8);
        }
    }
}
