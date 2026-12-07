package ru.interview.trainer.ai;

public final class AiFailure extends RuntimeException {
    private final String code;
    private final boolean retryable;
    private final AiReply.Usage usage;

    public AiFailure(String code, boolean retryable) {
        this(code, retryable, null);
    }

    public AiFailure(String code, boolean retryable, AiReply.Usage usage) {
        super(code);
        this.code = code;
        this.retryable = retryable;
        this.usage = usage;
    }

    public String code() { return code; }
    public boolean retryable() { return retryable; }
    public AiReply.Usage usage() { return usage; }
}
