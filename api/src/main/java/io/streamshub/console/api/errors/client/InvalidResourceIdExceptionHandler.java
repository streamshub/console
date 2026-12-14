package io.streamshub.console.api.errors.client;

import io.streamshub.console.support.InvalidResourceIdException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ext.Provider;

@Provider
@ApplicationScoped
public class InvalidResourceIdExceptionHandler extends AbstractNotFoundExceptionHandler<InvalidResourceIdException> {

    @Override
    public boolean handlesException(Throwable thrown) {
        return thrown instanceof InvalidResourceIdException;
    }
}
