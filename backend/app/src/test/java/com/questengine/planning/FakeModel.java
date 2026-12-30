package com.questengine.planning;

import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.Tokens;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Answers as the test says, in place of every provider. */
class FakeModel implements ModelClient {

    /** What the next call returns. */
    interface Reply {
        ModelAnswer to(ModelCall call) throws InterruptedException;
    }

    private final List<ModelCall> calls = new CopyOnWriteArrayList<>();
    private final List<String> keys = new CopyOnWriteArrayList<>();
    private volatile Reply reply;

    void reset() {
        calls.clear();
        keys.clear();
        writes(Drafts.valid().toString());
    }

    void will(Reply next) {
        reply = next;
    }

    void answers(ModelAnswer answer) {
        will(call -> answer);
    }

    /** A whole answer that used 1,000 tokens in and 500 out. */
    void writes(String text) {
        answers(new Answered(Finish.COMPLETE, text, new Tokens(1000, 500)));
    }

    List<ModelCall> calls() {
        return calls;
    }

    /** What paid for each call. */
    List<String> keys() {
        return keys;
    }

    @Override
    public ModelAnswer call(ModelCall call, ProviderKey key) throws InterruptedException {
        calls.add(call);
        keys.add(key.getValue());
        return reply.to(call);
    }
}
