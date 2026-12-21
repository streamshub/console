package io.streamshub.console.api.errors.client;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ext.Provider;

import io.streamshub.console.support.InvalidResourceIdException;

@Provider
@ApplicationScoped
public class InvalidResourceIdExceptionHandler extends AbstractNotFoundExceptionHandler<InvalidResourceIdException> {

    @Override
    public boolean handlesException(Throwable thrown) {
        return thrown instanceof InvalidResourceIdException;
    }
}
