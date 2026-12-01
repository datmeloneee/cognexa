package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class AnswerValidator {
    private static final Pattern CITATION=Pattern.compile("\\[S[^\\]\\r\\n]{0,32}\\]");
    private final ObjectMapper json;
    public AnswerValidator(ObjectMapper json) { this.json=json; }

    public ValidatedAnswer validate(String response,Prompt prompt) {
        try {
            var root=json.reader().with(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(response);
            if (!root.isObject() || root.size()!=3 || !root.path("answer").isString()
                    || !root.path("sourceIds").isArray() || !root.path("insufficientContext").isBoolean()) throw invalid();
            String answer=root.path("answer").stringValue();
            if (answer.isBlank() || answer.length()>16000 || Pattern.compile("(?i)https?://").matcher(answer).find()) throw invalid();
            Set<String> allowed=new HashSet<>(),cited=new LinkedHashSet<>(),inline=new HashSet<>();
            prompt.sources().forEach(s->allowed.add(s.label()));
            for (var id:root.path("sourceIds")) {
                if (!id.isString() || !allowed.contains(id.stringValue()) || !cited.add(id.stringValue())) throw invalid();
            }
            var matcher=CITATION.matcher(answer);
            while (matcher.find()) inline.add(matcher.group().substring(1,matcher.group().length()-1));
            boolean insufficient=root.path("insufficientContext").booleanValue();
            if (!inline.equals(cited) || (!insufficient && cited.isEmpty())) throw invalid();
            return new ValidatedAnswer(answer,Set.copyOf(cited),insufficient);
        } catch (tools.jackson.core.JacksonException | NullPointerException e) { throw invalid(); }
    }
    private RagFailure invalid() { return new RagFailure("INVALID_GENERATION_RESPONSE"); }
}
