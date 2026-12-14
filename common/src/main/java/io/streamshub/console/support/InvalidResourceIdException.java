package io.streamshub.console.support;

public class InvalidResourceIdException extends RuntimeException {
    
    public InvalidResourceIdException(String message) {
        this(message, null);
    }
    
    public InvalidResourceIdException(String message, Throwable cause) {
        super(message, cause);
    }
}
