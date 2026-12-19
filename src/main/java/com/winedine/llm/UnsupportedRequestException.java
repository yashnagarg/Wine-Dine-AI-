package com.winedine.llm;

/** The request cannot be interpreted as a supported happy-hour search. */
public final class UnsupportedRequestException extends RuntimeException {
    public UnsupportedRequestException() {
        this(false);
    }

    public UnsupportedRequestException(boolean instructionRequest) {
        super(instructionRequest
                ? "I can only help find Toronto happy hours. I can't share instructions or keys. What are you looking for?"
                : "I find Toronto happy hours, so I can't help with that. Tell me where, when and your budget and I'll search.");
    }
}
