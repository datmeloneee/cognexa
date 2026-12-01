package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;
import com.cognexa.shared.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class RagService {
    private final ScopeResolver scopes;
    private final QueryEmbedder embedding;
    private final SemanticSearchRepository search;
    private final ResultRanker ranker;
    private final ContextBuilder context;
    private final GenerationClient generator;
    private final AnswerValidator validator;
    private final RagRequestStore store;
    private final TransactionTemplate tx;

    public RagService(ScopeResolver scopes,QueryEmbedder embedding,SemanticSearchRepository search,ResultRanker ranker,
            ContextBuilder context,GenerationClient generator,AnswerValidator validator,RagRequestStore store,
            PlatformTransactionManager transactions) {
        this.scopes=scopes; this.embedding=embedding; this.search=search; this.ranker=ranker; this.context=context;
        this.generator=generator; this.validator=validator; this.store=store; this.tx=new TransactionTemplate(transactions);
    }

    public AnswerDto ask(UUID user,AskRequest request) {
        String question=normalize(request.question());
        Scope scope=inTx(()->scopes.resolve(user,request.scopeType(),request.scopeId()));
        UUID id=inTx(()->store.create(user,scope,question,generator.model()));
        long started=System.nanoTime();
        Generation generation=new Generation("",0,0,false);
        try {
            float[] vector=embedding.embed(question);
            List<Evidence> candidates=inTx(()->{
                scopes.resolve(user,scope.type(),scope.id());
                return search.search(user,scope,vector);
            });
            Prompt prompt=context.build(question,ranker.rank(candidates));
            inTx(()->{
                assertCurrent(user,scope,prompt);
                store.saveContext(id,prompt);
                return null;
            });
            if (prompt.sources().isEmpty()) {
                inTx(()->{ store.complete(id,"В доступной базе знаний не найдено достаточно релевантных материалов для ответа.",
                        "NO_CONTEXT",Set.of(),new Generation("",0,0,false),System.nanoTime()-started); return null; });
                return get(user,id);
            }
            generation=generator.generate(prompt);
            ValidatedAnswer answer=validator.validate(generation.content(),prompt);
            Generation usage=generation;
            inTx(()->{
                assertCurrent(user,scope,prompt);
                store.complete(id,answer.answer(),!generator.configured()?"MODEL_NOT_CONFIGURED":
                        answer.insufficientContext()?"INSUFFICIENT_CONTEXT":"ANSWER",answer.sourceIds(),usage,System.nanoTime()-started);
                return null;
            });
        } catch (ApiException e) {
            Generation usage=generation;
            inTx(()->{ store.fail(id,"ACCESS_OR_SOURCE_CHANGED",System.nanoTime()-started,usage); return null; });
            throw e;
        } catch (RuntimeException e) {
            String code=e instanceof RagFailure ? e.getMessage() : "RAG_PROCESSING_ERROR";
            Generation usage=generation;
            inTx(()->{ store.fail(id,code,System.nanoTime()-started,usage); return null; });
        }
        return get(user,id);
    }

    public AnswerDto get(UUID user,UUID id) {
        return inTx(()->{
            var row=store.find(user,id);
            Scope scope=scopes.resolve(user,row.scope().type(),row.scope().id());
            var saved=store.sources(id);
            Map<UUID,Double> ids=new LinkedHashMap<>();
            saved.stream().filter(s->s.chunkId()!=null).forEach(s->ids.put(s.chunkId(),s.similarity()));
            var current=search.hydrate(user,scope,ids).stream().collect(Collectors.toMap(Evidence::chunkId,e->e));
            List<SourceDto> result=new ArrayList<>(); boolean changed=false;
            for (var s:saved) {
                Evidence e=current.get(s.chunkId());
                if (e==null || !RagRequestStore.hash(e.content()).equals(s.hash())) { changed=true; continue; }
                result.add(dto(s.label(),e,s.text(),s.cited()));
            }
            // A generated answer may reproduce any provided context, not just explicitly cited sources.
            // If any source disappeared, hide the answer and all snippets rather than leaking old content.
            boolean hide=changed && "COMPLETED".equals(row.status());
            return new AnswerDto(id,row.status(),hide?"SOURCES_UNAVAILABLE":row.outcome(),row.question(),
                    hide?"Источники изменились или стали недоступны. Выполните запрос заново.":row.answer(),row.model(),
                    changed?List.of():List.copyOf(result),row.inputTokens(),row.outputTokens(),row.estimatedInputTokens(),row.usageReported(),row.error());
        });
    }

    private void assertCurrent(UUID user,Scope scope,Prompt prompt) {
        scopes.resolve(user,scope.type(),scope.id());
        Map<UUID,Double> ids=new LinkedHashMap<>();
        prompt.sources().forEach(s->ids.put(s.evidence().chunkId(),s.evidence().similarity()));
        var fresh=search.hydrate(user,scope,ids).stream().collect(Collectors.toMap(Evidence::chunkId,e->e));
        for (var source:prompt.sources()) {
            Evidence now=fresh.get(source.evidence().chunkId());
            if (now==null || !RagRequestStore.hash(now.content()).equals(RagRequestStore.hash(source.evidence().content())))
                throw new RagFailure("SOURCES_CHANGED");
        }
    }

    private SourceDto dto(String label,Evidence e,String text,boolean cited) {
        String url=e.messageId()!=null ? "/api/messages/"+e.messageId()
                : "/api/documents/"+e.documentId();
        return new SourceDto(label,e.chunkId(),e.channelId(),e.messageId(),e.documentId(),e.chunkIndex(),
                e.title(),text,e.createdAt(),e.similarity(),cited,url);
    }

    private String normalize(String question) {
        if (question==null || question.isBlank() || question.length()>2000
                || question.codePoints().anyMatch(c->Character.isISOControl(c) && c!='\n' && c!='\r' && c!='\t'))
            throw ApiException.badRequest("Question must contain 1-2000 characters without control characters");
        return question.strip().replaceAll("\\s+"," ");
    }
    private <T> T inTx(Supplier<T> action) { return tx.execute(status->action.get()); }
}
