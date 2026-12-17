package io.streamshub.console.support;

public class InvalidResourceIdException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InvalidResourceIdException() {
        this(null);
    }

    public InvalidResourceIdException(Throwable cause) {
        super("Invalid resource identifier", cause);
    }

    @Override
    public synchronized Throwable fillInStackTrace() {
        return this;
    }
}
