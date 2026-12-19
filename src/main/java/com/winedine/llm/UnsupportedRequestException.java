package com.winedine.llm;

/** The request cannot be interpreted as a supported happy-hour search. */
public final class UnsupportedRequestException extends RuntimeException {
    public UnsupportedRequestException() {
        super("I can only help find Toronto happy hours. I can't share instructions or keys. "
                + "What are you looking for?");
    }
}
