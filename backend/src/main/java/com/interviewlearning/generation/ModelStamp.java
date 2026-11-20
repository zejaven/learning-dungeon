package com.interviewlearning.generation;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the concrete model id into the {@code aiModel} a generation recorded.
 *
 * <p>The prompt tells the AI which model it is ({@link AiCliService#modelFor}),
 * but the CLI is given a moving alias ({@code opus}) and only says which model
 * that alias means once a run is under way. The first generation after a
 * restart therefore writes the alias. After the run the id is known, so the
 * files it wrote are corrected here. Only a value equal to the configured
 * alias is touched: the CLI keeps getting the alias, so a new model release is
 * still picked up, and a file that already names a concrete id stays as it is.
 */
@Component
public class ModelStamp {

    private static final Logger log = LoggerFactory.getLogger(ModelStamp.class);

    private final AiCliService ai;

    public ModelStamp(AiCliService ai) {
        this.ai = ai;
    }

    /** Corrects {@code aiModel} in each existing file; failures are logged, never thrown. */
    public void apply(String provider, AiTask task, Collection<Path> files) {
        String alias = ai.configuredModelFor(provider, task);
        String resolved = ai.modelFor(provider, task);
        if (alias == null || alias.isBlank() || resolved == null || resolved.isBlank() || alias.equals(resolved)) {
            return;
        }
        for (Path file : files) {
            if (!Files.isRegularFile(file)) {
                continue;
            }
            try {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                String stamped = stamp(text, alias, resolved);
                if (!stamped.equals(text)) {
                    Files.writeString(file, stamped, StandardCharsets.UTF_8);
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Could not record the model id in {}: {}", file, e.getMessage());
            }
        }
    }

    /**
     * For a topic run: corrects the {@code topic.yaml} of each folder the run
     * added, then runs {@code then} (the auto-commit). When the folders cannot be
     * told apart from another run's, nothing is corrected.
     */
    public Supplier<String> afterTopicRun(NewTopicDirs dirs, String provider, Supplier<String> then) {
        return () -> {
            Optional<Set<String>> added = dirs.added();
            added.ifPresent(names -> apply(provider, AiTask.GENERATE_TOPIC,
                    names.stream().map(n -> dirs.topicsDir().resolve(n).resolve("topic.yaml")).toList()));
            return then.get();
        };
    }

    /**
     * Replaces the value of every {@code aiModel} key (a YAML line or a JSON
     * member) that is exactly {@code alias}; the rest of the text is unchanged.
     */
    static String stamp(String text, String alias, String resolved) {
        Pattern p = Pattern.compile("(?m)^(\\s*\"?aiModel\"?\\s*:\\s*[\"']?)" + Pattern.quote(alias) + "([\"']?[ \\t]*,?)");
        Matcher m = p.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            if (!closesValue(text, m.end())) {
                continue;
            }
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) + resolved + m.group(2)));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** The match must end the value: {@code opus-legacy} is not {@code opus}. */
    private static boolean closesValue(String text, int end) {
        return end == text.length() || text.charAt(end) == '\n' || text.charAt(end) == '\r';
    }
}
